# MovieHub UI/UX Redesign — Stage Tracker

Branch: `redesign/cinematic-ui` (based on verified `main` 82424aa). XML/Views architecture preserved; no schema changes in redesign stages.

- [x] **Stage 1 — Design foundation**: cinematic palette (`colors.xml` remapped to spec hexes), typography scale (`TextAppearance.MovieHub.*`), spacing/radius dimens, sidebar/bottom-nav drawables, theme overlays for Classic/OLED/Sunset/Neon/Forest (switching UI arrives in Stage 5 Settings; legacy `@color` layouts recolor via palette).
- [x] **Stage 2 — Navigation + Home**: responsive nav (bottom bar <600dp, sidebar rail >=600dp smallest width), animated selected states, More menu, Quick Access row, hero with synopsis/runtime, hide-empty genre chips, Recently Added "See All", extra sort orders (Title Z-A, Recently updated). Home customization from F1 retained.
- [ ] Stage 3 — Browsing (library/TV/folders/watchlist polish, filters, selection-mode redesign)
- [ ] Stage 4 — Details + player redesign
- [ ] Stage 5 — Supporting screens (search, stats, settings incl. theme switching, backup/restore, transfer)
- [ ] Stage 6 — Motion, accessibility, performance pass + full regression

Verification per stage: `gradle assembleDebug` (GitHub Actions) + emulator smoke suite (`smoke-test.yml`): fresh launch, DB migration launches (v5/v9), all-activity launches, DB CRUD/history/markers/trash.
