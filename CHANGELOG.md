# Changelog

## 0.0.7

- NIP-53 live streams & live chat: live streams pinned at the top of feeds and subscriptions with LIVE badges, channel profile live banner, dedicated uncached live HLS playback with live-edge jump, rich text & zap highlights in live chat.
- Inline pictures and animated GIFs in live chat and comments with trust-based auto-loading (`Trusted` / `All` / `Off` in Settings).
- Background audio playback, lock-screen controls, and headset/Bluetooth media controls via Media3 `MediaSessionService`.
- Intent deep links for `nostr:` URIs and `nostu.be` links (profiles, videos, shorts, and live streams).
- Full NIP-51 mute list support (public tags + encrypted private NIP-44/NIP-04 mute lists across local keys and Amber) applied consistently across feeds, Shorts, live streams, search, subscriptions, comments, and live chat.
- Separated Video Feed Relays, editable & publishable NIP-65 Inbox/Outbox relays (`kind 10002`), and Private Relays (including local `ws://127.0.0.1` relays).
- Outgoing Delivery Box (`Activity` pill & sheet) showing live per-relay confirmation status with explicit retry for failed or partial deliveries.
- Security & performance improvements (`allowBackup=false`, lifecycle-aware Flow collection, deduplicated feeds).

## 0.0.6

- Zaps can now be paid in-app through Nostr Wallet Connect (NIP-47), with NIP-44 encryption and a NIP-04 fallback. Without NWC the invoice still opens in an external Lightning wallet.

## 0.0.1

- Initial Android release of NosTube.
- Native Media3 ExoPlayer playback with quality selection, speed, chapters, subtitles,
  Picture-in-Picture, background audio and offline downloads.
- Vertical Shorts feed with preloading and gestures.
- Nostr feeds, search, comments, reactions, zaps, subscriptions and channels backed by Room cache.
- Clip Studio recording, editing, overlays, music, voiceover and Blossom publishing.
- Amber (NIP-55) and local nsec sign-in.
