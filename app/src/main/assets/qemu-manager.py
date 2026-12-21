#!/usr/bin/env python3
"""piDroid QEMU Web Manager — zero-dependency stdlib server + single-port noVNC proxy."""
from __future__ import annotations

import json
import mimetypes
import os
import re
import select
import shutil
import signal
import socket
import subprocess
import sys
import threading
import time
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PORT = int(os.environ.get("QEMU_WEB_PORT", "8106"))
VNC_DISPLAY = 1
VNC_PORT = 5900 + VNC_DISPLAY
WS_PORT = int(os.environ.get("QEMU_WS_PORT", "6080"))
DATA_DIR = os.environ.get("QEMU_DATA_DIR", "/var/lib/qemu")
STORAGE_DIR = os.environ.get("QEMU_STORAGE_DIR", "/srv/qemu")
ISO_DIR = os.path.join(STORAGE_DIR, "isos")
DISK_DIR = os.path.join(STORAGE_DIR, "disks")
CONFIG_PATH = os.path.join(DATA_DIR, "config.json")
NOVNC_DIR = "/usr/share/novnc"

SAFE_NAME = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._-]{0,120}$")
ALLOWED_ARCHES = ("x86_64", "i386", "aarch64")
ALLOWED_BOOT = ("cd", "dc", "c", "d")
ALLOWED_VGA = ("std", "virtio", "qxl", "cirrus")

DEFAULT_CONFIG = {
    "arch": "x86_64",
    "ramMb": 512,
    "cpus": 2,
    "disk": "",
    "iso": "",
    "bootOrder": "dc",
    "vga": "std",
}

LOCK = threading.Lock()
VM_PROC: subprocess.Popen | None = None
WS_PROC: subprocess.Popen | None = None
VM_LOG: list[str] = []
DL_STATE = {"active": False, "name": "", "done": 0, "total": 0, "error": ""}


def ensure_dirs() -> None:
    for d in (DATA_DIR, STORAGE_DIR, ISO_DIR, DISK_DIR):
        os.makedirs(d, exist_ok=True)


def append_log(line: str) -> None:
    line = line.rstrip()
    if not line:
        return
    with LOCK:
        VM_LOG.append(line)
        if len(VM_LOG) > 200:
            del VM_LOG[:-200]


def load_config() -> dict:
    cfg = dict(DEFAULT_CONFIG)
    try:
        with open(CONFIG_PATH, "r", encoding="utf-8") as f:
            raw = json.load(f)
        if isinstance(raw, dict):
            cfg.update({k: v for k, v in raw.items() if k in DEFAULT_CONFIG})
    except Exception:
        pass
    return sanitize_config(cfg)


def sanitize_config(raw: dict) -> dict:
    arch = str(raw.get("arch", "x86_64"))
    if arch not in ALLOWED_ARCHES:
        arch = "x86_64"
    try:
        ram = int(raw.get("ramMb", 512))
    except Exception:
        ram = 512
    ram = max(128, min(4096, ram))
    try:
        cpus = int(raw.get("cpus", 2))
    except Exception:
        cpus = 2
    cpus = max(1, min(8, cpus))
    boot = str(raw.get("bootOrder", "dc"))
    if boot not in ALLOWED_BOOT:
        boot = "dc"
    vga = str(raw.get("vga", "std"))
    if vga not in ALLOWED_VGA:
        vga = "std"
    disk = safe_file(raw.get("disk", ""), DISK_DIR)
    iso = safe_file(raw.get("iso", ""), ISO_DIR)
    return {
        "arch": arch,
        "ramMb": ram,
        "cpus": cpus,
        "disk": disk,
        "iso": iso,
        "bootOrder": boot,
        "vga": vga,
    }


def save_config(cfg: dict) -> dict:
    clean = sanitize_config(cfg)
    ensure_dirs()
    tmp = CONFIG_PATH + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(clean, f, indent=2)
    os.replace(tmp, CONFIG_PATH)
    return clean


def safe_name(name: str) -> str:
    base = os.path.basename(str(name or "").strip())
    if not base or not SAFE_NAME.match(base) or ".." in base:
        return ""
    return base


def safe_file(name: str, folder: str) -> str:
    base = safe_name(name)
    if not base:
        return ""
    root = os.path.realpath(folder)
    path = os.path.realpath(os.path.join(root, base))
    if not path.startswith(root + os.sep):
        return ""
    return base if os.path.isfile(path) else ""


def list_files(folder: str, exts: tuple[str, ...]) -> list[dict]:
    items: list[dict] = []
    if not os.path.isdir(folder):
        return items
    for name in sorted(os.listdir(folder)):
        if not name.lower().endswith(exts):
            continue
        p = os.path.join(folder, name)
        if os.path.isfile(p):
            try:
                sz = os.path.getsize(p)
            except OSError:
                sz = 0
            items.append({"name": name, "bytes": sz})
    return items


def vm_running() -> bool:
    global VM_PROC
    with LOCK:
        if VM_PROC is not None and VM_PROC.poll() is None:
            return True
        VM_PROC = None
        return False


def start_websockify() -> None:
    global WS_PROC
    if WS_PROC is not None and WS_PROC.poll() is None:
        return
    if not shutil.which("websockify"):
        append_log("WARNING: websockify not found")
        return
    cmd = [
        "websockify",
        "--web",
        NOVNC_DIR,
        f"127.0.0.1:{WS_PORT}",
        f"127.0.0.1:{VNC_PORT}",
    ]
    WS_PROC = subprocess.Popen(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def find_aavmf() -> str | None:
    for p in (
        "/usr/share/AAVMF/AAVMF_CODE.fd",
        "/usr/share/aavmf/AAVMF_CODE.fd",
        "/usr/share/edk2/aarch64/QEMU_EFI.fd",
        "/usr/share/qemu/edk2-aarch64-code.fd",
    ):
        if os.path.isfile(p):
            return p
    return None


def build_qemu_cmd(cfg: dict) -> list[str]:
    arch = cfg["arch"]
    binary = f"qemu-system-{arch}"
    if not shutil.which(binary):
        raise RuntimeError(f"{binary} is not installed")
    cmd = [
        binary,
        "-m", str(cfg["ramMb"]),
        "-smp", str(cfg["cpus"]),
        "-accel", "tcg,thread=multi",
        "-vnc", f"127.0.0.1:{VNC_DISPLAY}",
        "-name", "piDroid-VM",
        "-no-reboot",
    ]
    if arch == "aarch64":
        efi = find_aavmf()
        cmd += ["-M", "virt", "-cpu", "cortex-a57"]
        if efi:
            cmd += ["-bios", efi]
        cmd += [
            "-device", "ramfb",
            "-device", "qemu-xhci",
            "-device", "usb-kbd",
            "-device", "usb-tablet",
            "-netdev", "user,id=net0",
            "-device", "virtio-net-pci,netdev=net0",
        ]
        if cfg["disk"]:
            dpath = os.path.join(DISK_DIR, cfg["disk"])
            cmd += ["-drive", f"file={dpath},if=virtio,format=qcow2"]
        if cfg["iso"]:
            ipath = os.path.join(ISO_DIR, cfg["iso"])
            cmd += ["-drive", f"file={ipath},if=none,media=cdrom,readonly=on,id=cd0", "-device", "usb-storage,drive=cd0"]
    else:
        cmd += [
            "-cpu", "max" if arch == "x86_64" else "qemu32",
            "-vga", cfg["vga"],
            "-usb",
            "-device", "usb-tablet",
            "-boot", f"order={cfg['bootOrder']}",
            "-netdev", "user,id=net0",
            "-device", "e1000,netdev=net0",
        ]
        if cfg["disk"]:
            dpath = os.path.join(DISK_DIR, cfg["disk"])
            cmd += ["-drive", f"file={dpath},format=qcow2,if=ide"]
        if cfg["iso"]:
            ipath = os.path.join(ISO_DIR, cfg["iso"])
            cmd += ["-cdrom", ipath]
    return cmd


def pump_output(proc: subprocess.Popen) -> None:
    try:
        assert proc.stdout is not None
        for line in iter(proc.stdout.readline, b""):
            append_log(line.decode("utf-8", errors="replace"))
    except Exception:
        pass
    finally:
        code = proc.poll()
        append_log(f"QEMU exited (code={code})")


def start_vm(cfg: dict) -> dict:
    global VM_PROC
    if vm_running():
        return {"ok": False, "error": "VM is already running"}
    if not cfg["disk"] and not cfg["iso"]:
        return {"ok": False, "error": "Select an ISO or create a virtual disk first"}
    try:
        cmd = build_qemu_cmd(cfg)
    except Exception as e:
        return {"ok": False, "error": str(e)}
    start_websockify()
    append_log("Starting: " + " ".join(cmd))
    try:
        proc = subprocess.Popen(
            cmd,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            stdin=subprocess.DEVNULL,
        )
    except Exception as e:
        append_log(f"Failed to launch QEMU: {e}")
        return {"ok": False, "error": str(e)}
    with LOCK:
        VM_PROC = proc
    threading.Thread(target=pump_output, args=(proc,), daemon=True).start()
    time.sleep(0.4)
    if proc.poll() is not None:
        return {"ok": False, "error": "QEMU exited immediately — check VM log below"}
    return {"ok": True, "pid": proc.pid}


def stop_vm(force: bool = False) -> dict:
    global VM_PROC
    with LOCK:
        proc = VM_PROC
    if proc is None or proc.poll() is not None:
        with LOCK:
            VM_PROC = None
        return {"ok": True}
    try:
        if force:
            proc.kill()
        else:
            proc.terminate()
            try:
                proc.wait(timeout=3.0)
            except subprocess.TimeoutExpired:
                proc.kill()
    except Exception:
        pass
    with LOCK:
        VM_PROC = None
    append_log("VM stopped")
    return {"ok": True}


def start_iso_download(url: str, name: str) -> tuple[bool, str]:
    parsed = urllib.parse.urlparse(url.strip())
    if parsed.scheme not in ("http", "https") or not parsed.netloc:
        return False, "Enter a valid http:// or https:// ISO URL"
    fname = safe_name(name or os.path.basename(parsed.path))
    if not fname:
        fname = "image.iso"
    if not fname.lower().endswith((".iso", ".img", ".qcow2")):
        fname += ".iso"
    with LOCK:
        if DL_STATE["active"]:
            return False, "Another ISO download is already running"
        DL_STATE.update({"active": True, "name": fname, "done": 0, "total": 0, "error": ""})

    def worker() -> None:
        dest = os.path.join(ISO_DIR, fname)
        tmp = dest + ".part"
        try:
            req = urllib.request.Request(url.strip(), headers={"User-Agent": "piDroid-QEMU/1.0"})
            with urllib.request.urlopen(req, timeout=30) as resp:
                total = int(resp.headers.get("Content-Length") or 0)
                with LOCK:
                    DL_STATE["total"] = total
                done = 0
                with open(tmp, "wb") as out:
                    while True:
                        chunk = resp.read(262144)
                        if not chunk:
                            break
                        out.write(chunk)
                        done += len(chunk)
                        with LOCK:
                            DL_STATE["done"] = done
            os.replace(tmp, dest)
            append_log(f"Downloaded ISO: {fname} ({done // (1024 * 1024)} MB)")
        except Exception as e:
            try:
                if os.path.exists(tmp):
                    os.remove(tmp)
            except OSError:
                pass
            with LOCK:
                DL_STATE["error"] = str(e)
            append_log(f"ISO download failed: {e}")
        finally:
            with LOCK:
                DL_STATE["active"] = False

    threading.Thread(target=worker, daemon=True).start()
    return True, fname


INDEX_HTML = """<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>piDroid QEMU VM Manager</title>
<style>
  :root{--bg:#0d1117;--card:#161b22;--line:#30363d;--fg:#e6edf3;--muted:#8b949e;--accent:#3b82f6;--ok:#22c55e;--bad:#ef4444;--warn:#f59e0b}
  *{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--fg);font:14px/1.45 system-ui,-apple-system,Segoe UI,Roboto,sans-serif}
  header{display:flex;align-items:center;justify-content:space-between;padding:12px 16px;background:var(--card);border-bottom:1px solid var(--line);gap:12px;flex-wrap:wrap}
  header h1{margin:0;font-size:16px;font-weight:600;display:flex;align-items:center;gap:8px}
  .pill{padding:3px 10px;border-radius:999px;font-size:12px;font-weight:600;background:#21262d;color:var(--muted)}
  .pill.on{background:rgba(34,197,94,.16);color:var(--ok)}
  main{max-width:1280px;margin:0 auto;padding:14px;display:grid;grid-template-columns:340px 1fr;gap:14px}
  @media(max-width:900px){main{grid-template-columns:1fr}}
  .card{background:var(--card);border:1px solid var(--line);border-radius:12px;padding:14px;margin-bottom:12px}
  .card h2{margin:0 0 10px;font-size:14px;font-weight:600}
  label{display:block;font-size:12px;color:var(--muted);margin:8px 0 4px}
  select,input[type=text],input[type=number],input[type=url]{width:100%;padding:8px 10px;border-radius:8px;border:1px solid var(--line);background:#0d1117;color:var(--fg);font-size:13px}
  .row{display:grid;grid-template-columns:1fr 1fr;gap:8px}
  .btns{display:flex;gap:8px;flex-wrap:wrap;margin-top:10px}
  button{padding:8px 12px;border-radius:8px;border:1px solid var(--line);background:#21262d;color:var(--fg);font-weight:600;cursor:pointer;font-size:13px}
  button.primary{background:var(--accent);border-color:var(--accent);color:#fff}
  button.danger{background:rgba(239,68,68,.15);border-color:rgba(239,68,68,.4);color:#fca5a5}
  button:disabled{opacity:.5;cursor:not-allowed}
  .note{font-size:12px;color:var(--warn);background:rgba(245,158,11,.1);border:1px solid rgba(245,158,11,.3);border-radius:8px;padding:8px 10px;margin-bottom:12px}
  .screen{position:relative;background:#000;border-radius:12px;border:1px solid var(--line);overflow:hidden;min-height:460px;height:66vh}
  .screen iframe{width:100%;height:100%;border:0;display:block}
  .placeholder{position:absolute;inset:0;display:flex;align-items:center;justify-content:center;flex-direction:column;gap:8px;color:var(--muted);padding:20px;text-align:center}
  pre{margin:0;background:#0d1117;border:1px solid var(--line);border-radius:8px;padding:10px;font-size:11.5px;max-height:170px;overflow:auto;color:#c9d1d9;white-space:pre-wrap}
  .list{display:flex;flex-direction:column;gap:6px;margin-top:8px}
  .item{display:flex;justify-content:space-between;align-items:center;background:#0d1117;border:1px solid var(--line);border-radius:8px;padding:6px 8px;font-size:12px;gap:6px}
  .item span{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
  .small{font-size:11px;color:var(--muted)}
  .bar{height:6px;background:#21262d;border-radius:99px;overflow:hidden;margin-top:6px}
  .bar>i{display:block;height:100%;background:var(--accent);width:0%}
</style>
</head>
<body>
<header>
  <h1>QEMU Virtual Machine <span id="pill" class="pill">Stopped</span></h1>
  <div class="btns" style="margin:0">
    <button id="btnStart" class="primary" onclick="startVm()">Start VM</button>
    <button id="btnStop" class="danger" onclick="stopVm(false)" disabled>Stop</button>
    <button id="btnKill" class="danger" onclick="stopVm(true)" disabled>Force Kill</button>
    <button onclick="openVnc()">Open Fullscreen VNC</button>
  </div>
</header>
<main>
  <aside>
    <div class="note">Software emulation (TCG) runs without root or KVM. Lightweight OSes (Alpine Linux, TinyCore, FreeDOS, ReactOS) run best; Android-x86 &amp; Windows work slowly. Keep RAM at 512–1024 MB on phones.</div>
    <div class="card">
      <h2>VM Settings</h2>
      <label>Architecture</label>
      <select id="arch"><option value="x86_64">x86_64 (Linux, Windows, Android-x86)</option><option value="i386">i386 (FreeDOS, TinyCore, ReactOS)</option><option value="aarch64">aarch64 (ARM64 Linux / UEFI)</option></select>
      <div class="row">
        <div><label>RAM (MB)</label><input id="ramMb" type="number" min="128" max="4096" step="64" value="512"></div>
        <div><label>vCPUs</label><input id="cpus" type="number" min="1" max="8" value="2"></div>
      </div>
      <div class="row">
        <div><label>Boot Order</label><select id="bootOrder"><option value="dc">ISO then Disk</option><option value="cd">Disk then ISO</option><option value="d">ISO only</option><option value="c">Disk only</option></select></div>
        <div><label>Display</label><select id="vga"><option value="std">Standard VGA</option><option value="virtio">VirtIO GPU</option><option value="qxl">QXL</option><option value="cirrus">Cirrus</option></select></div>
      </div>
      <label>ISO Image (/srv/qemu/isos)</label><select id="iso"></select>
      <label>Virtual Disk (/srv/qemu/disks)</label><select id="disk"></select>
      <div class="btns"><button class="primary" onclick="saveCfg()">Save Settings</button></div>
    </div>
    <div class="card">
      <h2>Virtual Disks (QCOW2)</h2>
      <div class="row">
        <input id="newDiskName" type="text" placeholder="linux-vm">
        <input id="newDiskGb" type="number" min="1" max="64" value="4" title="Size in GB">
      </div>
      <div class="btns"><button onclick="createDisk()">Create Disk (GB)</button></div>
      <div id="diskList" class="list"></div>
    </div>
    <div class="card">
      <h2>ISOs (Upload or Download URL)</h2>
      <input id="isoUrl" type="url" placeholder="https://.../alpine-virt-x86_64.iso">
      <div class="btns">
        <button onclick="downloadIso()">Download URL</button>
        <button onclick="document.getElementById('isoFile').click()">Upload ISO</button>
        <input id="isoFile" type="file" accept=".iso,.img,.qcow2" style="display:none" onchange="uploadIso(this.files[0])">
      </div>
      <div id="dlBox" style="display:none;margin-top:8px"><div id="dlText" class="small"></div><div class="bar"><i id="dlBar"></i></div></div>
      <div id="isoList" class="list"></div>
    </div>
  </aside>
  <section>
    <div class="screen">
      <iframe id="vncFrame" style="display:none" allow="clipboard-read; clipboard-write; fullscreen"></iframe>
      <div id="vncEmpty" class="placeholder">
        <strong>VM screen is offline</strong>
        <span class="small">Upload or download a lightweight ISO, pick a disk (optional), and click Start VM.</span>
      </div>
    </div>
    <div class="card" style="margin-top:12px">
      <h2>QEMU Console Log</h2>
      <pre id="logBox">Ready.</pre>
    </div>
  </section>
</main>
<script>
let lastRunning = null;
const fmt = b => b >= 1073741824 ? (b/1073741824).toFixed(2)+' GB' : b >= 1048576 ? (b/1048576).toFixed(1)+' MB' : Math.round(b/1024)+' KB';
async function api(path, body){
  const res = await fetch(path, body ? {method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify(body)} : {});
  return res.json();
}
function fillSelect(el, items, current, emptyLabel){
  const prev = current;
  el.innerHTML = `<option value="">${emptyLabel}</option>` + items.map(i => `<option value="${i.name}">${i.name} (${fmt(i.bytes)})</option>`).join('');
  el.value = prev || '';
}
async function refresh(loadFields=false){
  try{
    const s = await api('/api/status');
    const pill = document.getElementById('pill');
    pill.textContent = s.running ? 'Running' : 'Stopped';
    pill.className = 'pill' + (s.running ? ' on' : '');
    document.getElementById('btnStart').disabled = s.running;
    document.getElementById('btnStop').disabled = !s.running;
    document.getElementById('btnKill').disabled = !s.running;
    const frame = document.getElementById('vncFrame'), empty = document.getElementById('vncEmpty');
    if (lastRunning !== s.running){
      lastRunning = s.running;
      if (s.running){ frame.style.display='block'; empty.style.display='none'; setTimeout(()=>{frame.src='/novnc/vnc.html?autoconnect=1&resize=scale&path=websockify';}, 600); }
      else { frame.src='about:blank'; frame.style.display='none'; empty.style.display='flex'; }
    }
    if (loadFields){
      ['arch','ramMb','cpus','bootOrder','vga'].forEach(k => document.getElementById(k).value = s.config[k]);
    }
    fillSelect(document.getElementById('iso'), s.isos, loadFields ? s.config.iso : document.getElementById('iso').value, '— No ISO —');
    fillSelect(document.getElementById('disk'), s.disks, loadFields ? s.config.disk : document.getElementById('disk').value, '— No Disk —');
    document.getElementById('isoList').innerHTML = s.isos.map(i => `<div class="item"><span>${i.name} <small class="small">${fmt(i.bytes)}</small></span><button class="danger" style="padding:3px 7px;font-size:11px" onclick="delFile('iso','${i.name}')">×</button></div>`).join('') || '<span class="small">No ISOs yet.</span>';
    document.getElementById('diskList').innerHTML = s.disks.map(d => `<div class="item"><span>${d.name} <small class="small">${fmt(d.bytes)}</small></span><button class="danger" style="padding:3px 7px;font-size:11px" onclick="delFile('disk','${d.name}')">×</button></div>`).join('') || '<span class="small">No disks yet.</span>';
    const dl = s.download, box = document.getElementById('dlBox');
    if (dl && (dl.active || dl.error)){
      box.style.display = 'block';
      document.getElementById('dlText').textContent = dl.active ? `Downloading ${dl.name}: ${fmt(dl.done)}${dl.total?' / '+fmt(dl.total):''}` : `Error: ${dl.error}`;
      document.getElementById('dlBar').style.width = (dl.total ? Math.min(100, Math.round(dl.done*100/dl.total)) : (dl.active?50:0)) + '%';
    } else box.style.display = 'none';
    document.getElementById('logBox').textContent = (s.log && s.log.length) ? s.log.join('\\n') : 'Ready.';
  }catch(e){}
}
const readCfg = () => ({arch:arch.value,ramMb:+ramMb.value,cpus:+cpus.value,bootOrder:bootOrder.value,vga:vga.value,iso:iso.value,disk:disk.value});
async function saveCfg(){ const r = await api('/api/config', readCfg()); alert(r.ok ? 'Settings saved.' : (r.error||'Failed')); refresh(false); }
async function startVm(){ await api('/api/config', readCfg()); const r = await api('/api/vm/start', {}); if(!r.ok) alert(r.error||'Failed to start VM'); refresh(false); }
async function stopVm(force){ await api('/api/vm/stop', {force}); refresh(false); }
async function createDisk(){
  const name = newDiskName.value.trim(), sizeGb = +newDiskGb.value;
  if(!name) return alert('Enter a disk name');
  const r = await api('/api/disk/create', {name, sizeGb});
  if(!r.ok) alert(r.error||'Failed'); else newDiskName.value='';
  refresh(false);
}
async function downloadIso(){
  const url = isoUrl.value.trim(); if(!url) return alert('Paste an ISO URL');
  const r = await api('/api/iso/download', {url});
  if(!r.ok) alert(r.error||'Failed'); else isoUrl.value='';
  refresh(false);
}
async function uploadIso(file){
  if(!file) return;
  const dlBox = document.getElementById('dlBox'), dlText = document.getElementById('dlText'), dlBar = document.getElementById('dlBar');
  dlBox.style.display='block'; dlText.textContent=`Uploading ${file.name}...`; dlBar.style.width='20%';
  const res = await fetch('/api/iso/upload?name='+encodeURIComponent(file.name), {method:'POST', body:file});
  const r = await res.json();
  if(!r.ok) alert(r.error||'Upload failed');
  dlBar.style.width='100%'; refresh(false);
}
async function delFile(kind, name){
  if(!confirm(`Delete ${name}?`)) return;
  const r = await api('/api/'+kind+'/delete', {name});
  if(!r.ok) alert(r.error||'Failed');
  refresh(false);
}
function openVnc(){ window.open('/novnc/vnc.html?autoconnect=1&resize=scale&path=websockify', '_blank'); }
refresh(true);
setInterval(()=>refresh(false), 2500);
</script>
</body>
</html>
"""


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, format: str, *args) -> None:
        return

    def send_json(self, obj: dict, status: int = 200) -> None:
        data = json.dumps(obj).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(data)

    def read_json(self) -> dict:
        length = int(self.headers.get("Content-Length") or 0)
        if length <= 0 or length > 1024 * 1024:
            return {}
        try:
            return json.loads(self.rfile.read(length).decode("utf-8"))
        except Exception:
            return {}

    def proxy_websocket(self) -> None:
        start_websockify()
        upstream = None
        for _ in range(15):
            try:
                upstream = socket.create_connection(("127.0.0.1", WS_PORT), timeout=3)
                break
            except OSError:
                time.sleep(0.2)
        if upstream is None:
            self.send_error(502, "websockify unavailable")
            return
        try:
            req_lines = [f"{self.command} {self.path} HTTP/1.1"]
            for k, v in self.headers.items():
                req_lines.append(f"{k}: {v}")
            req_lines.append("")
            req_lines.append("")
            upstream.sendall("\r\n".join(req_lines).encode("latin-1"))
            client = self.connection
            client.setblocking(False)
            upstream.setblocking(False)
            sockets = [client, upstream]
            while True:
                readable, _, exceptional = select.select(sockets, [], sockets, 60)
                if exceptional or not readable:
                    break
                for sock in readable:
                    data = sock.recv(65536)
                    if not data:
                        return
                    target = upstream if sock is client else client
                    target.setblocking(True)
                    target.sendall(data)
                    target.setblocking(False)
        except OSError:
            pass
        finally:
            try:
                upstream.close()
            except OSError:
                pass
            self.close_connection = True

    def do_GET(self) -> None:
        parsed = urllib.parse.urlparse(self.path)
        path = parsed.path
        if path == "/websockify" and self.headers.get("Upgrade", "").lower() == "websocket":
            self.proxy_websocket()
            return
        if path == "/" or path == "/index.html":
            data = INDEX_HTML.encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(data)))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(data)
            return
        if path == "/api/status":
            with LOCK:
                dl = dict(DL_STATE)
                log = list(VM_LOG[-60:])
            self.send_json({
                "ok": True,
                "running": vm_running(),
                "config": load_config(),
                "isos": list_files(ISO_DIR, (".iso", ".img", ".qcow2")),
                "disks": list_files(DISK_DIR, (".qcow2", ".img")),
                "download": dl,
                "log": log,
            })
            return
        if path.startswith("/novnc/"):
            rel = urllib.parse.unquote(path[len("/novnc/"):])
            if not rel:
                rel = "vnc.html"
            root = os.path.realpath(NOVNC_DIR)
            full = os.path.realpath(os.path.join(root, rel))
            if not full.startswith(root + os.sep) or not os.path.isfile(full):
                self.send_error(404)
                return
            mime = mimetypes.guess_type(full)[0] or "application/octet-stream"
            size = os.path.getsize(full)
            self.send_response(200)
            self.send_header("Content-Type", mime)
            self.send_header("Content-Length", str(size))
            self.end_headers()
            with open(full, "rb") as f:
                while True:
                    chunk = f.read(65536)
                    if not chunk:
                        break
                    self.wfile.write(chunk)
            return
        self.send_error(404)

    def do_POST(self) -> None:
        parsed = urllib.parse.urlparse(self.path)
        path = parsed.path
        if path == "/api/config":
            saved = save_config(self.read_json())
            self.send_json({"ok": True, "config": saved})
            return
        if path == "/api/vm/start":
            self.send_json(start_vm(load_config()))
            return
        if path == "/api/vm/stop":
            body = self.read_json()
            self.send_json(stop_vm(force=bool(body.get("force", False))))
            return
        if path == "/api/disk/create":
            body = self.read_json()
            raw_name = str(body.get("name", "")).strip()
            if not raw_name.lower().endswith(".qcow2"):
                raw_name += ".qcow2"
            fname = safe_name(raw_name)
            try:
                size_gb = int(body.get("sizeGb", 4))
            except Exception:
                size_gb = 4
            if not fname or size_gb < 1 or size_gb > 64:
                self.send_json({"ok": False, "error": "Invalid disk name or size (1–64 GB)"}, 400)
                return
            dest = os.path.join(DISK_DIR, fname)
            if os.path.exists(dest):
                self.send_json({"ok": False, "error": "Disk already exists"}, 409)
                return
            res = subprocess.run(["qemu-img", "create", "-f", "qcow2", dest, f"{size_gb}G"], capture_output=True, text=True)
            if res.returncode != 0:
                self.send_json({"ok": False, "error": res.stderr or "qemu-img failed"}, 500)
                return
            append_log(f"Created disk {fname} ({size_gb} GB)")
            self.send_json({"ok": True, "name": fname})
            return
        if path == "/api/iso/download":
            body = self.read_json()
            ok, msg = start_iso_download(str(body.get("url", "")), str(body.get("name", "")))
            self.send_json({"ok": ok, "name" if ok else "error": msg}, 200 if ok else 400)
            return
        if path == "/api/iso/upload":
            qs = urllib.parse.parse_qs(parsed.query)
            fname = safe_name((qs.get("name") or [""])[0])
            if not fname:
                self.send_json({"ok": False, "error": "Invalid filename"}, 400)
                return
            if not fname.lower().endswith((".iso", ".img", ".qcow2")):
                fname += ".iso"
            remaining = int(self.headers.get("Content-Length") or 0)
            if remaining <= 0:
                self.send_json({"ok": False, "error": "Empty upload"}, 400)
                return
            dest = os.path.join(ISO_DIR, fname)
            tmp = dest + ".part"
            try:
                with open(tmp, "wb") as out:
                    while remaining > 0:
                        chunk = self.rfile.read(min(262144, remaining))
                        if not chunk:
                            break
                        out.write(chunk)
                        remaining -= len(chunk)
                os.replace(tmp, dest)
                append_log(f"Uploaded ISO: {fname}")
                self.send_json({"ok": True, "name": fname})
            except Exception as e:
                if os.path.exists(tmp):
                    os.remove(tmp)
                self.send_json({"ok": False, "error": str(e)}, 500)
            return
        if path in ("/api/iso/delete", "/api/disk/delete"):
            if vm_running():
                self.send_json({"ok": False, "error": "Stop the VM before deleting files"}, 409)
                return
            folder = ISO_DIR if path == "/api/iso/delete" else DISK_DIR
            fname = safe_file(self.read_json().get("name", ""), folder)
            if not fname:
                self.send_json({"ok": False, "error": "File not found"}, 404)
                return
            os.remove(os.path.join(folder, fname))
            append_log(f"Deleted {fname}")
            self.send_json({"ok": True})
            return
        self.send_error(404)


def shutdown(*_args) -> None:
    stop_vm(force=True)
    global WS_PROC
    if WS_PROC is not None and WS_PROC.poll() is None:
        try:
            WS_PROC.terminate()
            WS_PROC.wait(timeout=2)
        except Exception:
            try:
                WS_PROC.kill()
            except Exception:
                pass
    sys.exit(0)


def main() -> None:
    ensure_dirs()
    signal.signal(signal.SIGTERM, shutdown)
    signal.signal(signal.SIGINT, shutdown)
    start_websockify()
    server = ThreadingHTTPServer(("0.0.0.0", PORT), Handler)
    server.daemon_threads = True
    append_log(f"QEMU Manager listening on 0.0.0.0:{PORT}")
    server.serve_forever()


if __name__ == "__main__":
    main()
