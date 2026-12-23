const { chromium } = require("playwright");
const HTML = process.argv[2];
const truth = require(require("path").resolve(process.argv[3]));
// usage: NODE_PATH=$(npm root -g) node check_explorer.js <explorer.html> <truth.json>
// truth.json keys: all_kept, excluded_total, blockers, gtm_kept, decagon_only_kept, theme_id, theme_kept, q, q_kept, w_start, w_end, w_kept, w_raw

(async () => {
  const browser = await chromium.launch({
    executablePath: "/opt/pw-browsers/chromium",
    args: ["--no-sandbox"],
  });
  const page = await browser.newPage({
    viewport: { width: 1400, height: 900 },
  });
  const errors = [];
  page.on("pageerror", (e) => errors.push("pageerror: " + e.message));
  page.on("console", (m) => {
    if (m.type() === "error") errors.push("console: " + m.text());
  });
  page.on("dialog", async (d) => {
    errors.push("DIALOG: " + d.message());
    await d.dismiss();
  });

  await page.goto("file://" + require("path").resolve(HTML));
  await page.waitForTimeout(500);
  // start from a clean state regardless of any persisted filters
  await page.evaluate(() => {
    try {
      localStorage.clear();
    } catch (e) {}
  });
  await page.reload();
  await page.waitForTimeout(500);

  const kpi = async () => ({
    mentions: +(await page.$eval("#k-mentions", (el) => el.textContent)),
    blockers: +(await page.$eval("#k-blk", (el) => el.textContent)),
    excluded: +(await page.$eval("#k-x", (el) => el.textContent)),
    rowsInView: +((await page.$eval("#rowCount", (el) => el.textContent)).match(
      /^(\d+)/,
    ) || [0, 0])[1],
  });
  const r = {};

  // 1. default view = all kept
  r.default = await kpi();
  r.default_ok =
    r.default.mentions === truth.all_kept &&
    r.default.excluded === truth.excluded_total &&
    r.default.blockers === truth.blockers;

  // 2. REAL date filter: Aug 16-22 must equal SQL-verified 67 raw -> 34 kept
  await page.fill("#fStart", truth.w_start);
  await page.$eval("#fStart", (el) => el.dispatchEvent(new Event("change")));
  await page.fill("#fEnd", truth.w_end);
  await page.$eval("#fEnd", (el) => el.dispatchEvent(new Event("change")));
  await page.waitForTimeout(300);
  r.week = await kpi();
  r.week_kept_matches_truth = r.week.mentions === truth.w_kept;
  r.week_raw_matches_sql67 = r.week.mentions + r.week.excluded === truth.w_raw;
  r.week_active_note = await page.$eval("#activeNote", (el) => el.textContent);

  // 3. preset "All" restores
  await page.click('.preset[data-days="0"]');
  await page.waitForTimeout(200);
  r.preset_all_restores = (await kpi()).mentions === truth.all_kept;

  // 4. source isolation via chart click -> Decagon only
  await page.evaluate(() => setOnlySource("decagon"));
  await page.waitForTimeout(300);
  r.decagon_only = (await kpi()).mentions;
  r.decagon_only_ok = r.decagon_only === truth.decagon_only_kept;
  await page.evaluate(() => resetFilters());
  await page.waitForTimeout(200);

  // 5. bucket = GTM
  await page.selectOption("#fBucket", "gtm");
  await page.waitForTimeout(300);
  r.gtm = (await kpi()).mentions;
  r.gtm_ok = r.gtm === truth.gtm_kept;
  await page.evaluate(() => resetFilters());
  await page.waitForTimeout(200);

  // 6. blockers only
  await page.check("#fBlk");
  await page.waitForTimeout(300);
  r.blk = (await kpi()).mentions;
  r.blk_ok = r.blk === truth.blockers;
  await page.evaluate(() => resetFilters());
  await page.waitForTimeout(200);

  // 7. theme chip
  await page.evaluate((t) => toggleTheme(t), truth.theme_id);
  await page.waitForTimeout(300);
  r.theme = (await kpi()).mentions;
  r.theme_ok = r.theme === truth.theme_kept;
  await page.evaluate(() => resetFilters());
  await page.waitForTimeout(200);

  // 8. text search
  await page.fill("#fQ", truth.q);
  await page.waitForTimeout(300);
  r.q = (await kpi()).mentions;
  r.q_ok = r.q === truth.q_kept;
  await page.evaluate(() => resetFilters());
  await page.waitForTimeout(200);

  // 9. show excluded adds rows to the table and a third dataset to the timeline
  await page.check("#fShowX");
  await page.waitForTimeout(300);
  r.showX_rows = (await kpi()).rowsInView;
  r.showX_ok = r.showX_rows === truth.all_kept + truth.excluded_total;
  r.showX_timeline_datasets = await page.evaluate(
    () => charts.time.data.datasets.length,
  );
  await page.evaluate(() => resetFilters());
  await page.waitForTimeout(200);

  // 10. filter state persists across reload
  await page.selectOption("#fSent", "Negative");
  await page.waitForTimeout(200);
  await page.reload();
  await page.waitForTimeout(500);
  r.persist_sent = await page.$eval("#fSent", (el) => el.value);
  await page.evaluate(() => resetFilters());
  await page.waitForTimeout(200);

  // 12. chart instances exist
  r.charts = await page.evaluate(() =>
    Object.keys(charts).filter((k) => charts[k]),
  );

  await page.screenshot({
    path: "shot_top.png",
    clip: { x: 0, y: 0, width: 1400, height: 900 },
  });
  await page.setViewportSize({ width: 1400, height: 2400 });
  await page.screenshot({ path: "shot_full.png", fullPage: true });

  r.errors = errors;
  r.ALL_OK =
    errors.length === 0 &&
    r.default_ok &&
    r.week_kept_matches_truth &&
    r.week_raw_matches_sql67 &&
    r.preset_all_restores &&
    r.decagon_only_ok &&
    r.gtm_ok &&
    r.blk_ok &&
    r.theme_ok &&
    r.q_ok &&
    r.showX_ok &&
    r.showX_timeline_datasets === 3 &&
    r.persist_sent === "Negative";
  console.log(JSON.stringify(r, null, 2));
  await browser.close();
})();
