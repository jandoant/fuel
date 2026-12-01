/*
 * Fuel sync backend (milestone S3). One Worker: sync API, nightly R2 backup, and (from S4) the web app as static
 * assets. All maths runs on the clients; this only stores rows.
 */
import { verifyAccess } from "./auth";
import { backup } from "./backup";
import { BadRequest, PULL_PAGE, pull, push, validate } from "./sync";

export interface Env {
  DB: D1Database;
  BACKUPS?: R2Bucket;
  ASSETS?: Fetcher;
  ACCESS_TEAM_DOMAIN: string;
  ACCESS_AUD: string;
  BACKUP_KEEP_DAYS: string;
}

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json", "cache-control": "no-store" } });

export async function handle(req: Request, env: Env, fetcher: typeof fetch = fetch): Promise<Response> {
  const url = new URL(req.url);
  if (url.pathname === "/health") return json({ ok: true });

  if (url.pathname.startsWith("/sync/") || url.pathname === "/whoami") {
    const who = await verifyAccess(req, env, fetcher);
    if (!who) return json({ error: "not signed in through Cloudflare Access" }, 401);
    try {
      if (url.pathname === "/whoami" && req.method === "GET") return json(who);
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
  scheduled: async (_c: ScheduledController, env: Env, ctx: ExecutionContext) => {
    ctx.waitUntil(backup(env.DB, env.BACKUPS, Number(env.BACKUP_KEEP_DAYS) || 30).then(() => undefined));
  },
} satisfies ExportedHandler<Env>;
