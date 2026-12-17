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
