# Android & Zapstore Release Guide

Step-by-step workflow for local USB testing, signed release APKs, and publishing **NosTube** on
[Zapstore](https://zapstore.dev/).

---

## 1. Repository Layout

- `app/` – Native Android app (Kotlin, Jetpack Compose, Media3, Room, CameraX)
- `apk.sh` – Build script (unit tests → debug or signed release APK → `dist/`)
- `zapstore.yaml` – Zapstore publishing manifest for `zsp`
- `zapstore/` – Zapstore icon and device screenshots
- `CHANGELOG.md` – Release notes shown by Zapstore

---

## 2. Local Testing on an Android Device (USB)

1. Build the debug APK:
   ```sh
   ./apk.sh 0.1.0
   ```
   Output: `dist/nostube-debug.apk`.
2. Connect your phone via USB (with USB debugging enabled), install and launch:
   ```sh
   adb install -r dist/nostube-debug.apk
   adb shell am start -n be.nostu.android.debug/be.nostu.android.MainActivity
   ```

---

## 3. Android Release Keystore (One-Time Setup)

The Android signing certificate is your private key for **this app** (`be.nostu.android`). Keep
**one dedicated keystore per app** and **never** commit it to Git. Every future update must be
signed with this exact keystore.

Generate it locally once:
```sh
mkdir -p ~/.keys
keytool -genkeypair -v \
  -keystore ~/.keys/nostube-release.jks \
  -storetype PKCS12 \
  -alias nostube \
  -keyalg RSA -keysize 4096 \
  -validity 10000
```

> **Important:** Back up `~/.keys/nostube-release.jks` and its password in your password manager
> immediately. If lost, existing users cannot receive updates.

---

## 4. Building a Signed Release APK

```sh
KEYSTORE_PASSWORD='YOUR_PASSWORD' ./apk.sh 0.1.0 ~/.keys/nostube-release.jks
```

Optional environment variables (if different from defaults):
- `KEY_ALIAS` (default: `nostube`)
- `KEY_PASSWORD` (default: same as `KEYSTORE_PASSWORD`)

Output: `dist/nostube.apk` (minified with R8 and signed).
`versionCode` is automatically derived from the Git commit count (`git rev-list --count HEAD`), so
commit your changes before each release to ensure `versionCode` strictly increases.

To test the signed release APK locally (uninstall the debug build first since signatures differ):
```sh
adb uninstall be.nostu.android
adb install dist/nostube.apk
```

---

## 5. Publishing on Zapstore (`zsp`)

1. Install `zsp` (one-time):
   ```sh
   go install github.com/zapstore/zsp/v2/cmd/zsp@latest
   ```
2. One-time C1 ownership proof (interactive):
   ```sh
   zsp
   ```
3. Publish a release:
   ```sh
   SIGN_WITH="bunker://..." zsp publish zapstore.yaml
   ```
