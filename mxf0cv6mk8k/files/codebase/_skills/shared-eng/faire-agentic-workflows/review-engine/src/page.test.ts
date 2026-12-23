import assert from "node:assert/strict";
import { cpSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { test } from "node:test";
import {
  anchor,
  decodedHash,
  mount,
  pageName,
  pickByLine,
  view,
} from "../site/findings.js";
import { type Page, buildPage } from "./page.ts";
import { tempDir } from "./testing/layout.ts";

const FIXTURE = join(import.meta.dirname, "..", "fixtures", "page", "artifact");

function page(): Page {
  return buildPage(FIXTURE, "Faire/example");
}

test("the builder turns an artifact folder into a page", () => {
  const p = page();
  assert.equal(p.pr.number, 4242);
  assert.equal(p.pr.repo, "Faire/example");
  assert.equal(p.run.approve, false);
  assert.deepEqual(p.run.approval_reasons, ["security: needs_sme"]);
});

test("lanes carry outcome and why, worst first, with counts", () => {
  const p = page();
  assert.deepEqual(
    p.lanes.map((l) => [l.subject, l.outcome, l.kept, l.dropped]),
    [
      ["security", "needs_sme", 1, 1],
      ["all", "changes_needed", 1, 1],
      ["style", "skipped", 0, 0],
    ],
  );
  assert.equal(p.lanes[0].why, "A token leak needs a security reviewer.");
});

test("kept findings carry file, line, text, lens, model and trace", () => {
  const f = page().findings.find((x) => x.id === "f1");
  assert.deepEqual(
    [f?.file, f?.line_start, f?.line_end, f?.lens, f?.lane],
    ["src/app.ts", 2, 4, "review-retries", "all"],
  );
  assert.equal(f?.engine_trace?.model, "anthropic/claude-sonnet-5-5");
  assert.equal(f?.engine_trace?.run_id, "run-1");
});

test("dropped findings keep their reason", () => {
  const dropped = page().dropped;
  assert.equal(dropped.length, 2);
  assert.equal(
    dropped[0].reason,
    "dedup_reason: Same as an existing PR comment.",
  );
  assert.equal(dropped[1].lane, "security");
  assert.equal(
    dropped[1].reason,
    "pool_reason: Not reachable from user input.",
  );
});

test("skills are the lenses that ran, with cost, and the run total has cache writes", () => {
  const p = page();
  assert.deepEqual(
    p.skills.map((s) => [s.id, s.status, s.usd]),
    [
      ["review-retries", "ok", 0.5],
      ["review-security", "ok", null],
      ["cursor_review", "failed", 0],
    ],
  );
  assert.equal(p.cost.usd, 0.75);
  assert.equal(p.cost.cache_write, 7);
  assert.equal(p.cost.cache_write_1h, 3);
  assert.deepEqual(p.cost.unpriced_steps, ["review-security"]);
});

function withRun(change: (run: Record<string, unknown>) => void): string {
  const dir = tempDir();
  cpSync(FIXTURE, dir, { recursive: true });
  const path = join(dir, "engine", "run.json");
  const run = JSON.parse(readFileSync(path, "utf8"));
  change(run);
  writeFileSync(path, JSON.stringify(run));
  return dir;
}

test("the builder refuses a review that did not finish", () => {
  const dir = withRun((run) => {
    run.status = "failed";
  });
  assert.throws(() => buildPage(dir, "r"), /only a finished review has a page/);
});

test("the builder refuses an unknown outcome or a malformed list", () => {
  const badOutcome = withRun((run) => {
    (run.pools as { outcome: string }[])[0].outcome = "maybe";
  });
  assert.throws(() => buildPage(badOutcome, "r"), /outcome maybe/);
  const badReasons = withRun((run) => {
    run.approval = { approve: false, reasons: "no" };
  });
  assert.throws(
    () => buildPage(badReasons, "r"),
    /approval\.reasons must be a list of strings/,
  );
});

test("the builder names the missing file when the folder is not an artifact", () => {
  assert.throws(() => buildPage(tempDir(), "r"), /engine\/run\.json/);
});

class FakeNode {
  children: FakeNode[] = [];
  attrs: Record<string, string> = {};
  tag: string;
  text?: string;
  constructor(tag: string, text?: string) {
    this.tag = tag;
    this.text = text;
  }
  setAttribute(name: string, value: string) {
    this.attrs[name] = value;
  }
  appendChild(kid: FakeNode) {
    this.children.push(kid);
  }
  set innerHTML(_: string) {
    throw new Error("innerHTML must not be used");
  }
  set outerHTML(_: string) {
    throw new Error("outerHTML must not be used");
  }
  all(): FakeNode[] {
    return [this, ...this.children.flatMap((c) => c.all())];
  }
}

const fakeDoc = {
  createElement: (tag: string) => new FakeNode(tag),
  createTextNode: (text: string) => new FakeNode("#text", text),
};

test("a finding containing <script> renders as text", () => {
  const p = JSON.parse(JSON.stringify(page())) as Page;
  p.findings[1].text = "<script>alert(1)</script>";
  p.findings[1].file = '"><img src=x onerror=alert(1)>';
  p.pr.title = "<b>bold</b>";
  p.pr.url = "javascript:alert(1)";
  p.lanes[0].why = "<script>why()</script>";
  p.dropped[0].reason = "<script>reason()</script>";
  const root = mount(fakeDoc, view(p)) as unknown as FakeNode;
  const nodes = root.all();
  assert.equal(
    nodes.some((n) => n.tag === "script" || n.tag === "img" || n.tag === "b"),
    false,
  );
  const texts = nodes.filter((n) => n.tag === "#text").map((n) => n.text);
  assert.ok(texts.includes("<script>alert(1)</script>"));
  assert.ok(texts.includes("<script>why()</script>"));
  assert.ok(texts.some((t) => t?.includes("<script>reason()</script>")));
  assert.ok(texts.some((t) => t?.includes("<img src=x onerror=alert(1)>")));
  const hrefs = nodes.map((n) => n.attrs.href).filter((x) => x !== undefined);
  assert.ok(hrefs.every((h) => !h.startsWith("javascript:")));
});

test("the shell never builds HTML from data", () => {
  const js = readFileSync(
    join(FIXTURE, "..", "..", "..", "site", "findings.js"),
    "utf8",
  );
  const html = readFileSync(
    join(FIXTURE, "..", "..", "..", "site", "index.html"),
    "utf8",
  );
  assert.doesNotMatch(
    js,
    /innerHTML|outerHTML|insertAdjacentHTML|document\.write|eval\(/,
  );
  assert.doesNotMatch(html, /<script[^>]+src="https?:/);
});

test("the page lists lanes before findings and cost last, worst lane first", () => {
  const root = mount(fakeDoc, view(page())) as unknown as FakeNode;
  const heads = root
    .all()
    .filter((n) => n.tag === "h2")
    .map((n) => n.children[0].text);
  assert.deepEqual(heads, ["Lanes", "Findings (2)", "Cost"]);
  const lanes = root.all().filter((n) => n.attrs.class?.startsWith("lane "));
  assert.deepEqual(
    lanes.map((n) => n.attrs.class),
    [
      "lane outcome-needs_sme",
      "lane outcome-changes_needed",
      "lane outcome-skipped",
    ],
  );
});

test("findings link by anchor and by file:line", () => {
  const p = page();
  assert.equal(anchor({ id: "a b/../c" }), "finding-a_b____c");
  assert.equal(pickByLine(p, "#src/app.ts:3")?.id, "f1");
  assert.equal(pickByLine(p, "#src/app.ts:5"), null);
  assert.equal(pickByLine(p, "#nonsense"), null);
});

test("only plain names open a page", () => {
  assert.equal(pageName("?p=Faire_backend_12"), "Faire_backend_12");
  assert.equal(pageName("?p=../secret"), null);
  assert.equal(pageName("?p=a/b"), null);
  assert.equal(pageName(""), null);
});

test("a percent-encoded hash is decoded, and a malformed one is kept as is", () => {
  assert.equal(decodedHash("#src/my%20file.ts:3"), "#src/my file.ts:3");
  assert.equal(decodedHash("#bad%E0%A4%A"), "#bad%E0%A4%A");
});
