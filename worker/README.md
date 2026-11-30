# Fuel Worker (sync backend)

Milestone S3 of `docs/multi-device-plan.md`, decisions #45–#55. One Cloudflare Worker on the free plan:

| Path | What |
|---|---|
| `POST /sync/push` | up to 500 rows `{tbl, id, updatedAt, updatedBy, deleted, data}`; newest stamp wins |
| `GET /sync/pull?since=<seq>` | rows changed after `seq`, 1,000 per page (`next`, `more`) |
| `GET /whoami` | who Access says is calling (for checking a token) |
| `GET /health` | liveness |
| everything else | static files from `public/` (the web app from S4) |

A cron trigger writes all rows to R2 every night (`backups/fuel-rows-YYYY-MM-DD.json`, newest 30 kept).

## Develop

```sh
cd worker
npm ci
npx tsc --noEmit
npx vitest run      # runs in the Workers runtime with a local D1 and R2
npx wrangler dev    # local server
```

## Deploy

`.github/workflows/worker.yml` deploys every push to `main` that touches `worker/`. On the first run it creates the D1
database `fuel` and the R2 bucket `fuel-backups`, then applies `migrations/`. It needs the repository secrets
`CLOUDFLARE_API_TOKEN` (Workers Scripts, D1, Workers R2 Storage: Edit) and `CLOUDFLARE_ACCOUNT_ID`.

## Access

Every API call must come through Cloudflare Access (one-time PIN for the browser, a service token per Android device).
Until `ACCESS_TEAM_DOMAIN` and `ACCESS_AUD` in `wrangler.toml` are set, the API answers 401 to everyone.
