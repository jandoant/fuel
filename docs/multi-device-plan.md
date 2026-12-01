# Multi-device plan (phone, tablet, web)

Living plan with diagrams: [Fuel multi-device sync and web app plan](https://claude.ai/artifact/TGpyeei9kTL9CrmUSRAE6V). Decisions #45–#53 record what Jan confirmed on 2026-11-30. This file is the short version that lives with the code.

## Architecture

- **Clients:** Android phone, Android tablet (same app, Health Connect off), web app (Compose Multiplatform, wasmJs), Chrome extension on Open Food Facts product pages.
- **Shared Kotlin:** `:core-model` (maths, Kotlin Multiplatform since S1), later `:core-data` (SQLDelight schema, repositories, sync client) and `:ui-shared` (Compose screens).
- **Backend (Cloudflare free plan):** one Worker (sync API, check-in endpoint, OFF proxy, serves the web app as static assets), D1 as a generic row store, one long sync key (Worker secret `SYNC_KEY`) that every device sends (#56; Access and R2 dropped because they need a credit card). Backups stay on the phone (daily JSON). Free `*.workers.dev` address.
- **All maths runs on the clients.** The server only stores rows.

## Rules

- Only the phone talks to Health Connect (#46). It pushes measurements and Garmin energy as rows and writes NutritionRecords for eaten entries from any device at its next sync.
- Cycle check-ins are frozen as a synced `checkin` row committed by the phone, first write wins (#47). Weekly reviews stay derived.
- Newest `updated_at` wins per row; rows are never merged field by field.
- No manual weight entry on the web (#48).

## Sync

Every synced table gets `id` (UUIDv7 text), `updated_at` (hybrid clock, ms), `updated_by` (device id), `deleted` (tombstone) and a local `dirty` flag. D1 holds one table:

```sql
CREATE TABLE row (
  tbl TEXT NOT NULL, id TEXT NOT NULL,
  updated_at INTEGER NOT NULL, updated_by TEXT NOT NULL,
  deleted INTEGER NOT NULL DEFAULT 0,
  seq INTEGER NOT NULL,       -- server change counter = pull cursor
  data TEXT NOT NULL,         -- the row as JSON
  PRIMARY KEY (tbl, id)
);
```

Endpoints: `POST /sync/push` (≤ 500 rows, one SQL statement), `GET /sync/pull?since=<seq>` (1,000 per page), `POST /checkin` (insert only), `GET /foods?barcode=` (for the extension). Synced: food, serving_unit, recipe, recipe_ingredient, plan_entry, entry_ingredient, meal_slot, measurement (phone only), garmin_energy (phone only), phase, checkin, setting. Not synced: model_snapshot (cache), device settings.

## Milestones

| | Milestone | Done when |
|---|---|---|
| S1 | `:core-model` on Kotlin Multiplatform (JVM + wasmJs), kotlinx-datetime | all core-model tests green on the JVM and in wasm; app builds and runs unchanged |
| S2 | Room → SQLDelight, UUID ids, sync columns, settings in the database; one-time migrator with a forced backup first | row counts and day totals match on Jan's real data |
| S3 | Worker, D1, sync key (#56); deploy from GitHub Actions; phone uploads history, then syncs every 15 min | a reinstall restores everything from the server |
| S4 | Web app v1 for input: Add food, Plan, tick eaten, Recipes, My foods. **v2 (decision #59):** React + shadcn/ui on the Kotlin engine (`engine/`), every phone screen except Health Connect, responsive for phone, tablet and desktop | a meal logged on the desktop shows up in Health Connect |
| S5 | Chrome extension (Manifest V3) on `*.openfoodfacts.org`: EAN from the address → My foods or log it after a confirm | a product added on the OFF site appears on the phone |
| S6 | Screens move to `:ui-shared`; tablet two-pane layouts; Today, Body, Trends, Check-in on the web | phone, tablet and web show the same numbers |

## Repo layout (target)

```text
core-model/  KMP maths          core-data/  KMP data + sync (androidMain: Health Connect, WorkManager)
engine/      KMP engine (wasm)  app/        Android app        web/  React + shadcn/ui app (decision #59)
extension/   Chrome extension   worker/     Cloudflare Worker (TypeScript, wrangler.toml, D1 migrations)
```

Long runs (on-device tests) run on Jan's PC; the cloud container cannot reach Google's Maven. Android and web builds plus unit tests also run on GitHub Actions (`android` and `web` workflows).
