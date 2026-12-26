# NosTube Relay, NIP-65 Outbox & Private Relay Specification

Cross-client architecture spec for NosTube apps (Android, Desktop, Web). Hand this document directly to an implementing agent to achieve identical relay routing, NIP-65 Inbox/Outbox behavior, private relay support, and NIP-51 mute-list parity across all clients.

---

## 1. Core Principle: Three Separate Relay Roles

Never collapse viewer feed sources, public NIP-65 social routing, and personal private relays into one flat list. Every NosTube client models **three distinct relay roles**:

| Role | Storage | Public on Nostr? | Primary Purpose |
| :--- | :--- | :--- | :--- |
| **1. Video Feed Relays** | Local app settings (plus optional NIP-51 `kind 30002` / `kind 10012` browse sets) | Local only | Viewer's chosen content sources for Home, Shorts, and Live discovery feeds. |
| **2. Personal Inbox & Outbox (NIP-65)** | Nostr `kind 10002` (synced on login, editable & publishable) | **Yes** (`kind 10002`) | Protocol-standard routing for publishing own events (`write` / Outbox) and receiving replies, mentions, reactions, and zaps (`read` / Inbox). |
| **3. Private Relays** | Local app settings only | **Never** in `kind 10002` | Self-hosted `wss://` or local loopback `ws://127.0.0.1` / `ws://localhost` relays (e.g. Citrine, Umbrel) for encrypted private lists and personal backups of own events. |

**Why separation matters:**
- Viewing videos is NosTube's primary use case: users add custom video relays (`relay.nostu.be`, `relay.divine.video`, niche relays) to watch feeds without altering their Nostr social graph.
- Syncing or editing a user's NIP-65 `kind 10002` list preserves their Video Feed Relays intact.
- Private/local relays stay strictly local and are excluded from public `kind 10002` events.

---

## 2. Wire Formats & Normalization Rules

### 2.1 URL Normalization
- Trim whitespace and strip trailing `/`.
- **Public relays (Video Feed & NIP-65):** require `wss://` with a non-empty host. Exclude loopback hosts (`127.0.0.1`, `localhost`, `::1`) from public `kind 10002` events.
- **Private relays:** allow `wss://` **and** loopback `ws://` (`127.0.0.1`, `localhost`, `::1`). Reject non-loopback `ws://` and non-WebSocket schemes.

### 2.2 NIP-65 Relay List (`kind 10002`)
Each `["r", url, marker?]` tag maps to `{ url, read, write }`:
- No marker (or empty 3rd element) → `read = true, write = true` (Inbox + Outbox)
- `"read"` → `read = true, write = false` (Inbox only)
- `"write"` → `read = false, write = true` (Outbox only)

When **encoding** `kind 10002` tags for publishing:
1. Drop entries where `!read && !write`.
2. Normalize URLs and drop loopback/private hosts.
3. Deduplicate by normalized URL (merging flags with logical OR if duplicated).
4. Emit `["r", url]` when `read && write`, `["r", url, "read"]` when read-only, `["r", url, "write"]` when write-only.

### 2.3 NIP-51 Mute List (`kind 10000`, Public + Private)
A user's `kind 10000` event has two parts that **remain separated in memory** so updates never leak private entries into public `tags`:
- **Public entries (`event.tags`):** `p` (pubkey hex), `e` (event ID hex), `t` (hashtag without `#`), `word` (case-insensitive substring).
- **Private entries (`event.content`):** JSON array of tag arrays `[["p", "..."], ["e", "..."], ["t", "..."], ["word", "..."]]`, encrypted to self (`ownPubkey`) using **NIP-44 v2** (or **legacy NIP-04** when ciphertext contains `?iv=`).

Rules:
- Normalize all `p`, `e`, `t` (strip leading `#`), and `word` values to lowercase.
- Cache the last decrypted ciphertext string; skip re-decryption when a republished event keeps the same `content`.
- On **mute**: append `["p", pubkey]` to public `tags` (unless already publicly or privately muted) and keep `event.content` untouched.
- On **unmute**: remove `pubkey` from public `tags`; if also present in decrypted private tags, remove it from private tags and re-encrypt the remaining private tags to self using NIP-44 v2 (or set `content = ""` if empty).
- Filter muted entries (`p` matching `pubkey` **and** `liveHostPubkey`, `e`, `t`, `word`) consistently across **all surfaces**: Home feed, Shorts, Live discovery, Channel Live Banner, Subscriptions, Search (local + remote videos and people), Comments, Live Chat, and Channel Likes/Playlists.

---

## 3. Routing Matrix (Pure Router Module)

Implement routing as a **pure, side-effect-free module** (e.g. `OutboxRouter`) with zero network/UI dependencies so every rule is unit-tested directly.

All relay lists below are normalized, deduplicated in priority order, and capped to keep WebSocket fan-out bounded.

| Operation | Event Kind(s) | Priority Relay Order | Cap |
| :--- | :--- | :--- | :--- |
| **Browse Feeds (Home / Shorts / Live)** | `34235`, `34236`, `21`, `22`, `30311` | Active Browse Source (if set) **or** configured Video Feed Relays (`read = true`) | All configured |
| **Load Creator Channel / Author Videos / Deep-Link `naddr`** | `34235`, `34236`, `21`, `22`, `30311` | 1. Author's NIP-65 **Outbox** (`write`, max 4)<br>2. Hint relays (if `naddr`/`nevent`)<br>3. Configured Video Feed read relays | 10 |
| **Load Channel Live Banner** | `30311` (`authors=[pk]` + `#p=[pk]`) | 1. Configured Video Feed read relays<br>2. Author's NIP-65 **Outbox** (`write`) | 10 |
| **Read Comments on Video** | `1111`, `1` | 1. Video source relay (`video.relayUrl`)<br>2. Video author's NIP-65 **Inbox** (`read`, max 4)<br>3. Configured Video Feed read relays<br>4. Author's NIP-65 Outbox (max 2, fallback) | 10 |
| **Publish Comment / Reply** | `1111` | 1. Own NIP-65 **Outbox** (`write`)<br>2. Configured write relays<br>3. Video author's NIP-65 **Inbox** (`read`, max 3)<br>4. Replied-to author's NIP-65 **Inbox** (`read`, max 3)<br>5. Mentioned users' NIP-65 **Inbox** (`read`, max 2 each)<br>6. Video source relay<br>7. **Private Relays** (personal backup) | 12 |
| **Publish Reaction / Like** | `7` | 1. Configured write relays<br>2. Own NIP-65 **Outbox**<br>3. Recipient's NIP-65 **Inbox** (`read`, max 4)<br>4. Video source relay<br>5. Recipient's NIP-65 Outbox (max 2) | 10 |
| **Zap Request `["relays", …]`** | `9734` → `9735` | 1. Stream's `liveRelays` (if live stream)<br>2. Recipient's NIP-65 **Inbox** (`read`, max 4; use `liveHostPubkey` for live streams)<br>3. Video source relay<br>4. Configured write relays + Own NIP-65 Outbox (max 3)<br>5. Recipient's Outbox (max 2) + default zap relays | 10 |
| **Publish Own Content (Video, Short, Deletion)** | `34235`, `34236`, `5` | 1. Own NIP-65 **Outbox** (`write`)<br>2. Configured write relays<br>3. **Private Relays** (personal backup) | All |
| **Publish Own Lists & Profile** | `0`, `10002`, `10020` | 1. Own NIP-65 **Outbox** (for `10002`: both new + previous Outbox & Inbox)<br>2. Configured write relays<br>3. **Private Relays**<br>4. Metadata/bootstrap relays (`purplepag.es`, `relay.damus.io`, …) | All |
| **Sync & Publish Private / Encrypted Lists (Mute List)** | `10000` | 1. **Private Relays** (highest priority)<br>2. Own NIP-65 **Outbox** & **Inbox**<br>3. Configured read/write relays<br>4. Metadata/bootstrap relays | All |

### Author NIP-65 Lookup & Caching
- Batch-resolve authors' `kind 10002` events from `configuredReadRelays + METADATA_RELAYS` with an in-memory TTL cache (30 minutes) and in-flight deduplication so concurrent requests for the same pubkey share one query.
- Sync the signed-in user's own `kind 10002` immediately on sign-in and keep an observable `ownNip65Relays` list for Settings UI and routing.
- Ephemeral relays opened for outbox/inbox lookups close automatically after an idle timeout when no active subscription targets them.

---

## 4. Settings UI Specification

Present three clearly separated sections under **Settings** so users understand each role without Nostr jargon overload:

1. **Video Feed Relays (`N`)**
   - Description: *"Custom relays used to load your video feeds. Separate from your personal NIP-65 Inbox/Outbox list."*
   - Per row: live connection status dot (connected / connecting / error / disconnected), relay URL, remove button.
   - Add input (`wss://…`) + optional *"Restore from Nostr"* / *"Reset to defaults"* fallback.
2. **Inbox & Outbox Relays (NIP-65)**
   - Description: *"Outbox: where you publish videos, comments & updates. Inbox: where others send replies, mentions & zaps to you."*
   - When signed out: prompt to sign in.
   - When signed in: editable draft initialized from synced `kind 10002`.
     - Per row: status dot, URL, interactive **Inbox** (`read`) and **Outbox** (`write`) toggle chips (prevent unchecking both on the same row), remove button.
     - Add input (`wss://…` only; defaults new entry to `Inbox + Outbox`).
     - **Save & publish NIP-65** button (enabled only when user can sign, list is non-empty, and draft differs from synced list).
3. **Private Relays (`N`)**
   - Description: *"Never published in your public NIP-65 list. Stores private encrypted lists (e.g. private mute list) and personal backups. Supports wss:// or local ws://127.0.0.1 relays."*
   - Per row: status dot, URL, remove button.
   - Add input accepting `wss://…` and loopback `ws://127.0.0.1:…` / `ws://localhost:…`.

---

## 5. Signer & Security Requirements

- **Self-decryption / encryption for NIP-51 private lists:**
  - Local `nsec`: decrypt NIP-44 v2 (and legacy NIP-04 if `?iv=`) using `(ownPrivkey, ownPubkey)`; encrypt updates using NIP-44 v2.
  - External signer (NIP-07 browser extension / NIP-46 Bunker / NIP-55 Amber): request `nip44_decrypt`, `nip04_decrypt`, and `nip44_encrypt` permissions; fall back gracefully to public-only mutes when read-only (`npub`) or permission denied.
- **No cloud backup of local secrets:** disable OS cloud auto-backup (`allowBackup="false"` on Android) or exclude private keys and NWC wallet URIs from synced storage.

---

## 6. Verification Checklist & Required Unit Tests

An implementation is complete when every item below passes:

- [ ] **NIP-65 Codec tests:**
  - Encodes `read && write` with no marker, `read`-only with `"read"`, `write`-only with `"write"`.
  - Drops entries with `!read && !write` and excludes `127.0.0.1` / `localhost` / `::1` from public `kind 10002`.
  - Round-trips `buildNip65Tags` → `parseNip65RelayConfigs` identically.
- [ ] **Outbox Routing tests:**
  - `commentPublishRelays` includes own outbox, video author's inbox, replied-to author's inbox, mentioned users' inboxes, video source relay, and private relays — and omits write-only outbox relays of tagged users.
  - `commentReadRelays` prioritizes video source relay and author's inbox.
  - `authorContentRelays` prioritizes author's outbox (`write`) before configured feed relays.
  - `privateListRelays` prioritizes private relays (including `ws://127.0.0.1:…`) ahead of public relays.
- [ ] **Mute List (Public + Private) tests:**
  - Decrypts NIP-44 v2 and legacy NIP-04 `kind 10000` `content` and merges with public `tags` without copying private entries into public `tags`.
  - Filters videos, Shorts, live streams (matching `liveHostPubkey`), comments, live chat messages, and search hits by `p`, `e`, `t`, and `word` (case-insensitive).
  - Unmuting a privately muted author removes them from private tags and re-encrypts via NIP-44.
- [ ] **Settings UI verification:**
  - Editing Video Feed Relays does not mutate NIP-65 `kind 10002` or Private Relays.
  - Editing and publishing NIP-65 updates `kind 10002` on old + new outbox relays and metadata relays without exposing Private Relays.
  - Adding a Private Relay immediately triggers private mute-list sync against it.

---

## 7. Reference Implementation (Android)

- Pure router: `app/src/main/java/be/nostu/android/core/nostr/OutboxRouter.kt`
- Engagement & NIP-65 parser: `app/src/main/java/be/nostu/android/core/nostr/EngagementAggregator.kt`
- Public + private mute lists: `app/src/main/java/be/nostu/android/core/nostr/MuteList.kt`
- Signer self-crypto (local + NIP-55): `app/src/main/java/be/nostu/android/core/nostr/SignerManager.kt`
- Repository integration: `app/src/main/java/be/nostu/android/data/repository/VideoRepository.kt`
- Settings UI: `app/src/main/java/be/nostu/android/ui/screens/SettingsScreen.kt`
- Unit tests: `OutboxRouterTest.kt`, `MuteListTest.kt`, `EngagementAggregatorTest.kt`
