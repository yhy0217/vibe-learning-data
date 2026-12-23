import assert from "node:assert/strict";
import { mkdirSync, mkdtempSync, readFileSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { test } from "node:test";
import {
  type Card,
  InvalidCards,
  cardApplies,
  cardScope,
  cardSet,
  cardsKey,
  codeownersOwner,
  parseCutCards,
  validateCardSet,
  validateCutCards,
} from "./cards.ts";
import { promptHash } from "./findings.ts";
import { type SkillEntry, readersPlan } from "./plan.ts";

const SKILL_PATH = ".claude/skills/review-retries/SKILL.md";
const SKILL_TEXT = [
  "---",
  "name: review-retries",
  "---",
  "# Retries",
  "",
  "## Counts",
  "Retry counts come from config, never literals.",
  "## Backoff",
  "Backoff is exponential.",
].join("\n");

const skill: SkillEntry = {
  id: "review-retries",
  path: SKILL_PATH,
  triggered_by: ["file:src/**"],
};

const trace = {
  run_id: "r",
  lens: "cards-review-retries",
  model: "faux/faux-1",
  prompt_hash: promptHash("p"),
};

function cut(cards: unknown[]) {
  return { cards };
}

const good = {
  id: "no-literal-retries",
  rule: "Retry counts come from config, never literals.",
  source: `${SKILL_PATH}#Counts`,
};

test("a cut card names a heading or lines of its own skill", () => {
  assert.deepEqual(
    validateCutCards(
      cut([
        good,
        { ...good, id: "exp-backoff", source: `${SKILL_PATH}#L8-L9` },
        { ...good, id: "one-line", source: `${SKILL_PATH}#L7` },
      ]),
      SKILL_PATH,
      SKILL_TEXT,
    ),
    [],
  );
  assert.deepEqual(validateCutCards(cut([]), SKILL_PATH, SKILL_TEXT), []);
});

test("the cutter's output is validated strictly", () => {
  const cases: [unknown, RegExp][] = [
    [[], /root: must be an object/],
    [{ cards: [good], extra: 1 }, /extra: unknown field/],
    [{ cards: "no" }, /cards: must be a list/],
    [cut([{ ...good, owner: "x" }]), /cards\[0\]\.owner: unknown field/],
    [cut([{ id: good.id, rule: good.rule }]), /cards\[0\]\.source: required/],
    [
      cut([{ ...good, id: "Not A Slug" }]),
      /cards\[0\]\.id: must be a lowercase slug/,
    ],
    [cut([{ ...good, rule: " " }]), /cards\[0\]\.rule: must be a non-empty/],
    [cut([{ ...good, rule: "a\nb" }]), /cards\[0\]\.rule: must be one line/],
    [cut([{ ...good, rule: "x".repeat(501) }]), /501 characters/],
    [
      cut([{ ...good, source: "other/SKILL.md#Counts" }]),
      /source: must be \.claude/,
    ],
    [
      cut([{ ...good, source: `${SKILL_PATH}#Nowhere` }]),
      /"Nowhere" is not a heading/,
    ],
    [
      cut([{ ...good, source: `${SKILL_PATH}#L5-L99` }]),
      /outside the skill's 9 lines/,
    ],
    [
      cut([{ ...good, source: `${SKILL_PATH}#L5-L2` }]),
      /outside the skill's 9 lines/,
    ],
    [cut([good, good]), /id "no-literal-retries" appears more than once/],
  ];
  for (const [value, error] of cases) {
    const errors = validateCutCards(value, SKILL_PATH, SKILL_TEXT);
    assert.ok(
      errors.some((e) => error.test(e)),
      `${JSON.stringify(value)}: ${errors.join("; ")}`,
    );
  }
  assert.throws(
    () => parseCutCards("{", SKILL_PATH, SKILL_TEXT),
    (e) => e instanceof InvalidCards && /not JSON/.test(e.message),
  );
});

test("a card set takes its skill's paths and owner, and is checked again on reuse", () => {
  const set = cardSet(
    skill,
    [good],
    { paths: ["src/**"], owner: "VALIDATION" },
    "k",
    trace,
  );
  assert.deepEqual(set.cards, [
    {
      id: "review-retries:no-literal-retries",
      rule: good.rule,
      source: good.source,
      paths: ["src/**"],
      owner: "VALIDATION",
    },
  ]);
  assert.deepEqual(validateCardSet(set, SKILL_TEXT), []);
  const bad = (card: Partial<Card>) =>
    validateCardSet(
      { ...set, cards: [{ ...set.cards[0], ...card }] },
      SKILL_TEXT,
    );
  assert.match(
    bad({ id: "no-literal-retries" }).join(),
    /must be a lowercase slug like review-retries:/,
  );
  assert.match(bad({ paths: [""] }).join(), /paths: must be a list of globs/);
  assert.match(bad({ owner: undefined }).join(), /owner: must be a string/);
  assert.deepEqual(validateCardSet({ ...set, cards: [] }, "# Other\n"), []);
  assert.match(
    validateCardSet(set, "# Other\n").join(),
    /"Counts" is not a heading/,
    "a cached card whose heading is gone is refused",
  );
});

test("the cache key changes with the skill's path and text", () => {
  const key = cardsKey(skill, SKILL_TEXT);
  assert.match(key, /^[0-9a-f]{64}$/);
  assert.equal(cardsKey({ ...skill }, SKILL_TEXT), key);
  assert.notEqual(cardsKey(skill, `${SKILL_TEXT}\nMore.`), key);
  assert.notEqual(
    cardsKey({ ...skill, path: "other/SKILL.md" }, SKILL_TEXT),
    key,
  );
});

test("owner comes from product_area, then CODEOWNERS; paths from scope_filter; else empty", () => {
  const checkout = mkdtempSync(join(tmpdir(), "cards-owners-"));
  assert.deepEqual(cardScope(skill, checkout), { paths: [], owner: "" });
  mkdirSync(join(checkout, ".github"));
  writeFileSync(
    join(checkout, ".github/CODEOWNERS"),
    "# owners\n* @faire/everyone\n.claude/skills/ @faire/skills # skills\n/src/ @faire/src\n",
  );
  assert.equal(codeownersOwner(checkout, SKILL_PATH), "@faire/skills");
  assert.equal(codeownersOwner(checkout, "src/app.ts"), "@faire/src");
  assert.equal(codeownersOwner(checkout, "lib/src/app.ts"), "@faire/everyone");
  assert.deepEqual(
    cardScope(
      {
        ...skill,
        product_area: "VALIDATION",
        scope_filter: { paths: ["**/*.ts"] },
      },
      checkout,
    ),
    { paths: ["**/*.ts"], owner: "VALIDATION" },
  );
  assert.deepEqual(cardScope(skill, checkout), {
    paths: [],
    owner: "@faire/skills",
  });
  assert.equal(
    cardScope({ ...skill, path: "/shared/skills/x/SKILL.md" }, checkout).owner,
    "",
    "a shared skill outside the checkout has no CODEOWNERS entry here",
  );
});

test("a card applies when one of its paths matches a changed file, or when it has none", () => {
  const card = { ...good, id: "s:c", paths: ["src/**/*.ts"], owner: "" };
  assert.ok(cardApplies(card, ["README.md", "src/a/b.ts"]));
  assert.ok(!cardApplies(card, ["README.md", "src/a/b.py"]));
  assert.ok(cardApplies({ ...card, paths: [] }, ["anything"]));
});

test("a card's ** and * also match dotted paths, as the skill's scope_filter does", () => {
  const card = { ...good, id: "s:c", paths: ["**/*.yml"], owner: "" };
  assert.ok(cardApplies(card, [".github/workflows/ci.yml"]));
  assert.ok(!cardApplies(card, [".github/workflows/ci.json"]));
});

test("the rules reader's index lists only the cards for the changed paths", () => {
  const dir = mkdtempSync(join(tmpdir(), "cards-plan-"));
  const skills: SkillEntry[] = [
    { ...skill },
    { id: "review-sql", path: "sql/SKILL.md", triggered_by: [] },
    { id: "review-docs", path: "docs/SKILL.md", triggered_by: [] },
  ];
  const card = (id: string, paths: string[]): Card => ({
    id,
    rule: `Rule ${id}.`,
    source: `x#${id}`,
    paths,
    owner: "",
  });
  const plan = readersPlan(skills, dir, join(dir, "readers"), {
    cards: [
      card("review-retries:no-literals", ["src/**"]),
      card("review-sql:indexed", ["**/*.sql"]),
      card("review-docs:everywhere", []),
    ],
    changedFiles: ["src/app.ts"],
  });
  const rules = plan.find((l) => l.lens.skill_id === "reader-rules");
  assert.ok(rules !== undefined);
  assert.deepEqual(rules.lens.sources, ["review-retries", "review-docs"]);
  assert.deepEqual(rules.lens.cards, {
    "review-retries:no-literals": "review-retries",
    "review-docs:everywhere": "review-docs",
  });
  const text = readFileSync(rules.skill?.path as string, "utf8");
  assert.match(
    text,
    /^- `review-retries:no-literals`: Rule review-retries:no-literals\. \(source: `x#review-retries:no-literals`\)$/m,
  );
  assert.doesNotMatch(text, /review-sql/);

  const none = readersPlan(skills, dir, join(dir, "readers2"), {
    cards: [card("review-sql:indexed", ["**/*.sql"])],
    changedFiles: ["src/app.ts"],
  });
  assert.ok(
    none.every((l) => l.lens.skill_id !== "reader-rules"),
    "no card applies, so no rules reader",
  );
});
