/*
 * Fuel sync backend (milestone S3). One Worker: sync API and (from S4) the web app as static assets.
 * All maths runs on the clients; this only stores rows. No server-side backup (R2 needs a card on file,
 * decision #56): the phone's daily JSON backup is the backup.
 */
import { hasValidKey } from "./auth";
import { BadRequest, PULL_PAGE, RESET_CONFIRMATION, pull, push, reset, validate } from "./sync";

export interface Env {
  DB: D1Database;
  ASSETS?: Fetcher;
  /** Secret set with `wrangler secret put SYNC_KEY` or in the dashboard; never in wrangler.toml. */
  SYNC_KEY?: string;
}

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json", "cache-control": "no-store" } });

export async function handle(req: Request, env: Env): Promise<Response> {
  const url = new URL(req.url);
  if (url.pathname === "/health") return json({ ok: true, keyConfigured: (env.SYNC_KEY ?? "").length >= 32 });

  if (url.pathname.startsWith("/sync/")) {
    if (!(await hasValidKey(req, env))) return json({ error: "missing or wrong sync key" }, 401);
    try {
      if (url.pathname === "/sync/check" && req.method === "GET") return json({ ok: true });
      if (url.pathname === "/sync/push" && req.method === "POST") {
        const rows = validate(await req.json().catch(() => null), Date.now());
        return json({ accepted: rows.length, ...(await push(env.DB, rows)) });
      }
      if (url.pathname === "/sync/pull" && req.method === "GET") {
        const since = Number(url.searchParams.get("since") ?? "0");
        const limit = Number(url.searchParams.get("limit") ?? PULL_PAGE);
        if (!Number.isSafeInteger(since) || since < 0 || !Number.isSafeInteger(limit)) throw new BadRequest("bad since/limit");
        return json(await pull(env.DB, since, limit));
      }
      if (url.pathname === "/sync/reset" && req.method === "POST") {
        const body = (await req.json().catch(() => null)) as { confirm?: unknown } | null;
        if (body?.confirm !== RESET_CONFIRMATION) throw new BadRequest(`confirm must be "${RESET_CONFIRMATION}"`);
        return json(await reset(env.DB));
      }
      return json({ error: "not found" }, 404);
    } catch (e) {
      if (e instanceof BadRequest) return json({ error: e.message }, 400);
      throw e;
    }
  }
  return env.ASSETS ? env.ASSETS.fetch(req) : json({ error: "not found" }, 404);
}

export default {
  fetch: (req: Request, env: Env) => handle(req, env),
} satisfies ExportedHandler<Env>;
