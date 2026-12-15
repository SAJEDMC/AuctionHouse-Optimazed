# AuctionHouse Optimazed `1.0.0`

A professional, modular, anti-dupe **AuctionHouse** plugin for **Paper 1.21.1 and newer** servers, built as Java 21 bytecode against the oldest supported Paper API. The code is intended to remain binary-compatible with newer Paper releases, including 26.x, while server-side validation is still required for each major API line.

Designed from the ground up with database transactions, optimistic locking (`CAS`), Redis distributed locks, a crash-safe Transaction Saga recovery journal, multi-currency economy support, modular YAML customization, and Folia-aware Paper schedulers.

---

## Key Features

- **Instant Buy & Quantity Selection**: Sell single items, partial stacks, full stacks, or multi-stack quantities with interactive GUI controls (`-16`, `-1`, `+1`, `+16`, currency switcher).
- **Bulk Selling**: List all matching stacks in your inventory at a unit price with click-to-exclude previews before publishing.
- **Purchase & Sell Confirmation GUIs**: Transparent item preview, seller/buyer taxes, duration, and expected net payout / total cost prior to commitment.
- **Read-Only Shulker Box Preview**: Inspect Shulker Box contents (preserving custom names, enchantments, lore, and nested metadata) with click & drag exploit protection.
- **Anti-Dupe & Transaction Saga System**:
  - Strict finite state machine (`PREPARING` → `ACTIVE` → `RESERVED` → `SOLD` / `CANCELLED` / `EXPIRED` → `RETURN_PENDING` → `RETURNED` / `FAILED`).
  - Optimistic versioned CAS transitions (`WHERE listing_id = ? AND status = ? AND version = ?`).
  - Idempotency keys and Redis distributed locks (`SET NX PX` + Lua atomic unlock).
  - Persistent Transaction Saga journal (`PAYMENT_PENDING`, `PAYMENT_COMPLETED`, `SALE_COMMITTED`, `SELLER_PAYOUT_PENDING`, `SELLER_PAID`, `REFUNDED`, `RECOVERY_REQUIRED`) so crashes or economy outages never duplicate items or silently lose funds.
- **Persistent Recovery Mailbox**: Expired, cancelled, and inventory-full items are safely stored in `ah_recovery_items` with atomic single-claim protection and join reminders.
- **Multi-Currency & Dynamic Taxes**:
  - Pluggable `EconomyProvider` architecture + `EconomyRegistry.registerProvider(...)` developer API.
  - Per-currency min/max prices, formats, and tax overrides.
  - Seller, buyer, global, category-exempt, currency-exempt, and permission-tier taxes.
- **Modular Storage & Caching**:
  - Zero-config **SQLite** (WAL mode + automatic migrations + indexes), **MySQL**, and **MariaDB** via HikariCP.
  - Optional **Redis** multi-server Pub/Sub sync with versioned JSON events (`schemaVersion: 1`).
  - TTL cache for listings, categories, and player stats; heavy queries and searches run asynchronously.
- **Customization & Integrations**:
  - 14 dedicated YAML config files + 12 customizable `inventories/*.yml` layouts with slot-conflict validation.
  - MiniMessage, Hex colors, and Gradients.
  - Optional **PlaceholderAPI** (`%ah_*%`), optional **zMenu** hook, reflection-free official Paper Brigadier command aliases (`aliases.yml`), **Discord Webhooks** (non-blocking), and **Offline Notifications**.

---

## Requirements

- **Minecraft Server**: Paper `1.21.1` or newer. The plugin is compiled against `io.papermc.paper:paper-api:1.21.1-R0.1-SNAPSHOT` and declares `api-version: 1.21`.
- **Java Runtime**: Java `21` for Paper 1.21.x. Newer Minecraft/Paper releases may require a newer Java runtime (for example, Java 25 on 26.1.x); the plugin bytecode remains Java 21 compatible.
- **Compatibility scope**: Paper and forks that preserve the Paper API from 1.21.1 onward are the target. Spigot is not supported because the plugin uses Paper-specific APIs. Very old 1.21 releases before 1.21.1 are not covered.
- **Optional Plugins**: Vault (+ any Vault economy plugin), PlayerPoints, CoinsEngine, TokenManager, GemsEconomy, PlaceholderAPI, zMenu.
- **MySQL / MariaDB**: Paper automatically resolves MariaDB Connector/J `3.5.2` from the `libraries` entry in `plugin.yml`. The connector is not bundled into the plugin JAR and supports both MySQL and MariaDB servers.

---

## Installation

1. Download or build `AuctionHouse-Optimazed-1.0.0.jar`.
2. Place the JAR into your server's `plugins/` folder.
3. (Optional) Install `Vault` and an economy plugin (or `PlayerPoints`, `CoinsEngine`, `PlaceholderAPI`, `zMenu`).
4. Start the Paper server with internet access so Paper can resolve the MariaDB Connector/J library when MySQL or MariaDB storage is selected.
5. Start the server once to generate all default YAML files in `plugins/AuctionHouseOptimazed/`.
6. Configure `database.yml`, `economy.yml`, `taxes.yml`, and `messages.yml` to your liking, then run `/ah reload`.

---

## Building From Source

The build uses **JDK 21** with **Gradle 9.9.4** and compiles Java sources with `--release 21`. Main sources compile against Paper API 1.21.1. Unit tests use Paper API 1.21.11 plus MockBukkit 4.116.3 to match the test harness, without raising the runtime API baseline of the plugin.

```bash
./gradlew clean test shadowJar
```

Output universal shaded JAR:
`build/libs/AuctionHouse-Optimazed-1.0.0.jar`

---

## Commands

Primary command: `/auctionhouse` (default aliases: `/ah`, `/auction`; additional aliases configurable in `aliases.yml` via Paper `LifecycleEvents.COMMANDS`).

| Command | Description | Permission |
| :--- | :--- | :--- |
| `/ah` | Open the main AuctionHouse GUI | `auctionhouse.use` |
| `/ah help` | Display command usage help | `auctionhouse.use` |
| `/ah sell <price> [amount] [currency]` | Sell held item (or open quantity/currency selector if price omitted) | `auctionhouse.sell` |
| `/ah bulksell <unitPrice> [currency]` | Open bulk sell GUI for matching inventory stacks | `auctionhouse.sell` |
| `/ah search [query]` | Search active listings or open Search GUI | `auctionhouse.search` |
| `/ah listings` | Manage your Active, Sold, Expired, and Cancelled listings | `auctionhouse.use` |
| `/ah history` | View Purchase and Sales history | `auctionhouse.history` |
| `/ah recover` | Claim expired or returned items from recovery storage | `auctionhouse.use` |
| `/ah zmenu [menuName]` | Open configured zMenu inventory (if zMenu installed) | `auctionhouse.use` |
| `/ah admin` | Open Admin moderation, audit logs, and Saga recovery GUI | `auctionhouse.admin` |
| `/ah reload` | Reload all YAML configs, categories, and currencies | `auctionhouse.admin.reload` |
| `/ah debug` | Toggle debug logging | `auctionhouse.debug` |
| `/ah migrate <file> [--dry-run]` | Migrate portable JSON/YAML data with backup & Dry Run | `auctionhouse.admin` |
| `/ah testdata <count>` | Generate synthetic test listings (requires config opt-in) | `auctionhouse.admin` |

---

## Permissions

| Permission | Default | Description |
| :--- | :--- | :--- |
| `auctionhouse.use` | `true` | Open and browse AuctionHouse menus |
| `auctionhouse.sell` | `true` | Create single and bulk listings |
| `auctionhouse.buy` | `true` | Purchase listings |
| `auctionhouse.cancel` | `true` | Cancel own active listings |
| `auctionhouse.search` | `true` | Search listings |
| `auctionhouse.history` | `true` | View personal purchase and sales history |
| `auctionhouse.admin` | `op` | Access Admin GUI & moderation commands |
| `auctionhouse.admin.remove` | `op` | Cancel/remove any player's listing |
| `auctionhouse.admin.reload` | `op` | Reload plugin configurations |
| `auctionhouse.admin.logs` | `op` | View audit transaction logs |
| `auctionhouse.admin.recover` | `op` | Resolve `RECOVERY_REQUIRED` transaction sagas |
| `auctionhouse.bypass.limits` | `op` | Bypass max listings, quantity, and value limits |
| `auctionhouse.bypass.taxes` | `op` | Bypass seller and buyer taxes |
| `auctionhouse.debug` | `op` | Toggle debug mode |
| `auctionhouse.tier.vip` / `.mvp` | `false` | Configurable listing/quantity/duration tiers (`permissions.yml`) |
| `auctionhouse.tax.vip` / `.mvp` | `false` | Configurable lower tax rates (`taxes.yml`) |
| `auctionhouse.duration.vip` / `.mvp` | `false` | Configurable listing expiration extensions (`config.yml`) |

---

## Configuration Files Overview

- `config.yml`: Core listing limits, global/per-material price limits, expiration intervals, cache TTLs, security settings, and `filter-mode` (`BLACKLIST` / `WHITELIST`).
- `messages.yml`: MiniMessage-formatted messages, prefix, and placeholders.
- `categories.yml`: Customizable category icons, slots, materials, suffixes, and match rules.
- `database.yml`: SQLite / MySQL / MariaDB pool settings and Redis synchronization config.
- `economy.yml`: Currency definitions bound to economy providers.
- `taxes.yml`: Global, seller, buyer, min/max, exempt categories/currencies, and permission tier rates.
- `blacklist.yml` / `whitelist.yml`: Rules by Material, display name, lore, enchantments, CustomModelData, ItemFlags, and PersistentDataContainer keys.
- `permissions.yml`: Permission-based player listing/quantity/value limits.
- `sounds.yml`: Sound effects per auction action.
- `notifications.yml`: Chat/Title/ActionBar/Sound channel toggles, offline notification settings, and Discord Webhook embed config.
- `aliases.yml`: Custom command aliases registered via Paper Brigadier lifecycle events.
- `storage.yml`: Lossless Paper ItemStack byte serialization, compression, backup directory, and retention settings.
- `logging.yml`: File & DB audit log toggles, sensitive field redaction, and scoped debug flags (`database`, `economy`, `lifecycle`, `gui`, `redis`).
- `inventories/*.yml`: Customizable titles, sizes, fillers, item slots, and button placements for all 12 menus.

---

## Economy Integrations & Compatibility Table

AuctionHouse Optimazed supports **17 economy backends** out of the box plus a custom developer API (`EconomyRegistry.registerProvider(EconomyProvider)`).

| Economy System | Integration Method | Status / Verification |
| :--- | :--- | :--- |
| **Vault** | Direct `net.milkbowl.vault.economy.Economy` | Compiled against VaultAPI `1.7.1`; requires live Vault + economy provider on server |
| **EssentialsX Economy** | Via **Vault** | Supported via `VaultEconomyProvider` & `VaultEcosystemAdapter` |
| **CMI Economy** | Via **Vault** | Supported via `VaultEconomyProvider` & `VaultEcosystemAdapter` |
| **XConomy** | Via **Vault** | Supported via `VaultEconomyProvider` & `VaultEcosystemAdapter` |
| **LiteEco** | Via **Vault** | Supported via `VaultEconomyProvider` & `VaultEcosystemAdapter` |
| **UltraEconomy** | Via **Vault** | Supported via `VaultEconomyProvider` & `VaultEcosystemAdapter` |
| **TheNewEconomy (TNE)** | Via **Vault** | Supported via `VaultEconomyProvider` & `VaultEcosystemAdapter` |
| **CraftConomy3** | Via **Vault** | Supported via `VaultEconomyProvider` & `VaultEcosystemAdapter` |
| **Gringotts** | Via **Vault** | Supported via `VaultEconomyProvider` & `VaultEcosystemAdapter` |
| **RoyaleEconomy** | Via **Vault** | Supported via `VaultEconomyProvider` & `VaultEcosystemAdapter` |
| **EcoBits** | Via **Vault** | Supported via `VaultEconomyProvider` & `VaultEcosystemAdapter` |
| **PlayerPoints** | Direct `org.black_ixx.playerpoints.PlayerPointsAPI` | Compiled against PlayerPoints `3.3.2` API |
| **CoinsEngine** | Direct `su.nightexpress.coinsengine.api.CoinsEngineAPI` | Compiled against CoinsEngine `2.4.1` API |
| **TokenManager** | Documented API Reflection (`me.realized.tokenmanager.api.TokenManager`) | Uses documented `getTokens` / `addTokens` / `removeTokens` signatures |
| **GemsEconomy** | Documented API Reflection (`me.xanium.gemseconomy.api.GemsEconomyAPI`) | Uses documented `getBalance` / `deposit` / `withdraw` / `getCurrency` signatures |
| **Vanilla XP Levels** | Built-in (`EXPERIENCE_LEVELS`) | Native Paper Player API |
| **Physical Item Currency** | Built-in (`ITEM_CURRENCY`) | Native Paper Inventory API (e.g., Emeralds/Diamonds) |

### Connecting Vault & PlayerPoints

1. Ensure `Vault` (plus an economy plugin like EssentialsX) and/or `PlayerPoints` are installed in `plugins/`.
2. In `economy.yml`, ensure `currencies.money.enabled: true` (`provider: "VAULT"`) and `currencies.points.enabled: true` (`provider: "PLAYER_POINTS"`).
3. Run `/ah reload` and use `/ah sell <price> [amount] points` or switch currencies in the Quantity GUI.

---

## MySQL / MariaDB Setup

Both database modes use MariaDB Connector/J `3.5.2`, which supports MySQL and MariaDB servers. Paper downloads the LGPL-licensed driver as a separate runtime library using the `libraries` entry in `plugin.yml`; it is not bundled into the AuctionHouse JAR. The server needs internet access on first startup (or the dependency must already be cached by Paper).

Edit `database.yml`:
```yaml
database:
  type: "MYSQL" # or "MARIADB"
  mysql:
    host: "127.0.0.1"
    port: 3306
    database: "auctionhouse"
    username: "ah_user"
    password: "strong_password"
    use-ssl: false
```

---

## Redis Multi-Server Sync Setup

Edit `database.yml`:
```yaml
redis:
  enabled: true
  host: "127.0.0.1"
  port: 6379
  password: ""
  channel: "auctionhouse:optimazed:events:v1"
  lock-prefix: "ah:opt:lock:"
  lock-ttl-ms: 5000
```
Set a unique `general.server-id` in `config.yml` on each backend server so servers ignore their own Pub/Sub echo while invalidating and refreshing caches on remote sales/cancellations/creations.

> **zAuctionHouse Note**: `ZAuctionHouseAdapter` only interacts with verified public Bukkit plugin presence and never guesses undocumented internal Redis keys or database tables.

---

## Discord Webhooks

Edit `notifications.yml`:
```yaml
discord:
  enabled: true
  webhook-url: "https://discord.com/api/webhooks/YOUR_ID/YOUR_TOKEN"
  server-name: "Survival"
```
All webhook requests are dispatched asynchronously via `java.net.http.HttpClient` and webhook URLs are automatically redacted from logs.

---

## PlaceholderAPI Placeholders

| Placeholder | Output |
| :--- | :--- |
| `%ah_active_listings%` | Total cached active listings |
| `%ah_player_listings%` | Player's active listing count |
| `%ah_player_sales%` | Player's completed sales count |
| `%ah_player_purchases%` | Player's completed purchase count |
| `%ah_balance%` | Player's formatted balance in default currency |
| `%ah_currency%` | Default currency display name |
| `%ah_pending_returns%` | Unclaimed items in player's recovery box |
| `%ah_version%` | Installed plugin version |

---

## zMenu Integration

1. Install **zMenu** alongside AuctionHouse Optimazed.
2. Set `integrations.zmenu.enabled: true` in `config.yml`.
3. Optionally set `integrations.zmenu.prefer-zmenu-main-gui: true` and `main-menu-name` to route `/ah` to a custom zMenu layout, or use `/ah zmenu <menuName>` while keeping the built-in GUI as default.

---

## Data Migration

Place your portable `.json` or `.yml` migration file inside `plugins/AuctionHouseOptimazed/migrations/`.
1. Preview safely without writing to the database:
   `/ah migrate export.json --dry-run`
2. Execute migration (creates an automatic pre-migration backup in `backups/`):
   `/ah migrate export.json`

---

## Debug Mode & Test Data Generator

- Toggle debug logging at runtime with `/ah debug` or in `config.yml` (`general.debug: true`) and tune scopes in `logging.yml` (`database`, `economy`, `lifecycle`, `gui`, `redis`). Sensitive passwords and webhook URLs are automatically redacted.
- For staging servers, set `test-tools.allow-test-data-generator: true` in `config.yml` and run `/ah testdata 25`. Keep this `false` in production.

---

## Platform & Runtime Compatibility Matrix

| Target / Subsystem | Status | Verification Scope |
| :--- | :--- | :--- |
| **JDK 21 Build + `--release 21` Bytecode** | Configured | The plugin class files target Java 21 so 1.21.x servers can load them |
| **Paper 1.21.1 production API + Paper 1.21.11 / MockBukkit 4.116.3 tests** | Configured | Main compilation checks the minimum API; tests use the matching 1.21.11 MockBukkit baseline |
| **MockBukkit scheduler isolation** | Configured | Async, entity, and region callbacks run deterministically in tests; repeating tasks are disabled in MockBukkit; the concurrency test uses independent workers; Paper/Folia schedulers remain unchanged |
| **SQLite (HikariCP + Migrations + CAS)** | Implemented | Automated tests are included; full CI verification is still required |
| **MySQL / MariaDB** | Implemented | MariaDB Connector/J 3.5.2 is resolved by Paper as a separate runtime library and supports both server families; requires live DB server for runtime test |
| **Redis (Jedis Pub/Sub + Distributed Lock)** | Compiled / Implemented | Jedis 5.2.0 client implemented; requires live Redis server for runtime test |
| **Paper 1.21.1–1.21.11** | Targeted | Main code compiles against the oldest supported API; server runtime is Java 21 |
| **Paper 26.1.x+** | Compatibility target | `api-version: 1.21` and Java 21 bytecode; the server itself requires Java 25 on 26.x; verify each newer Paper line before production use |
| **Folia** | Scheduler-ready (`folia-supported` omitted) | Uses Paper's `GlobalRegionScheduler`, `RegionScheduler`, `EntityScheduler`, and `AsyncScheduler`; `folia-supported: true` intentionally omitted from `plugin.yml` until tested on a live Folia server |

## Vault Economy

The default `money` currency uses the official Vault Economy service (`provider: "VAULT"`). Install Vault plus a Vault-compatible economy plugin (for example EssentialsX Economy, CMI Economy, XConomy, or another provider) on the server. Vault is optional: AuctionHouse still loads if Vault is missing, but the `money` currency is unavailable until a Vault Economy service is registered.

You can change the currency in `plugins/AuctionHouseOptimazed/economy.yml`:

```yaml
default-currency: "money"
currencies:
  money:
    enabled: true
    provider: "VAULT"
```

## Self-updater

The updater uses published GitHub Releases. Configure `updates.github-repository` in `plugins/AuctionHouseOptimazed/config.yml` using `owner/repository` format, then enable it:

```yaml
updates:
  enabled: true
  github-repository: "YOUR_GITHUB_OWNER/AuctionHouse-Optimazed"
  check-on-startup: true
  download-automatically: false
  include-prereleases: false
  asset-name-pattern: "AuctionHouse-Optimazed-*.jar"
```

Commands (requires `auctionhouse.admin.update`, granted to operators by default):

- `/ah update check` checks the latest release.
- `/ah update install` downloads and validates the matching JAR, then stages it in `plugins/update`.

The updater never replaces the currently loaded JAR. Restart the server after a successful download so Paper can apply the staged update. Use a trusted repository and publish the final shaded JAR as a GitHub Release asset. If GitHub supplies a SHA-256 digest for the asset, the updater verifies it before staging.


---

## License and redistribution

The original AuctionHouse Optimazed code and project-authored documentation are distributed under the custom All Rights Reserved terms in `LICENSE` (`LicenseRef-AuctionHouse-ARR`). The license holder name must be completed in that file before public release. Third-party components are excluded from this custom license and remain governed by their own terms; see `THIRD-PARTY-NOTICES.md`.

Paper downloads MariaDB Connector/J 3.5.2 as a separate runtime library using the `libraries` entry in `plugin.yml`. It is not bundled into the plugin JAR. This connector is LGPL-2.1-or-later and supports both MySQL and MariaDB database servers.
