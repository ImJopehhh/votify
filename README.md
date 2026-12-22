<div align="center">

# 🗳️ Votify

**Modern, High-Performance Multi-Platform Voting Management Plugin for Minecraft**  
Single Universal JAR for Paper, Purpur, Folia, Spigot, CraftBukkit, Velocity, and BungeeCord — featuring a dual-mode Votifier listener, HMAC-signed Proxy Bridge, triple-engine storage, gamified rewards, and modern Hex RGB UI.

[![Release](https://img.shields.io/github/v/release/ImJopehhh/votify?color=emerald&style=flat-square)](https://github.com/ImJopehhh/votify/releases)
[![Platforms](https://img.shields.io/badge/Platform-Paper%20%7C%20Folia%20%7C%20Spigot%20%7C%20Velocity%20%7C%20BungeeCord-5d68ec?style=flat-square)](https://github.com/ImJopehhh/votify/releases)
[![Minecraft](https://img.shields.io/badge/Minecraft-1.21.6%2B%20--%20Latest-brightgreen?style=flat-square)](https://www.minecraft.net)
[![Java](https://img.shields.io/badge/Java-21%20LTS-orange?style=flat-square)](https://adoptium.net)
[![License](https://img.shields.io/github/license/ImJopehhh/votify?style=flat-square)](LICENSE)

</div>

---

## ✨ Key Features

- **Universal Multi-Platform Build** — One JAR (`Votify.jar`) runs natively on Paper, Purpur, Folia (region-safe schedulers), Spigot, CraftBukkit (`1.21.6+`), Velocity (`3.4.0+`), and BungeeCord (`1.21+`).
- **Dual-Mode Votifier Receiver** — Supports external `Votifier`/`NuVotifier` (priority) and a hardened built-in TCP listener (`:8192`) powered by Java 21 Virtual Threads with Votifier v2 (HMAC-SHA256) and v1 (RSA-2048).
- **Secure Proxy-to-Backend Bridge (`votify:bridge`)** — Connects a central Proxy to gameplay backends (`Surv1`, `Surv2`, etc.) using HMAC-SHA256 signed frames, timestamp skew checks, nonce replay protection, and anti-spoof client packet blocking. Transit hubs (`lobby`/`auth`) do not require Votify installed.
- **Triple-Engine Storage & Auto-Migration** — Supports **SQLite WAL**, **MySQL 8.x** (with SHA-256 verified auto-downloaded JDBC drivers on proxies), and **YAML** fallback, plus zero-loss auto-migration from legacy `votedata.yml`.
- **Interactive Chest GUI & In-Game Reward Editor** — Clean `/vote` hub with Vote Sites, personal Stats, monthly Leaderboard podium, and an in-game admin Reward Editor GUI.
- **Bedrock / Floodgate Friendly Links** — Optional zero-dependency `floodgate` detection sends raw **full URLs** to Bedrock players and clickable **`[Click Me]`** chat buttons to Java players.
- **Gamified Rewards & Vote Party** — Per-site rewards, offline pending queue, **Lucky Vote** chance tiers, permanent **Vote Milestones**, `LOCAL`/`GLOBAL` **Vote Party** modes with anti-double-dip `partyId` checks, dynamic BossBar, fireworks, sounds, and editable chat + title/subtitle alerts.
- **Cluster-Safe Resets & Streaks** — Scheduled monthly/weekly resets protected by atomic CAS database locks, automated Top Voter history archiving, unclaimed reward reminders, and daily vote streaks.
- **Discord Webhooks & PlaceholderAPI** — Real-time per-vote webhook embeds (with player avatars), monthly Top Voter webhook summaries, `/votifyadmin webhook test`, and full PlaceholderAPI support.
- **Update Checker** — Non-blocking GitHub Releases update checker (6h cache, 60m per-admin join cooldown, post-startup log hold).
- **Granular Per-Subcommand Permissions** — Clean separation between player wildcard (`votify.*`, excludes admin), backend admin (`votify.admin.*`), and proxy admin (`votifyproxy.admin.*`), paired with strict prefix tab completion.

---

## 🔄 Vote Processing & Proxy Bridge Flow

In a Proxy + Backend network (for example: `Proxy` + `Lobby` + `Surv1` + `Surv2`), the Proxy receives votes, persists data once, handles webhooks/broadcasts, and routes signed rewards only to gameplay backends:

```mermaid
flowchart LR
    Site["Vote Site"] -->|"Votifier v1 / v2"| Proxy["Proxy (Velocity / BungeeCord)"]
    Proxy -->|"Record stats & queue"| DB[("MySQL / SQLite")]
    Proxy -->|"Broadcast & embeds"| Discord["Chat / Discord Webhook"]
    Proxy -->|"DISPATCH_VOTE (HMAC-signed)"| Surv1["Surv1 (BRIDGED_BACKEND)"]
    Proxy -->|"DISPATCH_VOTE (HMAC-signed)"| Surv2["Surv2 (BRIDGED_BACKEND)"]
    Proxy -.->|"In Lobby or Offline: hold in queue"| DB
    DB -.->|"Delayed flush on gameplay join"| Surv1
```

1. **Incoming Vote Gatekeeper**:
   - **External Priority**: If `Votifier`/`NuVotifier` is installed, Votify hooks into it and keeps port `8192` closed.
   - **Built-in Listener**: Runs on Java 21 Virtual Threads with per-IP rate limiting (`30/min`), `3s`/`5s` socket timeouts (anti-Slowloris), adaptive socket concurrency (`16` on ≤ 2 cores, `32` on ≥ 3 cores), RSA concurrency limiting (`cores`), SHA-256 replay cache, and constant-time HMAC checks.
   - **Bridged Backend**: Backends with `proxy-bridge.role: "BACKEND"` keep port `8192` closed and accept only valid HMAC-signed `votify:bridge` frames (minimum 32-char secret, ±30s timestamp skew, 128-bit nonce replay cache, max 16 KB frame size).
2. **Routing & Queue Flush (`CURRENT_SERVER` / `ALL_SERVERS`)**:
   - If the player is on a gameplay server (`Surv1`/`Surv2`), the reward executes immediately on that server.
   - If the player is offline or on an `ignored-servers` hub (`lobby`, `auth`, `limbo`), rewards remain queued in `votify_queue` and flush automatically after `login-delay` (Standalone) or `delay-flush-ticks` (Proxy → Backend).
3. **Vote Party (`LOCAL` vs `GLOBAL`)**:
   - `LOCAL`: Each backend tracks and celebrates its own Vote Party counter.
   - `GLOBAL`: The Proxy tracks the network-wide counter and dispatches `VOTE_PARTY_CELEBRATE` snapshots (`1 UUID -> 1 target server` + unique `partyId`). Backends enforce `VotePartyClaimCache` to prevent cross-server double-dipping.
4. **Startup Profiles & Cluster Resets**:
   - `ConfigTemplateInstaller` auto-detects the runtime environment and installs `config-standalone.yml`, `config-proxy.yml`, or `config-backend-bridge.yml` with auto-generated Votifier tokens and a 48-char `shared-secret`.
   - Scheduled monthly/weekly resets run every 15 minutes on nodes with `cluster.allow-scheduled-resets: true`, guarded by atomic CAS locks in `votify_metadata`.

---

## 💻 Commands & Permissions

### Backend Player Commands (`/votify` — aliases: `/vote`, `/v`)

> Wildcard **`votify.*`** (`default: true`) grants all player permissions below and **explicitly excludes** `votify.admin` and `votify.admin.*`.

| Command | Aliases | Permission | Description |
| :--- | :--- | :--- | :--- |
| `/votify` | — | `votify.use` | Opens the main interactive voting menu GUI. |
| `/votify help` | — | `votify.help` | Displays the player command guide. |
| `/votify sites` | `links` | `votify.sites` | Opens the Vote Sites GUI and sends vote links (Java `[Click Me]` / Bedrock full URL). |
| `/votify leaderboard` | `top`, `topvoter` | `votify.leaderboard` | Opens the podium Leaderboard GUI and prints the Top 5 summary in chat. |
| `/votify info` | `stats`, `stat`, `me` | `votify.info` | Opens the personal Stats GUI and prints your stats in chat. |
| `/votify claim` | — | `votify.claim` | Opens the Claim GUI for unclaimed monthly Top Voter rewards. |

### Backend Admin Commands (`/votifyadmin` — aliases: `/vadmin`, `/va`)

> Wildcard **`votify.admin.*`** (`default: op`) grants all backend admin subcommands below.

| Command | Permission | Description |
| :--- | :--- | :--- |
| `/votifyadmin help` | `votify.admin.help` | Displays the admin command guide. |
| `/votifyadmin testvote <player> <service>` | `votify.admin.testvote` | Simulates an incoming vote to test rewards and webhooks. |
| `/votifyadmin party <force\|add\|reset> [amount]` | `votify.admin.party` | Triggers, adds progress to, or resets the Vote Party counter. |
| `/votifyadmin setvotes <player> <amount> [total\|monthly\|weekly]` | `votify.admin.setvotes` | Sets a player's vote count manually. |
| `/votifyadmin resetplayer <player>` | `votify.admin.resetplayer` | Resets all voting stats for a player. |
| `/votifyadmin topvoter <leaderboard\|givereward\|rewards>` | `votify.admin.topvoter` | Views top voters, distributes claimable rewards, or lists configured rewards. |
| `/votifyadmin editor` | `votify.admin.editor` | Opens the in-game reward editor GUI (alias: `rewardsettings`). |
| `/votifyadmin webhook test` | `votify.admin.webhook` | Sends a test Discord webhook embed. |
| `/votifyadmin votifier status` | `votify.admin.votifier` | Displays active receiver mode, port, protocols, masked token, and block counters. |
| `/votifyadmin bridge status` | `votify.admin.bridge` | Displays Proxy Bridge status, secret validation, Vote Party scope, and storage engine. |
| `/votifyadmin update` | `votify.admin.update` | Checks GitHub Releases for a newer Votify version (also gates admin join alerts). |
| `/votifyadmin reload` | `votify.admin.reload` | Reloads `config.yml`, `voterewards.yml`, receiver settings, and BossBars. |

### Proxy Commands (Velocity & BungeeCord)

> Proxy commands use separate names and permissions so `/votify` and `/votifyadmin` pass straight through to backend Paper servers. Wildcard **`votifyproxy.admin.*`** grants all proxy admin subcommands below.

| Command | Aliases | Permission | Description |
| :--- | :--- | :--- | :--- |
| `/votifyproxy [any]` | `/vp`, `/vproxy` | *(none)* | Displays `» Votify <version> made by MappleProject` for any argument. |
| `/votifyproxyadmin <subcmd>` | `/vpa`, `/vpadmin` | `votifyproxy.admin.<subcmd>` | Same admin subcommands as backend (`help`, `testvote`, `party`, `setvotes`, `resetplayer`, `topvoter`, `webhook`, `votifier`, `bridge`, `update`, `reload` — excludes GUI `editor`). |

---

## 🧩 PlaceholderAPI Support

Registered automatically under identifier `votify` when PlaceholderAPI is present on Bukkit/Paper/Folia:

| Placeholder | Description |
| :--- | :--- |
| `%votify_total%` / `%votify_alltimetotal%` | Total all-time votes across the server. |
| `%votify_lastmonthtotal%` | Total server votes from last month. |
| `%votify_votepartyvotescurrent%` | Current Vote Party progress count. |
| `%votify_votepartyvotesneeded%` | Votes remaining until the next Vote Party. |
| `%votify_votepartyvotesrequired%` | Configured Vote Party target count. |
| `%votify_timeuntildayreset%` | Countdown (`HH:MM`) until midnight daily reset. |
| `%votify_top_<all\|month\|week>_<rank>_name%` | Player name at the given rank. |
| `%votify_top_<all\|month\|week>_<rank>_votes%` | Vote count at the given rank. |
| `%votify_total_alltime%` | Player's lifetime votes. |
| `%votify_total_monthly%` | Player's monthly votes. |
| `%votify_total_weekly%` | Player's weekly votes. |
| `%votify_bestmonthlytotal%` / `%votify_bestweeklytotal%` | Player's personal best monthly/weekly votes. |
| `%votify_monthvotestreak%` / `%votify_bestmonthvotestreak%` | Player's current and best vote streaks. |
| `%votify_votepartycontributedvotes%` | Player's Vote Party contribution count. |
| `%votify_top_<all\|month\|week>_position%` | Player's rank position (`0` if unranked). |

---

## ⚙️ Installation & Quick Setup

1. **Requirements**: Java `21+`, and a supported server (`Paper`/`Purpur`/`Folia`/`Spigot`/`CraftBukkit 1.21.6+`, `Velocity 3.4.0+`, or `BungeeCord 1.21+`).
   - *Optional soft-depends*: `NuVotifier` / `Votifier`, `PlaceholderAPI`, `floodgate`.
2. **Install**: Drop `Votify.jar` from [Releases](https://github.com/ImJopehhh/votify/releases) into each server's `plugins/` folder and start the server.
   - Standalone/Proxy/Bridged Backend profiles are auto-detected and generated automatically.
   - Legacy `votedata.yml` files are migrated to SQLite/MySQL on first boot if the database is empty.
3. **Configure**:
   - Adjust `plugins/Votify/config.yml` (storage, built-in Votifier or external hook, proxy-bridge `shared-secret`, Vote Party `title`/`subtitle`/`reached`, Discord webhooks, `update-checker`, and `vote-sites`).
   - Configure per-site rewards, Lucky Votes, Milestones, and Top Voter rewards in `plugins/Votify/voterewards.yml`.
   - Apply changes with `/votifyadmin reload` (or `/votifyproxyadmin reload`).

---

## 🛠️ Building from Source

```bash
git clone https://github.com/ImJopehhh/votify.git
cd votify
mvn clean verify
```

> Always include `clean` when rebuilding so `maven-shade-plugin` produces a fresh universal artifact at `universal/target/Votify.jar`.

---

## 📄 License

Licensed under the [MIT License](LICENSE).

---

<p align="center">
  Made by <strong>ImJopeh</strong> 2026
</p>
