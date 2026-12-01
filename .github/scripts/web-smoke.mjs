// Smoke test for the web app (decision #59): serves the production build with a fake sync API holding six weeks of
// sample data, opens every screen in headless Chromium at phone, tablet and desktop widths, adds a food through the
// docked Add food panel and checks that the change is pushed. Fails on page errors.
// Usage: node web-smoke.mjs <dist dir> [screenshot dir]
// Without a screenshot dir, screenshots are printed as base64 between markers so they can be read from a CI log.
import http from "node:http";
import fs from "node:fs";
import path from "node:path";
import { chromium } from "playwright";

const dist = path.resolve(process.argv[2]);
const shotDir = process.argv[3] ? path.resolve(process.argv[3]) : null;
if (shotDir) fs.mkdirSync(shotDir, { recursive: true });

const DAY = 86_400_000;
const now = new Date();
const todayEpoch = Math.floor((Date.UTC(now.getFullYear(), now.getMonth(), now.getDate())) / DAY);
const row = (tbl, id, data) => ({ tbl, id, updatedAt: 1000, updatedBy: "phone", deleted: false, data: JSON.stringify(data), seq: 0 });
const food = (id, name, n, extra = {}) => row("food", id, {
  id, name, brand: null, barcode: null, source: "CUSTOM", nutrientsJson: JSON.stringify(n), overridesJson: "{}",
  favourite: 0, createdAt: 1, lastUsedAt: 2, hidden: 0, ...extra,
});
const unit = (id, foodId, name, grams, isDefault, order) => row("serving_unit", id, {
  id, foodId, name, grams, step: grams === 1 ? 10 : 0.5, min: grams === 1 ? 1 : 0.5, max: grams === 1 ? 2000 : 10, isDefault, source: "USER", sortOrder: order,
});
const entry = (id, date, slotId, name, kind, eaten, extra = {}) => row("plan_entry", id, {
  id, date, slotId, kind, name, templateId: null, eaten, sortOrder: 0, templateSnapshotJson: null, updatedAt: 1, estimate: 0, ...extra,
});
const ing = (id, entryId, foodId, unitId, amount, order = 0) => row("entry_ingredient", id, { id, entryId, foodId, unitId, amount, sortOrder: order });

let rows = [
  food("f1", "Skyr", { ENERGY: 63, PROTEIN: 11, FAT: 0.2, CARBS: 4, FIBER: 0, CALCIUM: 150 }, { favourite: 1 }),
  unit("u1", "f1", "g", 1, 0, 0), unit("u2", "f1", "cup (150 g)", 150, 1, 1),
  food("f2", "Oats", { ENERGY: 372, PROTEIN: 13.5, FAT: 7, CARBS: 58.7, FIBER: 10, IRON: 4.4, MAGNESIUM: 130 }, { source: "OPEN_FOOD_FACTS", brand: "Kölln", barcode: "4000540000108" }),
  unit("u3", "f2", "g", 1, 1, 0),
  food("f3", "Banana", { ENERGY: 89, PROTEIN: 1.1, FAT: 0.3, CARBS: 20, FIBER: 2.6, POTASSIUM: 358, VITAMIN_C: 8.7 }),
  unit("u4", "f3", "g", 1, 0, 0), unit("u5", "f3", "piece (120 g)", 120, 1, 1),
  food("f4", "Chicken breast", { ENERGY: 110, PROTEIN: 23, FAT: 1.5, CARBS: 0, FIBER: 0 }), unit("u6", "f4", "g", 1, 1, 0),
  food("f5", "Rice, cooked", { ENERGY: 130, PROTEIN: 2.7, FAT: 0.3, CARBS: 28, FIBER: 0.4 }), unit("u7", "f5", "g", 1, 1, 0),
  food("f6", "Olive oil", { ENERGY: 884, PROTEIN: 0, FAT: 100, CARBS: 0, FIBER: 0 }), unit("u8", "f6", "g", 1, 0, 0), unit("u9", "f6", "EL (12 g)", 12, 1, 1),
  row("recipe", "r1", { id: "r1", name: "Overnight oats", tags: "BREAKFAST", favourite: 1, createdAt: 1 }),
  row("recipe_ingredient", "ri1", { id: "ri1", recipeId: "r1", foodId: "f2", unitId: "u3", amount: 60, sortOrder: 0 }),
  row("recipe_ingredient", "ri2", { id: "ri2", recipeId: "r1", foodId: "f1", unitId: "u2", amount: 1, sortOrder: 1 }),
  row("recipe_ingredient", "ri3", { id: "ri3", recipeId: "r1", foodId: "f3", unitId: "u5", amount: 1, sortOrder: 2 }),
  row("phase", "p1", { id: "p1", name: "Phase 1", startDate: todayEpoch - 42, endDate: null, startingMaintenance: 2700, scaleHistoryOnly: false }),
];
// Six weeks of logs and weigh-ins, slowly losing weight.
let n = 0;
for (let d = -42; d <= 0; d++) {
  const date = todayEpoch + d;
  const eaten = d < 0 ? 1 : 0;
  if (d < 0 && d % 9 === 4) continue; // a few days without a log
  rows.push(entry(`b${n}`, date, "breakfast", "Overnight oats", "RECIPE", eaten, { templateId: "r1" }), ing(`bi${n}a`, `b${n}`, "f2", "u3", 60, 0), ing(`bi${n}b`, `b${n}`, "f1", "u2", 1, 1), ing(`bi${n}c`, `b${n}`, "f3", "u5", 1, 2));
  rows.push(entry(`l${n}`, date, "lunch", "Chicken breast", "SINGLE", eaten), ing(`li${n}`, `l${n}`, "f4", "u6", 250 + (d % 3) * 20));
  rows.push(entry(`r${n}`, date, "lunch", "Rice, cooked", "SINGLE", eaten), ing(`ri${n}`, `r${n}`, "f5", "u7", 250));
  rows.push(entry(`d${n}`, date, "dinner", "Skyr", "SINGLE", eaten), ing(`di${n}`, `d${n}`, "f1", "u1", 300));
  if (d < 0) rows.push(entry(`s${n}`, date, "snacks", "Banana", "SINGLE", eaten), ing(`si${n}`, `s${n}`, "f3", "u5", 2 + (d % 2)));
  if (d < 0 && d % 3 === 0) rows.push(entry(`x${n}`, date, "dinner", "Oats", "SINGLE", eaten), ing(`xi${n}`, `x${n}`, "f2", "u3", 80));
  if (d < 0) rows.push(entry(`o${n}`, date, "dinner", "Olive oil", "SINGLE", eaten), ing(`oi${n}`, `o${n}`, "f6", "u9", 2));
  const kg = 84 - (d + 42) * 0.05 + Math.sin(d) * 0.4;
  if (d % 6 !== 3) {
    const t = (date * DAY) + 7 * 3600_000;
    rows.push(row("measurement", `m${n}`, { id: `m${n}`, time: t, type: "WEIGHT", value: Math.round(kg * 10) / 10, origin: "com.fitdays.fitdays" }));
    rows.push(row("measurement", `bf${n}`, { id: `bf${n}`, time: t, type: "BODY_FAT", value: Math.round((19 - (d + 42) * 0.02) * 10) / 10, origin: "com.fitdays.fitdays" }));
  }
  n++;
}
const pushed = [];
const types = { ".html": "text/html", ".js": "text/javascript", ".mjs": "text/javascript", ".wasm": "application/wasm", ".css": "text/css", ".woff2": "font/woff2", ".woff": "font/woff", ".png": "image/png", ".json": "application/json" };

const server = http.createServer((req, res) => {
  const url = new URL(req.url, "http://x");
  const json = (o, s = 200) => { res.writeHead(s, { "content-type": "application/json" }); res.end(JSON.stringify(o)); };
  if (url.pathname === "/health") return json({ ok: true, keyConfigured: true });
  if (url.pathname.startsWith("/sync/")) {
    if (req.headers.authorization !== "Bearer " + "k".repeat(64)) return json({ error: "key" }, 401);
    if (url.pathname === "/sync/pull") {
      const since = Number(url.searchParams.get("since") || 0);
      const out = rows.map((r, i) => ({ ...r, seq: i + 1 })).filter((r) => r.seq > since).slice(0, 2000);
      const next = out.length ? out[out.length - 1].seq : since;
      return json({ rows: out, next, more: next < rows.length });
    }
    if (url.pathname === "/sync/push") {
      let body = "";
      req.on("data", (c) => (body += c));
      req.on("end", () => { const b = JSON.parse(body); pushed.push(...b.rows); rows.push(...b.rows); json({ accepted: b.rows.length, maxSeq: rows.length }); });
      return;
    }
    return json({ ok: true });
  }
  const file = path.join(dist, url.pathname === "/" ? "index.html" : decodeURIComponent(url.pathname));
  if (!file.startsWith(dist) || !fs.existsSync(file) || fs.statSync(file).isDirectory()) { res.writeHead(404); return res.end(); }
  res.writeHead(200, { "content-type": types[path.extname(file)] || "application/octet-stream" });
  fs.createReadStream(file).pipe(res);
});

await new Promise((r) => server.listen(8799, r));
const browser = await chromium.launch(process.env.CHROME_PATH ? { executablePath: process.env.CHROME_PATH } : {});
const errors = [];

async function shot(page, name) {
  const png = await page.screenshot({ fullPage: true });
  if (shotDir) { fs.writeFileSync(path.join(shotDir, `${name}.png`), png); return; }
  console.log(`=====SHOT ${name} BEGIN=====`);
  console.log(png.toString("base64"));
  console.log(`=====SHOT ${name} END=====`);
}

async function open(width, height) {
  const page = await browser.newPage({ viewport: { width, height }, deviceScaleFactor: 1 });
  page.on("pageerror", (e) => errors.push(`${width}: ${e}`));
  page.on("console", (m) => { if (m.type() === "error" && !/Failed to load resource/.test(m.text())) errors.push(`${width}: ${m.text()}`); });
  await page.addInitScript(() => localStorage.setItem("fuel.syncKey", "k".repeat(64)));
  await page.goto("http://localhost:8799/");
  await page.getByRole("heading", { name: "Today", exact: true }).waitFor({ timeout: 20000 });
  await page.getByText("Overnight oats").first().waitFor({ timeout: 20000 });
  return page;
}

const screens = ["/", "/plan", "/calendar", "/body", "/energy", "/trends", "/checkin", "/recipes", "/recipes/r1", "/foods", "/foods/f2", "/targets", "/settings", "/data", "/starting"];
for (const [label, w, h] of [["phone", 400, 860], ["tablet", 820, 1100], ["desktop", 1440, 900]]) {
  const page = await open(w, h);
  for (const s of screens) {
    await page.evaluate((to) => { location.hash = "#" + to; }, s);
    await page.waitForTimeout(400);
    if (await page.getByText("Something went wrong on this screen").count()) errors.push(`${label} ${s}: error boundary`);
    if (label !== "tablet" || ["/", "/plan", "/checkin"].includes(s)) await shot(page, `${label}${s === "/" ? "-today" : s.replaceAll("/", "-")}`);
  }
  await page.close();
}

// Desktop split screen: "Add food" is docked beside Today. "+" on lunch aims it at lunch; after adding it stays open.
const page = await open(1280, 900);
await page.getByRole("button", { name: "Add to lunch" }).click();
await page.getByRole("heading", { name: "Add to lunch" }).waitFor();
await page.getByRole("textbox", { name: "Search" }).fill("bana");
await page.getByRole("button", { name: /^Banana/ }).first().click();
await page.getByText("Effect on today").waitFor();
await shot(page, "add-portion");
await page.getByRole("button", { name: /^Add · / }).click();
await page.getByRole("textbox", { name: "Search" }).waitFor({ timeout: 3000 });
// The plus button on a food row opens the quick amount dialog; typing an amount updates the day's effect live.
await page.getByRole("textbox", { name: "Search" }).fill("skyr");
await page.getByRole("button", { name: "Quick add Skyr" }).click();
const quick = page.getByRole("dialog");
await quick.getByText("Effect on today").waitFor();
const before = await quick.getByRole("button", { name: /^Add · / }).textContent();
await quick.getByRole("textbox", { name: "Amount of Skyr" }).fill("3");
await page.waitForTimeout(400);
const after = await quick.getByRole("button", { name: /^Add · / }).textContent();
if (before === after) errors.push(`quick add: amount didn't change the total (${before})`);
await shot(page, "quick-add");
await quick.getByRole("button", { name: /^Add · / }).click();
await quick.waitFor({ state: "detached", timeout: 3000 });
await page.getByRole("textbox", { name: "Search" }).waitFor({ timeout: 3000 });
await page.waitForTimeout(1500);
await page.getByRole("button", { name: "Say what you ate (German)" }).click();
await page.getByRole("textbox", { name: "What you ate" }).fill("200 Gramm Skyr und eine Banane");
await page.getByRole("button", { name: "Check" }).click();
await page.waitForTimeout(300);
await shot(page, "voice-review");
await page.close();

// Built-in basic foods (decision #62): found offline, ranked first, marked VERIFIED, stored on first use.
const basics = await open(1280, 900);
await basics.getByRole("button", { name: "Add to lunch" }).click();
// "+" remounts the docked panel; typing before it is back would land in the old search field.
await basics.getByRole("heading", { name: "Add to lunch" }).waitFor();
await basics.waitForTimeout(300);
await basics.getByRole("textbox", { name: "Search" }).fill("Apfel");
const firstRow = basics.getByRole("button", { name: /^Apfel, mit Schale, roh/ }).first();
await firstRow.waitFor({ timeout: 10000 });
if (!/VERIFIED/.test((await firstRow.textContent()) ?? "")) errors.push("basics: apple row has no VERIFIED badge");
await firstRow.click();
await basics.getByText("USDA values").first().waitFor({ timeout: 3000 });
await shot(basics, "basics-portion");
await basics.getByRole("button", { name: /^Add · / }).click();
await basics.getByRole("textbox", { name: "Search" }).waitFor({ timeout: 3000 });
await basics.close();

// Open Food Facts search (decision #61), with canned answers: complete, plausible, local products first; duplicates
// merged; hits without macros hidden behind a button; implausible values flagged with a way to fix them.
const offPage = await open(1280, 900);
const hit = (code, name, brand, n, countries = []) => ({
  code, product_name: name, brands: [brand], countries_tags: countries, unique_scans_n: 5,
  nutriments: { "energy-kcal_100g": n[0], proteins_100g: n[1], fat_100g: n[2], carbohydrates_100g: n[3] },
});
await offPage.route("https://search.openfoodfacts.org/**", (r) => r.fulfill({ json: { hits: [
  hit("4000000000011", "Protein Pudding", "Wrongco", [263, 11, 0.2, 4]),
  { code: "4000000000012", product_name: "Protein Pudding", brands: ["Nomacros"], nutriments: { "energy-kcal_100g": 70 } },
  hit("4000000000013", "Protein Pudding Vanille", "Ehrmann", [73, 10, 1.4, 4.9], ["en:germany"]),
  hit("04000000000013", "Protein Pudding Vanille", "Ehrmann", [73, 10, 1.4, 4.9]),
  hit("4000000000014", "Protein pudding", "Faraway", [80, 10, 1.5, 6.5], ["en:iceland"]),
] } }));
await offPage.route("https://world.openfoodfacts.org/**", (r) => r.fulfill({ json: { status: 0 } }));
await offPage.getByRole("button", { name: "Add to lunch" }).click();
// The docked panel remounts when it is aimed at a meal; let that settle so the typed query isn't wiped.
await offPage.getByRole("heading", { name: "Add to lunch" }).waitFor();
await offPage.waitForTimeout(500);
await offPage.getByRole("textbox", { name: "Search" }).fill("protein pudding");
await offPage.getByRole("button", { name: /Search Open Food Facts/ }).click();
await offPage.getByText("Ehrmann").first().waitFor({ timeout: 5000 });
const offRows = await offPage.locator("button:has(svg.lucide-globe)").allTextContents();
if (!/Ehrmann/.test(offRows[0] ?? "") || !/Wrongco/.test(offRows[offRows.length - 1] ?? "") || offRows.length !== 3) errors.push(`off ranking: ${JSON.stringify(offRows)}`);
if (!/CHECK VALUES/.test(offRows[offRows.length - 1] ?? "")) errors.push("off: implausible hit not flagged");
await offPage.getByRole("button", { name: /1 entry without full values hidden/ }).click();
await offPage.getByText("Missing calories or macros").waitFor();
await shot(offPage, "off-search");
await offPage.getByRole("button", { name: /Wrongco/ }).click();
await offPage.getByRole("button", { name: "Fix values" }).waitFor();
await shot(offPage, "off-check-values");
await offPage.getByRole("button", { name: "Fix values" }).click();
await offPage.getByRole("button", { name: /Use \d+ kcal from the macros/ }).click();
await shot(offPage, "off-fix-values");
await offPage.getByRole("button", { name: "Save" }).click();
await offPage.waitForTimeout(1500);
if (!pushed.some((r) => r.tbl === "food" && JSON.parse(r.data).overridesJson?.includes("ENERGY"))) errors.push("off: corrected value not saved as override");
await offPage.close();

// Phone: no split screen, "Add food" opens the bottom sheet.
const phone = await open(400, 860);
await phone.getByRole("button", { name: "Add food", exact: true }).click();
await phone.getByRole("dialog").getByRole("textbox", { name: "Search" }).waitFor();
// Quick add opens on top of the sheet; Escape closes only the dialog.
await phone.getByRole("button", { name: "Quick add Skyr" }).click();

await phone.getByRole("dialog").getByText("Effect on today").waitFor();
await shot(phone, "phone-quick-add");
await phone.keyboard.press("Escape");
await phone.getByRole("dialog").getByRole("textbox", { name: "Search" }).waitFor({ timeout: 3000 });
await phone.keyboard.press("Escape");
// Scrolled down, the overview panel collapses into the compact calories/macros bar at the top.
await phone.waitForTimeout(300);
await phone.mouse.move(100, 400);
await phone.mouse.wheel(0, 800);
await phone.locator('button[aria-label$="back to the full overview"][aria-hidden="false"]').waitFor({ timeout: 3000 });
await phone.close();

const tables = pushed.map((r) => r.tbl);
console.log("PUSHED", JSON.stringify(tables));
console.log("ERRORS", JSON.stringify(errors.slice(0, 30)));
await browser.close();
server.close();
if (!tables.includes("plan_entry") || !tables.includes("entry_ingredient")) { console.log("Add food did not push a plan entry"); process.exit(1); }
if (errors.length) process.exit(1);
