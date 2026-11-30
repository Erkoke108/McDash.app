# McDash.app 🚀
### Universal Standalone Minecraft Server Dashboard

**McDash.app** is a lightweight, high-performance, standalone web administration panel for **any Minecraft Java Edition server**. Unlike server-side mods or plugins that break on every game update, McDash.app runs as an **independent external service**, connecting safely through **RCON** and real-time filesystem/log analysis.

It works out of the box with **Vanilla**, **Paper**, **Spigot**, **Purpur**, **Fabric**, **Forge**, and **NeoForge** across **any Minecraft version** (`1.12.x` through `1.21.x+`).

---

## 📸 Dashboard Preview

<p align="center">
  <img src="img/console.png" width="48%" alt="Live Server Console" />
  <img src="img/players.png" width="48%" alt="Online Players Management" />
</p>
<p align="center">
  <img src="img/worlds.png" width="48%" alt="Worlds & Dimensions Control" />
  <img src="img/plugins.png" width="48%" alt="Mods, Plugins & Datapacks Manager" />
</p>
<p align="center">
  <img src="img/files.png" width="32%" alt="Server File Manager" />
  <img src="img/backups.png" width="32%" alt="World Backups" />
  <img src="img/performance.png" width="32%" alt="System & TPS Metrics" />
</p>

### 🔐 Secure Login & 📱 Mobile-First Experience
<p align="center">
  <img src="img/login.png" width="64%" alt="Authentication Screen" />
  <img src="img/mobile.png" width="24%" alt="Responsive Mobile View" />
</p>

---

## 🌐 Universal Server Compatibility

McDash.app automatically inspects your server directory (`server.properties`, world folders, mod/plugin loaders, and log formats) with zero version-specific lock-in:

| Server Platform | Supported Versions | Auto-Detected Features |
| :--- | :---: | :--- |
| **Vanilla** | `1.12` – `1.21+` | Live Console, Players, Worlds (`DIM-1`/`DIM1`), Datapacks (`pack.mcmeta`), Built-in ZIP Backups |
| **Paper / Purpur / Spigot** | `1.12` – `1.21+` | `plugins/` (`plugin.yml` / `paper-plugin.yml`), Multi-world (`_nether`/`_the_end`/Multiverse), Live `/tps` |
| **Fabric / Quilt** | `1.14` – `1.21+` | `mods/` (`fabric.mod.json` / `quilt.mod.json`), Custom Dimensions, Built-in or RCON Backups |
| **Forge / NeoForge** | `1.12` – `1.21+` | `mods/` (`mods.toml` / `neoforge.mods.toml`), ModLauncher Logs, Modded Dimensions, FTB/Built-in Backups |

---

## ✨ Features & How It Works

* **💻 Live WebSocket Console:** Streams `logs/latest.log` in real time (stripping ANSI/formatting artifacts) and dispatches RCON commands with command history (`↑` / `↓`).
* **👥 Real-Time Player Telemetry:** Tracks live health, hunger, current dimension (including custom modded dimensions), gamemode, session playtime, Mojang avatars, and privacy-masked IP addresses (`198.51.***.***`), plus bulk `Kick`, `Ban`, `OP`, `De-OP`, and `Heal` actions.
* **🧩 Smart Mods, Plugins & Datapacks Manager:** Automatically scans `plugins/`, `mods/`, and `<world>/datapacks/`, extracts embedded metadata (`name`, `version`, `author`, `description`) directly from `.jar`/`.zip` archives, and toggles `.disabled` state in one click.
* **🌍 Multi-Dimension World Controls:** Discovers Overworld, Nether, The End, Bukkit Multiverse folders, and modded dimensions (`dimensions/<namespace>/<dim>`), showing disk usage, active players, and instant Weather, Time, Difficulty, and `save-all` controls.
* **📦 Built-in Universal World Backups:** Flushes chunks via RCON (`save-all flush`) and creates compressed `.zip` snapshots of your worlds automatically — no backup mod required! Also supports external backup mods/plugins (e.g., `ftbbackups3 start`) via `config.properties`.
* **📁 Secure File Manager:** Browse directories, preview configuration/log files (`.properties`, `.yml`, `.toml`, `.json`, `.log`) in-browser, download files, and upload configs/jars/datapacks with archive header verification and strict path-traversal protection.
* **📊 System & TPS Metrics:** Real-time CPU load, host RAM charts, storage usage, and server TPS monitoring (`/tps` & `/tick query`).
* **🌍 Multi-Language UI:** Instant switching between **English**, **Español**, **Français**, **Deutsch**, and **Português**.

---

## 🔐 Built-In Security Architecture

* **Salted PBKDF2-SHA256 Password Hashing:** Plaintext passwords in `config.properties` are automatically converted on first boot into salted `PBKDF2WithHmacSHA256` (`120,000` iterations) hashes and wiped from plaintext fields.
* **Hardened Session Management:** Uses `HttpOnly`, `SameSite=Strict` cookies (`__Host-` prefixed automatically under HTTPS) with configurable idle expiration and instant server-side session invalidation on logout or password change.
* **Synchronizer CSRF & Origin Protection:** Every state-changing `POST` request requires both a per-session cryptographic `X-CSRF-Token` and `X-Requested-With` verification; WebSockets enforce session authentication and `Origin` checks.
* **Strict CSP & Security Headers:** Enforces Content Security Policy (zero inline scripts/styles, SRI-pinned Chart.js), `X-Frame-Options: DENY`, `X-Content-Type-Options: nosniff`, login rate limiting, and IP masking by default.

---

## 🛠️ Quick Start & Installation

### Prerequisites
1. **Java 17+** (Java 21 LTS recommended)
2. **Maven 3.8+** (only required if building from source)
3. **RCON enabled** in your Minecraft server's `server.properties`:
   ```properties
   enable-rcon=true
   rcon.port=25575
   rcon.password=your_rcon_password
   ```

### 1. Clone & Build
```bash
git clone https://github.com/Erkoke108/McDash.app.git
cd McDash.app
chmod +x setup.sh start.sh
./setup.sh
```

### 2. Configure (`config.properties`)
Copy the included template and customize your server path and credentials:
```bash
cp config.properties.example config.properties
```

Key settings in `config.properties`:
```properties
# Bind to 127.0.0.1 (recommended behind Nginx/Caddy/Cloudflare) or 0.0.0.0 for LAN
server.host=127.0.0.1
server.port=7867

# Relative or absolute path to your Minecraft server root directory
minecraft.path=../server

# Auto-detects Vanilla, Paper, Spigot, Purpur, Fabric, Forge, or NeoForge
server.type=auto

# Set rcon.password=auto to read rcon.port & rcon.password directly from server.properties!
rcon.host=127.0.0.1
rcon.port=25575
rcon.password=auto

# Customize your initial admin credentials (hashed with PBKDF2-SHA256 on first startup)
auth.user=admin
auth.password=changeme1234
```
> **Tip:** Once logged in, you can also rotate your admin password anytime from **Settings → Change Admin Password**.

### 3. Launch
```bash
./start.sh
# Or run directly / via PM2 or systemd:
java -Xms128M -Xmx512M -jar target/McDash.jar
```
Open **`http://127.0.0.1:7867/admpanel`** in your browser and sign in with the credentials you configured in `config.properties`.

---

## 🇪🇸 Guía Rápida en Español

1. **Activa RCON** en el archivo `server.properties` de tu servidor Minecraft (`enable-rcon=true`, `rcon.port=25575`, `rcon.password=...`) y reinicia el servidor.
2. **Copia la plantilla de configuración:**
   ```bash
   cp config.properties.example config.properties
   ```
3. **Personaliza tus datos** en `config.properties`: indica la ruta de tu servidor en `minecraft.path` y cambia `auth.user` / `auth.password` por tus propias credenciales (al arrancar por primera vez, McDash cifrará tu contraseña automáticamente con `PBKDF2-SHA256`). Si dejas `rcon.password=auto`, McDash leerá automáticamente el puerto y clave RCON desde tu `server.properties`.
4. **Compila e inicia:**
   ```bash
   ./setup.sh && ./start.sh
   ```
5. Accede a `http://127.0.0.1:7867/admpanel` (compatible con **Vanilla, Paper, Spigot, Purpur, Fabric, Forge y NeoForge** en cualquier versión de Minecraft).

---

Developed with ❤️ by [Erkoke108](https://github.com/Erkoke108)
