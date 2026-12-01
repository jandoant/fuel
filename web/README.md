# Fuel web app

React + shadcn/ui app for desktop, tablet and phone browsers (decision #59). It looks like the phone app and has all
of its features except Health Connect. All nutrition and energy maths runs in the Kotlin engine (`../engine`, compiled
to WebAssembly from `:core-model`), so the numbers match the phone.

```sh
./gradlew :engine:wasmJsBrowserProductionLibraryDistribution   # from the repo root: builds engine/build/dist/wasmJs/productionLibrary
cd web
npm ci
npm run dev      # http://localhost:5173 — sync calls go to the same origin, so use the deployed Worker for real data
npm run build    # type check + production build into dist/
```

- `src/lib/engine.ts` loads the engine; `src/lib/store.ts` holds the sync loop (same protocol and local-storage keys as
  before: `fuel.syncKey`, `fuel.deviceId`, `fuel.pending`).
- `src/components/ui/` are the shadcn/ui components, themed with the tokens from `docs/design-system.md` in `src/index.css`.
- `src/screens/` has one file per screen; routes are hash routes (`#/plan?date=2026-12-01`).
- `.github/scripts/web-smoke.mjs dist [screenshot dir]` serves a build with sample data and checks every screen in
  headless Chromium at phone, tablet and desktop widths.

The deploy workflow (`.github/workflows/worker.yml`) copies `dist/` into `worker/public/` next to `setup.html`.
