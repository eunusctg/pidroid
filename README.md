<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/logo/pidroid-logo-dark.svg">
    <img src="docs/logo/pidroid-logo-light.svg" alt="piDroid: turn an old Android phone into a home and web server" width="520">
  </picture>
</p>

<h1 align="center">piDroid</h1>
<p align="center"><strong>Turn any old Android phone into a powerful home server, aaPanel-style web host, and AI companion — no root or Termux required.</strong></p>

<p align="center">
  <a href="https://github.com/eunusctg/pidroid/releases/latest"><img src="https://img.shields.io/github/v/release/eunusctg/pidroid?label=stable&color=2ea043&style=for-the-badge" alt="Stable Release"></a>
  <a href="https://github.com/eunusctg/pidroid/releases/tag/debug-latest"><img src="https://img.shields.io/github/v/release/eunusctg/pidroid?include_prereleases&label=debug&color=1f6feb&style=for-the-badge" alt="Debug Release"></a>
  <a href="https://github.com/eunusctg/pidroid/actions/workflows/build-debug-apk.yml"><img src="https://img.shields.io/github/actions/workflow/status/eunusctg/pidroid/build-debug-apk.yml?branch=main&label=CI&style=for-the-badge" alt="Build Status"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0-3ddc84?style=for-the-badge" alt="License GPL-3.0"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3ddc84?style=for-the-badge" alt="Android 8+">
  <img src="https://img.shields.io/badge/root-not%20needed-00e5ff?style=for-the-badge" alt="No root required">
</p>

<p align="center">
  <strong>
    <a href="https://github.com/eunusctg/pidroid/releases/latest">Download Stable APK</a> ·
    <a href="https://github.com/eunusctg/pidroid/releases/tag/debug-latest">Download Debug APK</a> ·
    <a href="https://github.com/eunusctg/pidroid/releases">All Releases</a> ·
    <a href="#whats-new--highlights">Highlights</a> ·
    <a href="#what-runs-on-the-phone">49+ Apps</a> ·
    <a href="https://github.com/eunusctg/pidroid/issues">Issues</a>
  </strong>
</p>

That spare phone in your drawer has a CPU, camera, Wi-Fi, and storage. **piDroid transforms it into a complete self-hosted server, web hosting control panel, and AI-powered assistant**: WordPress, Drupal, MyBB, Discourse, MediaWiki, Grav, Ghost, Directus, Laravel, Flarum, Next.js, FastAPI, MariaDB/MySQL, PostgreSQL, Caddy with SSL/TLS, Cloudflare Tunnels, Jellyfin, Immich, Home Assistant, a home NAS, and **Gemini AI + Firestore cloud sync** — all inside one APK.

<p align="center">
  <img src="docs/screenshots/pidroid%20web.png" width="1000" alt="piDroid web dashboard overview with server health and live vitals">
</p>

<p align="center"><em>Dashboard screenshots use the web dashboard with mock API data. Phone screenshots are from an emulator.</em></p>

## What's New & Highlights

| Feature | What you get |
|---|---|
| **49+ Self-Hosted Apps & CMS** | WordPress, Drupal, MyBB, Discourse, MediaWiki, Grav, DokuWiki, Ghost, Directus, Roundcube, Kanboard, PocketBase, FreshRSS, Linkding, ntfy, Gotify, Jellyfin, Immich, Home Assistant, Gitea, n8n, Uptime Kuma, and more. |
| **Gemini AI & Cloud Sync** | Built-in **Gemini & Cloud** screen powered by **Firebase AI Logic** (no API key needed) and **App Check**, plus Google Sign-In and private **Firestore** sync for server notes and saved AI answers. |
| **Automatic Update Notifications** | Installed **debug** and **stable** builds automatically check GitHub Releases and notify users whenever a newer APK is published — on launch, in the background, or manually in **Settings**. |
| **3D Tactile UI & Smooth Motion** | Layered elevation, subtle 3D press/tilt animations, vector icons across all 49 apps, and GPU-composited card hover depth in the web dashboard (respecting reduced-motion preferences). |
| **Zero Telemetry & Open Source** | Full GPL-3.0 source code, pinned SHA-256 / immutable image versions, and reproducible GitHub Actions builds with checksums. |

## Downloads

piDroid requires **Android 8.0+**. A 64-bit (`arm64-v8a`) device is recommended; Immich, Home Assistant, Jellyfin, Uptime Kuma, Gitea, Memos, Navidrome, Ghost, Directus, Drupal, MediaWiki, Roundcube, Kanboard, and local `llama.cpp` require 64-bit ARM. Local `llama.cpp` also requires Android 10+.

| Channel | APK | Checksum | Release Page |
|---|---|---|---|
| **Stable (Signed Production)** | [pidroid-release.apk](https://github.com/eunusctg/pidroid/releases/latest/download/pidroid-release.apk) | [SHA256SUMS.txt](https://github.com/eunusctg/pidroid/releases/latest/download/SHA256SUMS.txt) | [Latest Release](https://github.com/eunusctg/pidroid/releases/latest) |
| **Debug (Latest CI Build)** | [pidroid-debug.apk](https://github.com/eunusctg/pidroid/releases/download/debug-latest/pidroid-debug.apk) | [SHA256SUMS.txt](https://github.com/eunusctg/pidroid/releases/download/debug-latest/SHA256SUMS.txt) | [debug-latest](https://github.com/eunusctg/pidroid/releases/tag/debug-latest) |

Install on your phone by opening the APK and allowing installation from your browser or file manager, or via ADB:

```sh
adb install pidroid-release.apk   # or pidroid-debug.apk
```

### Automatic Update Notifications & CI/CD

- Every installed copy of piDroid (**both debug and stable**) automatically checks GitHub Releases (`eunusctg/pidroid`) on resume and in the background, posting a notification once per new build with a direct tap-to-open release link.
- You can toggle notifications or run an immediate check under **Settings → About → Update notifications / Check for updates now**.
- Pushing to `main` runs **`.github/workflows/build-debug-apk.yml`** to build and publish `debug-latest` with embedded build timestamp and `SHA256SUMS`.
- Pushing a `v*` tag (e.g. `v2.1.0`) or manually dispatching **`.github/workflows/build-release-apk.yml`** builds and publishes the signed production release APK.
- Built with **Kotlin**, **Android SDK**, **Material 3 Expressive UI**, **Caddy**, **Alpine Linux / proot**, **Firebase AI Logic + Firestore + App Check**, and **GitHub Actions**.

## Who piDroid is for

- **A pocket web hosting panel.** Host WordPress, Drupal, MyBB, Discourse, MediaWiki, Grav, Laravel, Flarum, custom PHP CMS sites, Next.js, React (Vite SPA), Express APIs, FastAPI backends, and static websites on Caddy with SSL certificates, Cloudflare Tunnels, MariaDB/MySQL, PostgreSQL, and Redis/Valkey.
- **A personal file server without a PC running 24/7.** Turn a spare Android phone into a home NAS for documents, photos, and backups accessible over your LAN, Tailscale, or Cloudflare Tunnel.
- **A second life for spare Android phones.** Run Jellyfin, Immich, Home Assistant, Gitea, Uptime Kuma, Navidrome, Memos, Gemini AI, and local AI right on hardware you already own.

## Web Hosting (aaPanel-style) & 1-Click Software

Open **Web Hosting** in the piDroid dashboard to manage websites, databases, SSL certificates, and language runtimes from one place:

- **1-Click Software Installer (`1-Click Software` tab):**
  - **CMS & PHP Frameworks:** WordPress, Laravel (with `/public` routing, Composer, `APP_KEY` & SQLite migration), Flarum (with `/public` routing & Composer), Custom PHP CMS, Static HTML Site
  - **JavaScript / Full-Stack:** Next.js (`npm install`, `npm run build` & production server), React + Vite SPA (History API fallback built into Caddy's root), Express API
  - **Python:** FastAPI (isolated `.venv` with Uvicorn managed by Caddy)
  - Auto-allocates free HTTP/SSL ports, enables Caddy, installs missing runtimes, builds/extracts the app, and starts supervised workers in a single click.
- **Full Runtime Stack:** PHP 8.4 (with `pdo_mysql`, `mysqli`, `pdo_pgsql`, `pgsql`, `pdo_sqlite`, `sqlite3`, `redis`, `gd`, `intl`, `zip`, `mbstring`, `curl`, `opcache`, and more), Composer, Node.js, Python 3 + `uv`/pip, and Go.
- **Databases & Managers:** MariaDB (MySQL drop-in), PostgreSQL, Valkey (Redis), phpMyAdmin, and Adminer.
- **Domains, SSL & Tunnels:** Internal/self-signed TLS, Let's Encrypt / ACME certificates, custom PEM certificates, force HTTPS redirect, basic auth, CORS, security headers, custom headers, and full **Cloudflare Tunnel** compatibility.

## Getting started

1. Install `pidroid-debug.apk` and open **piDroid**.
2. Tap **Start server**. Copy the dashboard address (for example `http://192.168.1.20:8800`). **Dashboard login** shows the generated password.
3. Allow background execution: **Settings → Battery settings → allow**. Follow the Android 12+ child-process limit guidance inside the app.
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
| Grav | Flat-file CMS with Admin panel (no database required) | 8097 |
| Drupal | Enterprise CMS with PHP 8.4 & SQLite 3 (64-bit phones) | 8089 |
| MediaWiki | Collaborative wiki CMS powering Wikipedia (SQLite 3, 64-bit phones) | 8098 |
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

## How much memory and CPU each module needs

Typical figures so you can plan what fits on your phone. Modules you turn off use no memory or CPU.

| Module | Memory | CPU | When it works hardest |
|---|---|---|---|
| SSH & SFTP | about 10 MB | low | A little more while copying files over SFTP. |
| Web hosting (Caddy) | 40–60 MB | low | Grows with traffic to your sites. |
| Cloudflare Tunnel | 30–60 MB | low | Grows with the traffic it carries. |
| Tailscale | 40–80 MB | medium | Encrypts traffic in software, so large transfers keep a core busy. |
| IPCam | 50–120 MB | medium | Only while streaming or recording. Uses more battery and warms the phone. |
| Local AI (llama.cpp) | model size + 0.3–1 GB | high | Every core while it answers, nothing in between. A 1.5B model needs about 1.5 GB in all, a 3B model about 2.5 GB. |
| Wake on LAN | under 1 MB | low | Runs only while sending a wake-up packet. |
| Battery guard | under 1 MB | low | Checks the battery once a minute and sends one request when the plug has to switch. |
| IR blaster | under 1 MB | low | Runs only while sending an infrared signal. |
| Wi-Fi repeater | 10–30 MB | medium | Grows with the traffic of the devices on its network. |
| Network tools | about 5 MB | low | Scans and speed tests run only when you start them. |
| Jellyfin | 200–450 MB | high | Light when your devices play files as they are. Converting video decodes it in software and can use every core. |
| Audiobookshelf | 115–125 MB | low | Direct playback uses little CPU. Scans and audio conversion can use more. |
| qBittorrent | 40–150 MB | medium | Grows with the number of active torrents. Checking a finished download is busy for a moment. |
| aria2 | 10–30 MB | low | Grows with the number of active torrents; no web page of its own to keep in memory. |
| Prowlarr | 150–200 MB | low | Busy for a few seconds during each search. |
| Cloudflare solver | 20–40 MB idle, 100–250 MB while checking | medium | Opens a page in this phone's WebView only while Prowlarr needs a Cloudflare check passed. |
| Radarr | 180–300 MB | low | Busier while importing downloads or rescanning a large library. |
| Sonarr | 200–300 MB | low | Busier while importing downloads or rescanning a large library. |
| Jellyseerr (Seerr) | 190–300 MB | low | Mostly idle; looks up movies and shows when you browse. |
| Home Assistant | 300–500 MB | medium | Depends on your integrations; low for most homes. |
| Immich | 0.8–1.5 GB | high | Thumbnails and video conversion after uploads use every core, then it settles. Face and object recognition stay off. |
| AdGuard Home | 40–100 MB | low | Bigger blocklists use more memory. |
| Eclipse Mosquitto | 5–15 MB (estimate) | low | Depends on connected devices and queued messages. |
| Mail (Stalwart) | 80–200 MB | low | Spam checks add a little for each message. |
| Syncthing | 40–150 MB | medium | Grows with the number of files it keeps in sync. Scanning and hashing new or changed files keeps a core busy for a while. |
| Vaultwarden | 30–90 MB | low | About 32 MB idle; rises briefly during Argon2 logins or vault sync. |
| filex | 70–200 MB | medium | About 70 MB idle. After large uploads, indexing for search and making thumbnails keep a core busy for a while. |
| Minecraft (Paper) | up to 1 GB heap + Java overhead | high | World generation raises CPU use. The Java heap is 1 GB by default; change it in the server settings. |
| n8n | 400–650 MB | medium | About 400 MB idle; rises while running workflows and code nodes. |
| Node-RED | 110–150 MB | low | About 115 MB idle; rises with busy flows and extra palette nodes. Nodes that need native builds cannot be installed from the palette. |
| Romm | 450–800 MB | medium | MariaDB and the Python processes stay resident; scraping a new library keeps a core busy for a while. |
| Fireshare | 200–400 MB | medium | About 200 MB idle; making thumbnails and transcoded previews after an upload keeps a core busy for a while. |
| OpenTubeX Sync | 20–40 MB | low | About 21 MB idle; a sync uses a little CPU for a moment. |
| YTPTube | 135–400 MB | medium | Mostly idle between downloads; downloading, merging and converting with ffmpeg keep a core busy while a video is processed. |
| opencode | 340–600 MB | medium | Mostly idle between requests; while the agent builds or indexes a project or runs commands, CPU and memory use rise. |
| BrightBean Studio | 220–450 MB | medium | PostgreSQL, Gunicorn and the background worker stay resident; processing uploaded media and scheduled posts uses more CPU briefly. |
| Uptime Kuma | 90–160 MB | low | Runs checks at the intervals you set; mostly idle between probes. |
| Gitea | 60–140 MB | low | Uses SQLite by default; cloning large repositories keeps a core busy briefly. |
| MariaDB | 65–180 MB | low | Grows with concurrent queries and InnoDB buffer pool usage. |
| phpMyAdmin | 15–45 MB | low | Only active while you browse tables or run SQL queries. |
| Valkey (Redis) | 8–35 MB | low | Grows with cached keys stored in memory. |
| Memos | 25–60 MB | low | Single Go binary with SQLite; light on both CPU and memory. |
| Navidrome | 35–90 MB | low | Direct audio streaming uses very little CPU; library scans are brief. |
| PostgreSQL | 40–150 MB | low | Grows with active connections, shared buffers, and complex SQL queries. |
| Adminer | 12–35 MB | low | Only active while you browse PostgreSQL, MariaDB, or SQLite databases. |
| Discourse | 0.9–1.8 GB | high | PostgreSQL, Valkey and Ruby on Rails stay resident; first-run migrations and rebuilding assets use every core briefly. |
| Ghost | 180–360 MB | medium | Node.js with SQLite; rises briefly while starting up or uploading images. |
| Directus | 200–420 MB | medium | Node.js headless CMS with SQLite; schema migrations and asset transforms use more CPU briefly. |
| DokuWiki | 20–55 MB | low | PHP built-in server with flat files; very light between page loads. |
| PocketBase | 15–45 MB | low | Single Go binary with embedded SQLite; grows only with active realtime connections. |
| FreshRSS | 25–65 MB | low | Apache and PHP with SQLite; brief CPU spikes while refreshing feeds. |
| Linkding | 55–120 MB | low | Single-worker Django and SQLite bookmark server; mostly idle between saves. |
| ntfy | 15–40 MB | low | Go pub-sub notification server with SQLite cache; stays lightweight even with persistent listeners. |
| Gotify | 15–40 MB | low | Go notification server with SQLite; negligible CPU at idle. |
| MyBB | 25–60 MB | low | PHP built-in server with SQLite 3; very light between forum requests. |
| Grav | 30–75 MB | low | Flat-file PHP CMS with cached pages; brief CPU spikes when saving in Admin. |
| Drupal | 140–290 MB | medium | Apache and PHP 8.4 with SQLite 3; cache rebuilds and installs use more CPU briefly. |
| MediaWiki | 120–260 MB | medium | Apache and PHP with SQLite 3; rises briefly while parsing large wiki pages or indexing. |
| Roundcube | 65–140 MB | low | Apache and PHP webmail backed by SQLite; mostly idle between inbox refreshes. |
| Kanboard | 20–50 MB | low | Lightweight PHP and SQLite Kanban board; stays minimal at idle. |

## Phone app, dashboard & tools

<p>
  <img src="docs/screenshots/phone-main.png" width="210" alt="piDroid phone overview with server vitals">
  <img src="docs/screenshots/phone-apps.png" width="210" alt="piDroid app library with install and update controls">
  <img src="docs/screenshots/phone-settings.png" width="210" alt="piDroid settings in OLED black theme">
</p>

- **Dock mode:** Standby clock with live server, battery, CPU, memory, and storage tiles plus OLED care.
- **MacroPads & piDroid Desktop:** Stream-deck-style button grid and wireless webcam companion (`desktop/`).
- **Direct Share:** Encrypted browser-to-browser LAN transfers over WebRTC (`/share/`).
- **Viewer password:** Optional read-only login for Overview, Modules, and Deployments.
- **USB & SD Card NAS:** Attach removable drives and move media/app libraries per module.
- **Module backups & restore:** Scheduled or on-demand `.hdmove` archives to local storage or USB drives.
- **Optional root features:** Off by default; keeps piDroid 100% root-free unless explicitly enabled.

<a id="pidroid-desktop"></a>

### piDroid Desktop

Pair your computer to the phone's port `8800` for wireless webcam streaming and MacroPads actions. See [desktop/README.md](desktop/README.md) and [docs/desktop-protocol.md](docs/desktop-protocol.md).

```sh
cargo build --release --manifest-path desktop/Cargo.toml
```

## Security & privacy

- **No telemetry:** piDroid sends no analytics, tracking, or crash reports. It connects to the internet only for features you actively use (installing apps/frameworks/models, tunnels, Tailscale, DDNS, or update checks).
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
node --test tests/apps-update.test.cjs tests/dashboard-syntax.test.cjs tests/dashboard-redesign.test.cjs
```

To rebuild native binaries from scratch (`proot`, `sshd`, `cloudflared`, `ffmpeg`, `tailscaled`), see [`native/`](native/) and run `tools/setup-dev.sh --ndk --go && source tools/dev.sh && native/build-all.sh`.

## Credits and license

**piDroid** (`eunusctg/pidroid`) is based on **Homedroid**  extended with an aaPanel-style Web Hosting panel, 1-Click Software installer, expanded PHP/Node/Python/Go/database stacks, and automated GitHub Actions debug APK releases.

Licensed under the [GNU General Public License v3.0](LICENSE). Bundled components retain their respective licenses; see [THIRD_PARTY.md](THIRD_PARTY.md).
