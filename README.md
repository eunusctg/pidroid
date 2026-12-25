<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/logo/pidroid-logo-dark.svg">
    <img src="docs/logo/pidroid-logo-light.svg" alt="PiDroid: turn any Android phone into a 24/7 home and web server" width="520">
  </picture>
</p>

<h1 align="center">PiDroid</h1>
<p align="center"><strong>Turn any Android phone into a 24/7 self-hosted home server, web hosting panel, real-time messaging &amp; calling hub, and AI companion — no root or Termux required.</strong></p>
<p align="center"><sub>Note: <strong>PiDroid</strong> is not affiliated with, endorsed by, or related to Raspberry Pi or the mathematical symbol &ldquo;pi&rdquo;.</sub></p>

<p align="center">
  <a href="https://github.com/eunusctg/pidroid/releases/latest"><img src="https://img.shields.io/github/v/release/eunusctg/pidroid?label=stable&color=059669&style=for-the-badge" alt="Stable Release"></a>
  <a href="https://github.com/eunusctg/pidroid/releases/tag/debug-latest"><img src="https://img.shields.io/github/v/release/eunusctg/pidroid?include_prereleases&label=debug&color=0284c7&style=for-the-badge" alt="Debug Release"></a>
  <a href="https://github.com/eunusctg/pidroid/actions/workflows/build-debug-apk.yml"><img src="https://img.shields.io/github/actions/workflow/status/eunusctg/pidroid/build-debug-apk.yml?branch=main&label=CI&style=for-the-badge" alt="Build Status"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0-2ce5b5?style=for-the-badge" alt="License GPL-3.0"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-2ce5b5?style=for-the-badge" alt="Android 8+">
  <img src="https://img.shields.io/badge/root-not%20needed-38bdf8?style=for-the-badge" alt="No root required">
</p>

<p align="center">
  <strong>
    <a href="https://github.com/eunusctg/pidroid/releases/latest">Download Stable APK</a> ·
    <a href="https://github.com/eunusctg/pidroid/releases/tag/debug-latest">Download Debug APK</a> ·
    <a href="https://github.com/eunusctg/pidroid/releases">All Releases</a> ·
    <a href="#whats-new--highlights">Highlights</a> ·
    <a href="#what-runs-on-the-phone">62+ Apps</a> ·
    <a href="https://github.com/eunusctg/pidroid/issues">Issues</a>
  </strong>
</p>

That spare phone in your drawer has a CPU, camera, Wi-Fi, and storage. **PiDroid transforms it into a complete 24/7 self-hosted server, web hosting control panel, and real-time communications backend**: LiveKit, coturn, Matrix (Conduit E2EE), Prosody (XMPP), RustFS (S3), MiroTalk P2P, aaPanel, WordPress, WooCommerce, OpenCart, Drupal, MyBB, SMF, Flarum, Discourse, MediaWiki, Grav, Ghost, Directus, Laravel, Next.js, FastAPI, MariaDB/MySQL, PostgreSQL, Valkey, Caddy with SSL/TLS, Cloudflare Tunnels, Tailscale, Jellyfin, Immich, Home Assistant, QEMU, Teldrive, and **AI + cloud sync** — all inside one APK.

<p align="center">
  <img src="docs/screenshots/pidroid%20web.png" width="1000" alt="PiDroid web dashboard overview with server health and live vitals">
</p>

<p align="center"><em>Dashboard screenshots use the web dashboard with mock API data. Phone screenshots are from an emulator.</em></p>

## What's New & Highlights

| Feature | What you get |
|---|---|
| **Redesigned Emblem & Onboarding** | Crisp new server-node **PiDroid** logo and adaptive icon (completely free of math/Pi imagery), seamless splash-to-onboarding launch flow (never flashes the main screen first), swipeable 4-slide tutorial with **Skip**, live **permission checklist**, and a clear **phone warmth warning**. |
| **Android 17 Alpine Reliability** | Bounded `proot` seccomp/clock compatibility probe with automatic plain-ptrace fallback prevents first-time Alpine installs (e.g., Discourse) from stalling on `Configuring Alpine…`. |
| **62+ Self-Hosted Apps & CMS** | WordPress, WooCommerce, OpenCart, aaPanel, Drupal, MyBB, SMF, Flarum, Discourse, MediaWiki, Grav, DokuWiki, Ghost, Directus, Roundcube, Kanboard, PocketBase, FreshRSS, Linkding, ntfy, Gotify, Jellyfin, Immich, Home Assistant, Gitea, n8n, Uptime Kuma, QEMU, Teldrive, and more. |
| **WhatsApp-Style Real-Time Backend** | One-tap **LiveKit** WebRTC SFU, **coturn** TURN/STUN relay, **Conduit** (Matrix E2EE homeserver), **Prosody** (XMPP chat with Stream Management), **RustFS** (S3 object storage for media/voice notes), and **MiroTalk P2P** video calls. |
| **Built for 24/7 Reliability** | Low-latency Wi-Fi lock (`WIFI_MODE_FULL_LOW_LATENCY`), wake &amp; multicast locks, automatic alarm recovery on unexpected kill (cancelled cleanly on manual stop), startup backoff retries, and leak-free supervisor process management. |
| **Virtual PC Keyboard & Mouse** | Built-in quick-access PC keyboard and virtual mouse controls across Overview, Control Panel, and Settings for managing terminals and QEMU guest VMs directly from your phone. |
| **Automatic Update Notifications** | Installed **debug** and **stable** builds automatically check GitHub Releases and notify users whenever a newer APK is published — on launch, in the background, or manually in **Settings**. |
| **Zero Telemetry & Open Source** | Full GPL-3.0 source code, pinned SHA-256 / immutable `@sha256:` image digests, and reproducible GitHub Actions builds with checksums. |

## Downloads

PiDroid requires **Android 8.0+**. A 64-bit (`arm64-v8a`) device is recommended; Immich, Home Assistant, Jellyfin, Uptime Kuma, Gitea, Memos, Navidrome, Ghost, Directus, Drupal, MediaWiki, Roundcube, Kanboard, aaPanel, MiroTalk, Conduit, RustFS, and local `llama.cpp` require 64-bit ARM. Local `llama.cpp` also requires Android 10+.

| Channel | APK | Checksum | Release Page |
|---|---|---|---|
| **Stable (Signed Production)** | [pidroid-release.apk](https://github.com/eunusctg/pidroid/releases/latest/download/pidroid-release.apk) | [SHA256SUMS.txt](https://github.com/eunusctg/pidroid/releases/latest/download/SHA256SUMS.txt) | [Latest Release](https://github.com/eunusctg/pidroid/releases/latest) |
| **Debug (Latest CI Build)** | [pidroid-debug.apk](https://github.com/eunusctg/pidroid/releases/download/debug-latest/pidroid-debug.apk) | [SHA256SUMS.txt](https://github.com/eunusctg/pidroid/releases/download/debug-latest/SHA256SUMS.txt) | [debug-latest](https://github.com/eunusctg/pidroid/releases/tag/debug-latest) |

Install on your phone by opening the APK and allowing installation from your browser or file manager, or via ADB:

```sh
adb install pidroid-release.apk   # or pidroid-debug.apk
```

### Automatic Update Notifications & CI/CD

- Every installed copy of PiDroid (**both debug and stable**) automatically checks GitHub Releases (`eunusctg/pidroid`) on resume and in the background, posting a notification once per new build with a direct tap-to-open release link.
- You can toggle notifications or run an immediate check under **Settings → About → Update notifications / Check for updates now**.
- You can replay the welcome tutorial, thermal warning, and permission checklist anytime under **Settings → About → Welcome guide &amp; permissions**.
- Built with **Kotlin**, **Android SDK**, **Caddy**, **Alpine Linux / proot**, **LiveKit**, **QEMU**, and **GitHub Actions**.

## Thermal & 24/7 Care

Running self-hosted servers 24/7 — especially **LiveKit video rooms**, **QEMU virtual machines**, **Discourse**, or **Jellyfin transcoding** — uses continuous CPU and battery power and **may make your phone feel warm**:

- Place the device on a cool, ventilated surface away from direct sunlight.
- Remove thick protective cases while running heavy workloads or charging continuously.
- Use **Battery guard** and monitor live **Temperature** tiles inside the **PiDroid** Overview screen.
- Pause heavy apps if the phone gets hot.

## Getting started

1. Install **PiDroid** and launch the app.
2. Watch (or **Skip**) the animated onboarding tutorial, review the **phone warmth warning**, and grant the permissions you need (Background activity, Camera &amp; mic, Files &amp; storage, Notifications).
3. Tap **Start server**. Copy the dashboard address (for example `http://192.168.1.20:8800`). **Dashboard login** shows the generated password.
4. Open the dashboard from any browser on your LAN (or tap **Open control panel** on the phone) and install the modules or **1-Click Software** you want.
5. For SSH/SFTP, add your public key (`~/.ssh/id_ed25519.pub`) under **Settings → SSH public keys**:

```sh
ssh -p 8022 <phone-ip>                     # shell; `alpine` enters Alpine Linux
sftp -P 8022 <phone-ip>                    # files; websites live in www/
ssh -p 8022 <phone-ip> torrent 'magnet:?…' # download into Media/Downloads
ssh -p 8022 <phone-ip> torrent list        # progress
```

For remote access behind CGNAT without router port forwarding, enable **Tailscale** (private tailnet or Headscale) or **Cloudflare Tunnel** (public hostname routed to your local service/site port).

## What runs on the phone

| Service | What it does | Default port |
|---|---|---|
| Dashboard | Live vitals, Web Hosting, 1-Click Software, modules, files, terminal & settings | 8800 |
| SSH & SFTP | Public-key login, file transfer and SSH port forwarding | 8022, configurable |
| Caddy (Web Hosting) | Serves `~/www`, 1-Click apps, PHP/Node/Python/Go sites, SSL & reverse proxies | 8080 / 8443 |
| LiveKit | WebRTC SFU server for 1:1 and group voice/video calls (TCP ICE 7881, UDP mux 7882) | 7880 |
| coturn (TURN/STUN) | Media relay for WebRTC calls across mobile data and strict NATs (relay 49152–49200) | 3478 |
| Conduit (Matrix) | Fast Rust E2EE messaging homeserver (Element, Fluffychat, SchildiChat compatible) | 6167 |
| Prosody (XMPP) | Lightweight Lua XMPP chat server with offline messages, XEP-0198 &amp; WS/BOSH (C2S 5222) | 5280 |
| RustFS (S3 Storage) | Apache-2.0 S3-compatible object storage for media &amp; attachments (S3 API 9000) | 9001 |
| MiroTalk P2P | Self-hosted WebRTC video calls, screen sharing, whiteboard &amp; file sharing | 8107 |
| aaPanel | Web hosting control panel (`aapanel/aapanel:lib`) under proot | 7800 |
| QEMU | Lightweight VM manager for running Linux, Android-x86, or Windows guests (noVNC) | 8106 |
| Teldrive | Use Telegram as cloud storage with web UI and streaming | 8105 |
| MariaDB | SQL database server (MySQL drop-in) for WordPress, Laravel, Flarum & PHP apps | 3306 |
| PostgreSQL | Relational SQL database server with SCRAM-SHA-256 auth | 5432 |
| phpMyAdmin | Web database manager for MariaDB / MySQL | 8082 |
| Adminer | Unified web database manager for PostgreSQL, MariaDB, and SQLite | 8084 |
| Discourse | Community forum & discussion CMS (PostgreSQL + Valkey + Rails) | 8094 |
| Ghost | Blogging, publishing & newsletter CMS (SQLite, 64-bit phones) | 2368 |
| Directus | Headless CMS & SQL data studio (SQLite, 64-bit phones) | 8055 |
| DokuWiki | Flat-file wiki & documentation CMS (no database needed) | 8088 |
| PocketBase | Backend, admin CMS & realtime SQLite database (64-bit phones) | 8091 |
| FreshRSS | Self-hosted RSS & Atom feed reader (SQLite, 64-bit phones) | 8086 |
| Linkding | Self-hosted bookmark manager with search & tags (64-bit phones) | 9090 |
| ntfy | HTTP pub-sub push notification server (64-bit phones) | 8092 |
| Gotify | Push notification server with web UI & REST API (64-bit phones) | 8093 |
| MyBB | Classic open-source forum CMS (SQLite 3, no MySQL needed) | 8087 |
| SMF | Simple Machines Forum with MariaDB sidecar | 8101 |
| WooCommerce | WordPress + WooCommerce online store with MariaDB sidecar | 8102 |
| OpenCart | Open-source PHP e-commerce storefront with MariaDB sidecar | 8103 |
| Flarum | Modern PHP discussion forum with MariaDB sidecar | 8104 |
| Grav | Flat-file CMS with Admin panel (no database required) | 8097 |
| Drupal | Enterprise CMS with PHP 8.4 & SQLite 3 (64-bit phones) | 8089 |
| MediaWiki | Collaborative wiki CMS (SQLite 3, 64-bit phones) | 8098 |
| Roundcube | Browser-based IMAP webmail client (SQLite, 64-bit phones) | 8099 |
| Kanboard | Lightweight Kanban project board (SQLite, 64-bit phones) | 8100 |
| Valkey (Redis) | In-memory cache and message broker | 6379 |
| Jellyfin | Media library with phone hardware encoding through MediaCodec | 8096 |
| Audiobookshelf | Audiobook and podcast libraries with listening progress | 13378 |
| Immich | Photo/video backup; machine learning disabled | 2283 |
| qBittorrent | Downloads into Jellyfin’s shared Media folder | 8081 |
| aria2 | Lightweight torrent client driven by Radarr/Sonarr over RPC | 6800 |
| Prowlarr | Torrent indexers synced to Radarr and Sonarr | 9696 |
| Cloudflare solver | Passes Cloudflare browser checks for Prowlarr via WebView | 8191 |
| Radarr / Sonarr | Find, download and file movies / TV shows | 7878 / 8989 |
| Jellyseerr (Seerr) | Search and request page that feeds Radarr and Sonarr | 5055 |
| Home Assistant | Network and cloud integrations (64-bit phones) | 8123 |
| IPCam | Live camera, photos, motion clips, microphone and spoken announcements | 8800 |
| Local AI | llama.cpp, chat, routines, OpenAI-compatible API at `/v1` | 8090 |
| AdGuard Home | DNS filtering, blocklists and query logs | UI 3000, DNS 1053 |
| Eclipse Mosquitto | Password-protected MQTT broker for Home Assistant & IoT | 18830 |
| Mail (Stalwart) | SMTP, IMAP and JMAP for your own domain; web admin | 2525, 2587, 4650, 9930, 8825 |
| Syncthing | Peer-to-peer folder sync with your computers and phones | UI 8384, sync 22000 |
| Vaultwarden | Self-hosted Bitwarden password manager | 8000 |
| filex | File sharing with links, requests, accounts & WebDAV | 5212 |
| Minecraft (Paper) | Minecraft Java Edition server on 64-bit phones | TCP 25565 |
| n8n | Visual workflow automation with webhooks and APIs | 5678 |
| Node-RED | Low-code flow editor for IoT, MQTT and home automation | 1880 |
| Uptime Kuma | Self-hosted uptime monitor and status pages (64-bit phones) | 3001 |
| Gitea | Lightweight self-hosted Git service with PRs and issues (64-bit phones) | 3030 |
| Memos | Lightweight Markdown note-taking and knowledge base (64-bit phones) | 5230 |
| Navidrome | Personal music streaming server (64-bit phones) | 4533 |
| Romm | Retro games ROM library (64-bit phones) | 8095 |
| Fireshare | Game clips and video gallery | 8010 |
| OpenTubeX Sync | Sync server for OpenTubeX subscriptions and history | 8180 |
| YTPTube | Web interface for `yt-dlp` (64-bit phones) | 8480 |
| opencode | Web AI coding agent reached over Tailscale/private domain (64-bit phones) | 4096 |
| BrightBean Studio | Social media scheduling and media library (64-bit phones) | 8020 |
| Network tools | Discovery, ping, traceroute, DNS, nmap, HTTP checks, whois, speed tests | 8800 |
| Wake on LAN / Battery guard / IR blaster | LAN power control, charge threshold automation, IR emitter | 8800 |
| Wi-Fi repeater | Wi-Fi Direct network with HTTP, SOCKS5 and PAC proxies | 8282, 8283, 8284 |
| Cluster | Paired phones, service management and moves over mTLS | 8801 |
| MCP server | Assistant tools with separate token (off by default) | 8800, `/mcp` |
| Tailscale / Cloudflare Tunnel | Private / public remote access | Service-dependent |

## Phone app, dashboard & tools

<p>
  <img src="docs/screenshots/phone-main.png" width="210" alt="PiDroid phone overview with server vitals">
  <img src="docs/screenshots/phone-apps.png" width="210" alt="PiDroid app library with install and update controls">
  <img src="docs/screenshots/phone-settings.png" width="210" alt="PiDroid settings in OLED black theme">
</p>

- **Dock mode:** Standby clock with live server, battery, CPU, memory, and storage tiles plus OLED care.
- **MacroPads & PiDroid Desktop:** Stream-deck-style button grid and wireless webcam companion (`desktop/`).
- **Direct Share:** Encrypted browser-to-browser LAN transfers over WebRTC (`/share/`).
- **Viewer password:** Optional read-only login for Overview, Modules, and Deployments.
- **USB & SD Card NAS:** Attach removable drives and move media/app libraries per module.
- **Module backups & restore:** Scheduled or on-demand `.hdmove` archives to local storage or USB drives.
- **Optional root features:** Off by default; keeps PiDroid 100% root-free unless explicitly enabled.

## Security & privacy

- **No telemetry:** PiDroid sends no analytics, tracking, or crash reports. It connects to the internet only for features you actively use (installing apps/frameworks/models, tunnels, Tailscale, DDNS, or update checks).
- **Locked down by default:** SSH uses public keys only; the dashboard uses a generated password with expiring `HttpOnly`/`SameSite` sessions and rate limiting; secrets are encrypted with Android Keystore; MCP requires its own token and is off by default.
- Use **Tailscale** or **Cloudflare Tunnel** for remote HTTPS access instead of exposing HTTP port `8800` directly to the public internet.

## Building from source

Requires **JDK 17+** and the **Android SDK** (prebuilt native daemons are bundled under `app/src/main/jniLibs/`).

```sh
# Build the debug APK
./gradlew :app:assembleDebug
# Output: app/build/outputs/apk/debug/app-debug.apk

# Run unit tests
./gradlew :app:testDebugUnitTest

# Run dashboard & catalog Node checks
node --test tests/apps-update.test.cjs tests/dashboard-redesign.test.cjs tests/module-hardening.test.cjs
```

## About & license

**PiDroid** (`eunusctg/pidroid`) is an open-source 24/7 Android home server, web hosting panel, messaging & calling backend, and dashboard platform licensed under the [GNU General Public License v3.0](LICENSE). Bundled components retain their respective licenses; see [THIRD_PARTY.md](THIRD_PARTY.md).
