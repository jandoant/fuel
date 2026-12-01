# Fuel Worker (sync backend)

Milestone S3 of `docs/multi-device-plan.md`, decisions #45–#58. One Cloudflare Worker on the free plan:

| Path | What |
|---|---|
| `POST /sync/push` | up to 500 rows `{tbl, id, updatedAt, updatedBy, deleted, data}`; newest stamp wins |
| `GET /sync/pull?since=<seq>` | rows changed after `seq`, 1,000 per page (`next`, `more`) |
| `POST /sync/reset` | deletes every row; body `{"confirm":"delete everything"}` (decision #58) |
| `GET /sync/check` | `{ok: true}` when the key is right |
| `GET /health` | liveness, and `keyConfigured` once `SYNC_KEY` is set |
| everything else | static files from `public/` (the web app, `web/` built by the deploy workflow; decision #59) |

There are no server backups (they would need R2, which needs a credit card); the phone's daily JSON backup is the backup.

## Develop

```sh
cd worker
npm ci
npx tsc --noEmit
npx vitest run      # runs in the Workers runtime with a local D1
npx wrangler dev    # local server
```

## Deploy

`.github/workflows/worker.yml` deploys every push to `main` that touches `worker/`. On the first run it creates the D1
database `fuel`, then applies `migrations/`. It needs the repository secrets `CLOUDFLARE_API_TOKEN` (Workers Scripts,
D1: Edit) and `CLOUDFLARE_ACCOUNT_ID`.

## Sync key

Every `/sync/*` request must send `Authorization: Bearer <key>`. The key is the Worker secret `SYNC_KEY` (at least 32
characters), set once in the Cloudflare dashboard: Workers & Pages → fuel → Settings → Variables and Secrets → Add →
type Secret. Until it is set, the API answers 401 to everyone. Never commit the key. To change it, set a new secret and
enter the new key on every device.
