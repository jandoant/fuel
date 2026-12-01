// Smoke test for the web app build (milestone S4): serves the production build with a fake sync API, opens it in
// headless Chromium and prints screenshots as base64 between markers (so they can be read from the job log).
// Usage: node web-smoke.mjs <dist dir>
import http from "node:http";
import fs from "node:fs";
import path from "node:path";
import { chromium } from "playwright";

const dist = path.resolve(process.argv[2]);
const today = Math.floor((Date.now() + 3600_000) / 86_400_000);
const row = (tbl, id, data) => ({ tbl, id, updatedAt: 1000, updatedBy: "phone", deleted: false, data: JSON.stringify(data), seq: 0 });
const food = (id, name, n, extra = {}) => row("food", id, {
  id, name, brand: null, barcode: null, source: "CUSTOM", nutrientsJson: JSON.stringify(n), overridesJson: "{}",
  favourite: 0, createdAt: 1, lastUsedAt: 2, hidden: 0, ...extra,
});
const unit = (id, foodId, name, grams, isDefault, order) => row("serving_unit", id, {
  id, foodId, name, grams, step: grams === 1 ? 10 : 0.5, min: grams === 1 ? 1 : 0.5, max: grams === 1 ? 2000 : 10, isDefault, source: "USER", sortOrder: order,
});
const entry = (id, slotId, name, kind, eaten, extra = {}) => row("plan_entry", id, {
  id, date: today, slotId, kind, name, templateId: null, eaten, sortOrder: 0, templateSnapshotJson: null, updatedAt: 1, estimate: 0, ...extra,
});
const ing = (id, entryId, foodId, unitId, amount, order = 0) => row("entry_ingredient", id, { id, entryId, foodId, unitId, amount, sortOrder: order });

let rows = [
  food("f1", "Skyr", { ENERGY: 63, PROTEIN: 11, FAT: 0.2, CARBS: 4, FIBER: 0 }, { favourite: 1 }),
  unit("u1", "f1", "g", 1, 0, 0), unit("u2", "f1", "cup (150 g)", 150, 1, 1),
  food("f2", "Oats", { ENERGY: 372, PROTEIN: 13.5, FAT: 7, CARBS: 58.7, FIBER: 10 }, { source: "OPEN_FOOD_FACTS", brand: "Kölln" }),
  unit("u3", "f2", "g", 1, 1, 0),
  food("f3", "Banana", { ENERGY: 89, PROTEIN: 1.1, FAT: 0.3, CARBS: 20, FIBER: 2.6 }),
  unit("u4", "f3", "g", 1, 0, 0), unit("u5", "f3", "piece (120 g)", 120, 1, 1),
  row("recipe", "r1", { id: "r1", name: "Overnight oats", tags: "BREAKFAST", favourite: 1, createdAt: 1 }),
  row("recipe_ingredient", "ri1", { id: "ri1", recipeId: "r1", foodId: "f2", unitId: "u3", amount: 60, sortOrder: 0 }),
  row("recipe_ingredient", "ri2", { id: "ri2", recipeId: "r1", foodId: "f1", unitId: "u2", amount: 1, sortOrder: 1 }),
  entry("e1", "breakfast", "Overnight oats", "RECIPE", 1, { templateId: "r1", templateSnapshotJson: '[{"f":"f2","u":"u3","a":60.0},{"f":"f1","u":"u2","a":1.0}]' }),
  ing("i1", "e1", "f2", "u3", 60, 0), ing("i2", "e1", "f1", "u2", 1, 1),
  entry("e2", "snacks", "Banana", "SINGLE", 0), ing("i3", "e2", "f3", "u5", 1),
];
const pushed = [];
const types = { ".html": "text/html", ".js": "text/javascript", ".mjs": "text/javascript", ".wasm": "application/wasm", ".ttf": "font/ttf", ".json": "application/json" };

const server = http.createServer((req, res) => {
  const url = new URL(req.url, "http://x");
  const json = (o, s = 200) => { res.writeHead(s, { "content-type": "application/json" }); res.end(JSON.stringify(o)); };
  if (url.pathname === "/health") return json({ ok: true, keyConfigured: true });
  if (url.pathname.startsWith("/sync/")) {
    if (req.headers.authorization !== "Bearer " + "k".repeat(64)) return json({ error: "key" }, 401);
    if (url.pathname === "/sync/pull") {
      const since = Number(url.searchParams.get("since") || 0);
      const out = rows.map((r, i) => ({ ...r, seq: i + 1 })).filter((r) => r.seq > since);
      return json({ rows: out, next: rows.length, more: false });
    }
    if (url.pathname === "/sync/push") {
      let body = "";
      req.on("data", (c) => (body += c));
      req.on("end", () => { const b = JSON.parse(body); pushed.push(...b.rows); rows.push(...b.rows); json({ accepted: b.rows.length, maxSeq: rows.length }); });
      return;
    }
    return json({ ok: true });
  }
  const file = path.join(dist, url.pathname === "/" ? "index.html" : url.pathname);
  if (!file.startsWith(dist) || !fs.existsSync(file)) { res.writeHead(404); return res.end(); }
  res.writeHead(200, { "content-type": types[path.extname(file)] || "application/octet-stream" });
  fs.createReadStream(file).pipe(res);
});

await new Promise((r) => server.listen(8799, r));
// Uses the runner's own Chrome (Playwright's browser download has no packages for every runner image).
const browser = await chromium.launch(process.env.CHROME_PATH ? { executablePath: process.env.CHROME_PATH } : {});
const page = await browser.newPage({ viewport: { width: 420, height: 1100 } });
const errors = [];
page.on("pageerror", (e) => errors.push(String(e)));
page.on("console", (m) => { if (m.type() === "error") errors.push(m.text()); });
await page.addInitScript(() => localStorage.setItem("fuel.syncKey", "k".repeat(64)));

async function shot(name) {
  const png = await page.screenshot();
  console.log(`=====SHOT ${name} BEGIN=====`);
  console.log(png.toString("base64"));
  console.log(`=====SHOT ${name} END=====`);
}

await page.goto("http://localhost:8799/");
await page.waitForTimeout(6000);
await shot("plan");
// Compose draws on a canvas, so interactions click by position (420 px wide layout).
await page.mouse.click(43, 746); // tick the banana as eaten
await page.waitForTimeout(1500);
await shot("ticked");
await page.mouse.click(210, 520); // + Add to Lunch
await page.waitForTimeout(1000);
await shot("add");
await page.mouse.click(210, 165); // search field
await page.keyboard.type("skyr");
await page.waitForTimeout(1000);
await shot("search");
await page.mouse.click(276, 84); // "My foods" tab (only visible on the main screens)
await page.waitForTimeout(800);
await shot("after");
console.log("PUSHED", JSON.stringify(pushed.map((r) => r.tbl)));
console.log("ERRORS", JSON.stringify(errors.slice(0, 20)));
await browser.close();
server.close();
if (errors.some((e) => /RuntimeError|Uncaught|TypeError/.test(e))) process.exit(1);
