// Renders one page JSON (see src/page.ts). Every value from the JSON reaches
// the document as a text node or through setAttribute, never as HTML.

const OUTCOME_LABEL = {
  needs_sme: "Needs SME",
  changes_needed: "Changes needed",
  pass: "Pass",
  skipped: "Skipped",
};

function h(tag, attrs, ...kids) {
  return {
    tag,
    attrs: attrs ?? {},
    kids: kids.flat().filter((k) => k !== null),
  };
}

function safeHref(url) {
  return typeof url === "string" && /^https:\/\//i.test(url) ? url : null;
}

function usd(value) {
  return value === null ? "unpriced" : `$${value.toFixed(4)}`;
}

function lines(f) {
  if (f.line_start === null) return "";
  return f.line_end === null || f.line_end === f.line_start
    ? `:${f.line_start}`
    : `:${f.line_start}-${f.line_end}`;
}

function location(f) {
  return `${f.file}${lines(f)}`;
}

// Anchor ids are built from the finding's id, never from free text.
export function anchor(f) {
  return `finding-${String(f.id).replace(/[^A-Za-z0-9_-]/g, "_")}`;
}

function laneLabel(subject) {
  return subject === "all" ? "General review" : subject;
}

function laneView(lane) {
  return h(
    "div",
    { class: `lane outcome-${lane.outcome}` },
    h("span", { class: "badge" }, OUTCOME_LABEL[lane.outcome] ?? lane.outcome),
    " ",
    h("strong", {}, laneLabel(lane.subject)),
    h("div", {}, lane.why),
    h("div", { class: "muted" }, `${lane.kept} kept, ${lane.dropped} dropped`),
  );
}

function findingView(f) {
  const trace = f.engine_trace;
  return h(
    "div",
    { class: "finding", id: anchor(f) },
    h("a", { href: `#${anchor(f)}` }, h("code", {}, location(f))),
    h("div", {}, f.text),
    f.action === null ? null : h("div", { class: "muted" }, `Fix: ${f.action}`),
    h(
      "div",
      { class: "trace" },
      `lens ${f.lens}`,
      trace === null
        ? ""
        : `, model ${trace.model}, run ${trace.run_id}, prompt ${trace.prompt_hash}`,
    ),
  );
}

function droppedView(f) {
  return h(
    "div",
    { class: "finding" },
    h("code", {}, location(f)),
    h("div", {}, f.text),
    h("div", { class: "muted" }, `Dropped (${f.lens}): ${f.reason}`),
  );
}

function costRow(name, c, model) {
  return h(
    "tr",
    {},
    h("td", {}, name),
    h("td", {}, model ?? ""),
    h("td", {}, String(c.input)),
    h("td", {}, String(c.output)),
    h("td", {}, String(c.cache_read)),
    h("td", {}, String(c.cache_write)),
    h("td", {}, String(c.cache_write_1h)),
    h("td", {}, usd(c.usd)),
  );
}

function costTable(page) {
  const head = [
    "Skill",
    "Model",
    "In",
    "Out",
    "Cache read",
    "Cache write",
    "Cache write 1h",
    "Cost",
  ];
  return h(
    "table",
    {},
    h(
      "thead",
      {},
      h(
        "tr",
        {},
        head.map((t) => h("th", {}, t)),
      ),
    ),
    h(
      "tbody",
      {},
      page.skills.map((s) =>
        costRow(`${s.id}${s.status === "ok" ? "" : " (failed)"}`, s, s.model),
      ),
      costRow("Whole run", page.cost, ""),
    ),
  );
}

export function view(page) {
  const pr = page.pr;
  const href = safeHref(pr.url);
  const title = `${pr.repo}${pr.number === null ? "" : ` #${pr.number}`}: ${pr.title}`;
  return h(
    "main",
    {},
    h("h1", {}, "Findings ", h("span", { class: "beta" }, "(beta)")),
    h(
      "p",
      {},
      href === null ? title : h("a", { href }, title),
      h("br", {}),
      h(
        "span",
        { class: "muted" },
        `by ${pr.author}, head ${pr.head_sha.slice(0, 12)}`,
      ),
    ),
    h(
      "p",
      {},
      h("strong", {}, page.run.approve ? "Would approve" : "Would not approve"),
      page.run.approval_reasons.length === 0
        ? ""
        : ` (${page.run.approval_reasons.join("; ")})`,
      " ",
      h(
        "span",
        { class: "muted" },
        "Shadow review: nothing was posted to the PR.",
      ),
    ),
    h("h2", {}, "Lanes"),
    page.lanes.map(laneView),
    h("h2", {}, `Findings (${page.findings.length})`),
    page.findings.length === 0
      ? h("p", { class: "muted" }, "No finding was kept.")
      : page.findings.map(findingView),
    page.dropped.length === 0
      ? null
      : h(
          "details",
          {},
          h("summary", {}, `Dropped findings (${page.dropped.length})`),
          page.dropped.map(droppedView),
        ),
    h("h2", {}, "Cost"),
    costTable(page),
    h(
      "p",
      { class: "muted" },
      `Run ${page.run.run_id}, plan ${page.run.plan}.`,
      page.cost.unpriced_steps.length === 0
        ? ""
        : ` Unpriced steps: ${page.cost.unpriced_steps.join(", ")}.`,
    ),
  );
}

const ATTRS = new Set(["class", "id", "href"]);

export function mount(doc, node) {
  if (typeof node === "string") return doc.createTextNode(node);
  const el = doc.createElement(node.tag);
  for (const [name, value] of Object.entries(node.attrs)) {
    if (ATTRS.has(name)) el.setAttribute(name, value);
  }
  for (const kid of node.kids) el.appendChild(mount(doc, kid));
  return el;
}

function replace(doc, root, node) {
  while (root.firstChild) root.removeChild(root.firstChild);
  root.appendChild(node);
}

// #src/app.ts:12 picks the first finding covering that line.
// location.hash is percent-encoded; a malformed escape keeps the raw value.
export function decodedHash(hash) {
  try {
    return decodeURIComponent(hash);
  } catch {
    return hash;
  }
}

export function pickByLine(page, hash) {
  const m = /^#(.+):(\d+)$/.exec(hash);
  if (m === null) return null;
  const line = Number(m[2]);
  return (
    page.findings.find(
      (f) =>
        f.file === m[1] &&
        f.line_start !== null &&
        f.line_start <= line &&
        line <= (f.line_end ?? f.line_start),
    ) ?? null
  );
}

export function pageName(search) {
  const name = new URLSearchParams(search).get("p");
  return name !== null && /^[A-Za-z0-9._-]+$/.test(name) && !name.includes("..")
    ? name
    : null;
}

async function main(win) {
  const doc = win.document;
  const root = doc.getElementById("app");
  const say = (text) => replace(doc, root, mount(doc, h("p", {}, text)));
  const name = pageName(win.location.search);
  if (name === null) return say("Open a review as index.html?p=<repo>_<pr>.");
  let page;
  try {
    const res = await win.fetch(`pages/${name}.json`, {
      credentials: "same-origin",
    });
    if (!res.ok) return say(`No review page ${name} (HTTP ${res.status}).`);
    page = await res.json();
  } catch (error) {
    return say(`Could not load ${name}: ${error.message}`);
  }
  if (page.schema_version !== 1)
    return say(
      `Page ${name} has schema version ${String(page.schema_version)}, not 1.`,
    );
  replace(doc, root, mount(doc, view(page)));
  const hash = decodedHash(win.location.hash);
  const picked = pickByLine(page, hash);
  const target =
    picked === null
      ? doc.getElementById(hash.slice(1))
      : doc.getElementById(anchor(picked));
  if (target !== null) {
    if (picked !== null) target.setAttribute("class", "finding picked");
    target.scrollIntoView();
  }
}

if (typeof document !== "undefined") main(window);
