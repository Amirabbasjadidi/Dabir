# Releasing

1. Write `docs/release-notes/vX.Y.Z.md` and merge it to `main`.
2. Tag and push: `git tag vX.Y.Z && git push origin vX.Y.Z`.
3. `.github/workflows/release.yml` runs the unit tests, builds the release APK with version `X.Y.Z`
   (version code `X*10000 + Y*100 + Z`), checks the signature and publishes `dabir-X.Y.Z.apk` with its `.sha256`.

## Signing key

- Release keystore: PKCS12, alias `dabir`, RSA 4096, CN=Amirabbasjadidi, O=Dabir.
  Certificate SHA-256 `92:13:71:02:F2:9F:3E:10:FB:71:81:12:96:C8:65:DA:6C:E9:A5:F0:CC:34:A5:BB:12:68:3E:43:B3:28:37:B0`.
- The workflow reads it from the repository secrets `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`,
  `ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD`.
- The owner keeps the backup (`dabir-release.jks` and its passwords) outside git. **If it is lost, updates can no
  longer be installed over existing installs**: keep a second offline copy.
- Local signed build: put `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) in
  `android/`, run `./gradlew assembleRelease`, then delete the file. It is git-ignored.

## Voice asset

The Persian voice zip is on the separate release `voice-fa-1` (see `docs/VOICE.md`). It is not rebuilt per release.
