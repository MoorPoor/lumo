# LUMO release signing

LUMO is distributed under the upstream GPL v3 or later. The source and release are public.
Create and back up a dedicated signing key locally (never commit it):

```bash
keytool -genkeypair -v -keystore lumo-release.jks -alias lumo -keyalg RSA -keysize 3072 -validity 10000
base64 -w0 lumo-release.jks
```

Add the following **repository Actions secrets** in Settings → Secrets and variables → Actions:
- LUMO_KEYSTORE_BASE64: output of the base64 command
- LUMO_KEYSTORE_PASSWORD: keystore password
- LUMO_KEY_ALIAS: lumo
- LUMO_KEY_PASSWORD: key password (normally same as store password for PKCS12)

Never send the key or passwords in chat. Back up the key securely. Use the same key for all future versions.
Run Actions → Publish signed LUMO APK → Run workflow (main), or push a matching version tag.
The workflow publishes LUMO.apk and update.json in Releases. Increase versionCode and versionName in app/build.gradle for each release (keep AndroidManifest.xml in sync).
Debug builds are separate and do not publish releases. Uninstall the debug build once before installing the first signed release if signatures differ. Future signed releases can update in place. Android requires installation confirmation and permission for unknown app sources.
