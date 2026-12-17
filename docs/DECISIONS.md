# Decisions

Decisions made while building Dabir without the owner available. Newest last. Each one can be revisited.

1. **Versions follow the owner's Simple-Cloud-Android project** (AGP 9.5.3, Kotlin 2.4.21, Compose BOM
   2026.11.01, Gradle 9.9.3, compileSdk 37.2, minSdk 26). They are current, known to build, and already in the
   local Gradle cache.
2. **Server: plain `sqlite3` plus numbered SQL migrations** (`server/dabir/migrations/NNN_*.sql`) instead of an
   ORM. Fewer dependencies; the schema is small.
3. **Web: Preact + Vite + TypeScript.** Small bundle for iPhones on slow links; Jalali dates and Persian digits
   come from `Intl` (`fa-IR-u-ca-persian-nu-arabext`), no date library.
4. **Fonts are self-hosted.** Google Fonts may be unreachable from Iran. Web: Vazirmatn + Inter (both OFL).
   Android: Vazirmatn for Persian; English uses the system Roboto, which Vazirmatn's Latin glyphs are derived
   from, so the two match and nothing extra is bundled.
5. **Icons:** Lucide (ISC) on the web, Material icons (Apache-2.0) on Android. Both outline-style.
6. **The server serves the built web app itself**; Caddy only terminates TLS (public mode) or forwards port 80
   (LAN mode). One origin, no CORS.
7. **Auth = device tokens.** Signing in with a password or claiming a pairing code creates a device with its
   own random token (only the SHA-256 is stored). The web app is just another device. Revoking a device
   invalidates its token at once.
8. **First-run admin password** goes to `data/initial-admin.txt` (mode 600), never to logs; the installer
   prints it once. The admin must change it on first sign-in (12+ characters with letters and digits).
9. **Pairing codes:** 10 characters from an alphabet without look-alikes (no 0/O, 1/I/L), shown as `ABCDE-23456`;
   dashes, case and Persian digits are ignored when typed. Stored hashed, one-time, 10 minutes.
10. **Rate limits are in memory** (one server process). LAN: 10 login/pair attempts per minute per IP and per
    username; public: 5 per minute plus a 15-minute lockout after 10 failed logins.
11. **Client IP** comes from `X-Forwarded-For` only when the direct peer is a private/loopback address (Caddy on
    the same host or Docker network).
12. **Sync** is a per-row revision feed with field-level patches; conflict rules are in `docs/SYNC.md`.
13. **Undo** uses an action log of before/after snapshots grouped by batch; undo writes new revisions so it syncs.
14. **Jalali calendar math** is a port of jalaali-js (MIT) in `server/dabir/dates.py`, tested against every day
    from 2000 to 2040.
