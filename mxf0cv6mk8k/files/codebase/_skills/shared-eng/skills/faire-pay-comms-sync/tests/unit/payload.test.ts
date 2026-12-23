import { describe, expect, it } from "vitest";

import {
  NOTION,
  SLACK_CHANNEL,
  SLACK_MAX_MESSAGE_CHARS,
} from "../../lib/config.ts";
import {
  formPayload,
  unresolvedActive,
  type Payload,
  type RunMode,
} from "../../lib/payload.ts";
import type {
  Changeset,
  ChangesetBundle,
  ChangesetField,
} from "../../lib/types.ts";

const LIVE_PAGE_URL = `https://app.notion.com/p/${NOTION.changeSetPage.live}`;
const MODES: readonly RunMode[] = ["dry", "dry-send-results", "live"];

const bundleOf = (
  overrides: Partial<ChangesetBundle> = {},
): ChangesetBundle => ({
  generatedAt: "2026-08-25T00:00:00.000Z",
  sourceShas: { backend: "abc123def456789", frontend: "def456abc123789" },
  changesets: [],
  skipped: [],
  assertions: [],
  cadenceOff: null,
  ...overrides,
});

const field = (overrides: Partial<ChangesetField> = {}): ChangesetField => ({
  field: "Subject",
  variant: "x",
  old: null,
  new: "See if you qualify for a higher Faire Pay limit",
  disposition: "auto",
  citation: { path: "backend/x/strings_en.properties", line: 354 },
  note: null,
  ...overrides,
});

const changeset = (overrides: Partial<Changeset> = {}): Changeset => ({
  key: "K#x",
  channel: "emails",
  operation: "create",
  rowUrl: null,
  fields: [field()],
  reasoning: null,
  confidence: null,
  blocked: null,
  ...overrides,
});

const update = (overrides: Partial<Changeset> = {}): Changeset =>
  changeset({
    operation: "update",
    rowUrl: "https://app.notion.com/row",
    ...overrides,
  });

const form = (
  overrides: Partial<ChangesetBundle> = {},
  mode: RunMode = "dry",
): Payload => formPayload(bundleOf(overrides), { mode, runDate: "2026-08-25" });

const listedKeys = (payload: Payload) =>
  payload.slack.text
    .split("\n")
    .filter((line) => line.startsWith("- `"))
    .map((line) => line.split("`")[1]);

const FAILED = {
  name: "templateBindings",
  expectedAtLeast: 14,
  actual: 0,
  ok: false,
};

describe("whether a run is empty", () => {
  it.each<[string, Partial<ChangesetBundle>, boolean]>([
    ["nothing to report", {}, true],
    [
      "only dismissed findings",
      { changesets: [changeset({ dismissed: "Deprecated." })] },
      true,
    ],
    [
      "a finding that survived adjudication",
      {
        changesets: [
          changeset({ key: "DEAD#x", dismissed: "Deprecated." }),
          changeset(),
        ],
      },
      false,
    ],
    [
      "a skipped row",
      {
        skipped: [{ key: null, rowUrl: "https://n/1", reason: "no Key value" }],
      },
      false,
    ],
    ["a failed extraction assertion", { assertions: [FAILED] }, false],
    [
      "an unchecked Cadence, whose toggle is the next run's baseline",
      { cadenceOff: "no previous run to compare against" },
      false,
    ],
  ])("%s", (_, overrides, expected) => {
    for (const mode of MODES) {
      expect(form(overrides, mode).empty).toBe(expected);
    }
  });

  it.each<[string, Partial<ChangesetBundle>, string]>([
    [
      "orphans",
      { changesets: [changeset({ operation: "flag", fields: [] })] },
      "1 orphaned or skipped row is listed in the Slack summary.",
    ],
    [
      "skips",
      {
        skipped: [{ key: null, rowUrl: "https://n/1", reason: "no Key value" }],
      },
      "1 orphaned or skipped row is listed in the Slack summary.",
    ],
    [
      "an unchecked Cadence",
      { cadenceOff: "no previous run to compare against" },
      "Cadence was not checked: no previous run to compare against.",
    ],
  ])(
    "never claims agreement on a toggle written for %s",
    (_, overrides, line) => {
      const { markdown } = form(overrides, "live").notion;
      expect(markdown).toContain(line);
      expect(markdown).not.toContain("agree");
    },
  );

  it("never tells Slack the Hub agrees when Cadence went unchecked", () => {
    const { text } = form(
      { cadenceOff: "no previous run to compare against" },
      "live",
    ).slack;
    expect(text).toContain("no new or changed rows");
    expect(text).toContain("Cadence was not checked");
    expect(text).not.toContain("agree");
  });
});

describe("delivery per mode", () => {
  it.each<[RunMode, string, boolean, string, string | null]>([
    ["dry", "none", false, "none", null],
    [
      "dry-send-results",
      "authed-user-dm",
      true,
      "change-set",
      NOTION.changeSetPage.drySendResults,
    ],
    ["live", "channel", false, "change-set", NOTION.changeSetPage.live],
  ])("%s", (mode, slackTo, hasDm, notionTo, pageId) => {
    const payload = form({ changesets: [changeset()] }, mode);
    expect(payload.mode).toBe(mode);
    expect(payload.slack.channel).toBe(SLACK_CHANNEL);
    expect([
      payload.slack.deliverTo,
      payload.slack.dmText !== undefined,
    ]).toEqual([slackTo, hasDm]);
    expect([payload.notion.deliverTo, payload.notion.pageId]).toEqual([
      notionTo,
      pageId,
    ]);
  });

  it("never appends a send-results run to the live page", () => {
    expect(NOTION.changeSetPage.drySendResults).not.toBe(
      NOTION.changeSetPage.live,
    );
  });

  it("heads the DM in standard Markdown, above the exact message", () => {
    const { slack } = form({ changesets: [changeset()] }, "dry-send-results");
    expect(slack.dmText).toContain("**Send-results run.**");
    expect(slack.dmText).toContain("**not** posted to #pod-faire-pay-eng");
    expect(slack.dmText).not.toContain("<#");
    expect(slack.dmText?.endsWith(slack.text)).toBe(true);
  });
});

describe("the Slack summary", () => {
  it("links the Change Set in Markdown, not Slack mrkdwn", () => {
    const { text } = form({ changesets: [changeset()] }).slack;
    expect(text).toContain(`](${LIVE_PAGE_URL})`);
    expect(text).not.toContain(`<${LIVE_PAGE_URL}|`);
  });

  it("says so plainly when nothing changed", () => {
    expect(form().slack.text).toContain("no changes");
  });

  it("says when Cadence was not checked, with or without findings", () => {
    const note = "Cadence was not checked: no previous run to compare against.";
    const off = { cadenceOff: "no previous run to compare against" };
    expect(form(off).slack.text.split("\n")).toContain(note);
    expect(
      form({ ...off, changesets: [changeset()] }).slack.text.split("\n"),
    ).toContain(note);
    expect(form({ changesets: [changeset()] }).slack.text).not.toContain(
      "Cadence was not checked",
    );
  });

  it("leads with an assertion failure instead of reporting no changes", () => {
    const { text } = form({ assertions: [FAILED] }).slack;
    expect(text).toContain("could not trust its own extraction");
    expect(text).not.toContain("no changes");
  });

  it("lists every entry, in reconcile's order, when nothing is marked", () => {
    const keys = Array.from({ length: 12 }, (_, i) => `KEY_${i}`);
    const payload = form({ changesets: keys.map((key) => changeset({ key })) });
    expect(payload.slack.text).toContain("12 new");
    expect(listedKeys(payload)).toEqual(keys);
  });

  it("leads with highlighted entries in their order, dropping none", () => {
    const payload = form({
      changesets: [
        changeset({ key: "A#1" }),
        changeset({ key: "B#2", highlight: true }),
        changeset({ key: "C#3" }),
        changeset({ key: "D#4", highlight: true }),
      ],
    });
    expect(listedKeys(payload)).toEqual(["B#2", "D#4", "A#1", "C#3"]);
  });

  const textFor = (count: number, cadenceOff: string | null = null) =>
    form({
      cadenceOff,
      changesets: Array.from({ length: count }, (_, i) =>
        changeset({
          key: `R_T_USA_2607_FAIRE_PAY_SOME_LONG_COMM_NAME_${i}#variant_${i}`,
        }),
      ),
    }).slack.text;

  it("lists every entry at a realistic run size", () => {
    const text = textFor(40);
    expect(text.length).toBeLessThanOrEqual(SLACK_MAX_MESSAGE_CHARS);
    expect(text).not.toContain("more");
    expect(text).toContain("_39#variant_39");
  });

  /** Slack rejects a message over its limit outright. */
  it("trims only when the message would otherwise be rejected", () => {
    const text = textFor(400);
    const listed = text.split("\n").filter((l) => l.startsWith("- `")).length;
    const omitted = Number(/…and (\d+) more$/m.exec(text)?.[1] ?? "0");
    expect(text.length).toBeLessThanOrEqual(SLACK_MAX_MESSAGE_CHARS);
    expect(listed + omitted).toBe(400);
    expect(text).toContain(LIVE_PAGE_URL);
    expect(
      textFor(400, "no previous run to compare against").length,
    ).toBeLessThanOrEqual(SLACK_MAX_MESSAGE_CHARS);
  });
});

describe("the Change Set entry", () => {
  it("is titled by the run date and leads with the source SHAs", () => {
    const { notion } = form({ changesets: [changeset()] });
    expect(notion.toggleTitle).toBe("2026-08-25");
    expect(notion.markdown.split("\n")[0]).toBe(
      "Source: backend `abc123def456`, frontend `def456abc123`",
    );
  });

  it("renders only the template's sections, counting the rest in Slack", () => {
    const payload = form({
      changesets: [
        changeset({ key: "NEW#a" }),
        update({ key: "DRIFT#b" }),
        update({
          key: "ORPHAN#c",
          operation: "flag",
          fields: [],
          blocked: "row has no counterpart in code",
        }),
        changeset({ key: "DEAD#d", dismissed: "Deprecated enum." }),
      ],
      skipped: [{ key: null, rowUrl: "https://n/1", reason: "no Key value" }],
    });
    const headings = payload.notion.markdown
      .split("\n")
      .filter((line) => line.startsWith("## "));
    expect(headings).toEqual([
      "## New comms with no row (1)",
      "## Rows that changed (1)",
    ]);
    expect(payload.notion.markdown).not.toContain("no counterpart");
    expect(payload.slack.text).toContain(
      "1 new, 1 changed, 1 orphaned, 1 skipped",
    );
    expect(`${payload.notion.markdown}${payload.slack.text}`).not.toContain(
      "DEAD#d",
    );
  });

  it("still shows a failed extraction assertion", () => {
    expect(form({ assertions: [FAILED] }).notion.markdown).toContain(
      "treat this run as unreliable",
    );
  });

  it("cites each changed value, and flags a Cadence tripwire for a human", () => {
    const markdown = form({
      changesets: [
        update({
          fields: [
            field(),
            field({
              field: "Cadence",
              old: "Day 3, then weekly",
              new: null,
              disposition: "propose",
              citation: { path: "backend/x/FairePayQueries.kt", line: 80 },
            }),
          ],
        }),
      ],
    }).notion.markdown;
    expect(markdown).toContain("backend/x/strings_en.properties:354");
    expect(markdown).toContain("cadence logic changed");
    expect(markdown).toContain("_(review)_");
    expect(markdown).toContain("  - in the Hub: Day 3, then weekly");
  });

  it.each<[string, unknown, boolean]>([
    ["keeps a create dismissed with null", null, false],
    ["keeps a create dismissed with an empty string", "", false],
    ["keeps a create dismissed with whitespace", "   ", false],
    ["drops a create dismissed with a real reason", "Deprecated enum.", true],
  ])("%s", (_, dismissed, dropped) => {
    const markdown = form({
      changesets: [changeset({ dismissed: dismissed as string })],
    }).notion.markdown;
    expect(markdown.includes("## New comms with no row (1)")).toBe(!dropped);
  });
});

describe("agent prose cannot corrupt the page", () => {
  const markdownFor = (overrides: Partial<Changeset>) =>
    form({ changesets: [update(overrides)] }).notion.markdown;

  const unescapedBackticks = (markdown: string) =>
    (markdown.match(/(?<!\\)`/g) ?? []).length;

  it("escapes a lone backtick in reasoning or a blocked note", () => {
    const clean = unescapedBackticks(markdownFor({ reasoning: "plain" }));
    expect(unescapedBackticks(markdownFor({ reasoning: "a * _ ` $" }))).toBe(
      clean,
    );
    expect(markdownFor({ blocked: "cited ` line" })).toContain(
      "cited \\` line",
    );
  });

  it("escapes reserved characters inside a proposed value", () => {
    const markdown = markdownFor({
      fields: [field({ field: "Message", new: "get ${amount} | now" })],
    });
    expect(markdown).toContain("get \\$\\{amount\\} \\| now");
  });

  it("leaves the sibling note's link clickable", () => {
    const link = "[K#x](https://app.notion.com/p/abc)";
    expect(
      markdownFor({
        blocked: `sender also delivers ${link}, already documented`,
      }),
    ).toContain(link);
  });
});

describe("new comms as databases", () => {
  const notionFor = (changesets: Changeset[]) => form({ changesets }).notion;
  const rowFor = (overrides: Partial<Changeset>) =>
    notionFor([changeset(overrides)]).newRows[0]?.rows[0];

  it("leaves one placeholder per channel that has new rows", () => {
    const notion = notionFor([
      changeset({ key: "K#x", channel: "emails" }),
      changeset({ key: "S#x", channel: "sms" }),
    ]);
    expect(notion.newRows.map((g) => g.channel)).toEqual(["emails", "sms"]);
    for (const group of notion.newRows) {
      expect(notion.markdown).toContain(group.placeholder);
    }
    expect(notion.markdown).not.toContain("{{DATABASE:notifications}}");
  });

  it("emits no groups and no placeholder when nothing is new", () => {
    const notion = notionFor([update()]);
    expect(notion.newRows).toEqual([]);
    expect(notion.markdown).not.toContain("{{DATABASE:");
  });

  it("mirrors the Hub schema, Screenshots included, so a paste aligns by name", () => {
    expect(notionFor([changeset()]).newRows[0]?.schema).toBe(
      'CREATE TABLE ("Email" TITLE, "Key" RICH_TEXT, ' +
        "\"Source\" SELECT('Code':blue, 'Braze':purple), " +
        '"Subject" RICH_TEXT, "From" RICH_TEXT, "Template / compiler" RICH_TEXT, ' +
        '"Active" CHECKBOX, "Cadence" RICH_TEXT, "Screenshots" FILES)',
    );
  });

  it.each<[Changeset["channel"], string]>([
    ["emails", "Email"],
    ["notifications", "Notification"],
    ["sms", "SMS"],
  ])("titles an unnamed %s row with its key", (channel, title) => {
    const row = rowFor({ key: "K#x", channel, fields: [] });
    expect(Object.entries(row ?? {}).slice(0, 2)).toEqual([
      [title, "K#x"],
      ["Key", "K#x"],
    ]);
  });

  it("titles a named row with the adjudicated name", () => {
    const row = rowFor({ fields: [field({ field: "Email", new: "Payday" })] });
    expect([row?.["Email"], row?.["Key"]]).toEqual(["Payday", "K#x"]);
  });

  it("writes values through verbatim and omits empty ones", () => {
    const body = `Pay now | today\nText STOP to opt out. ${"x".repeat(400)}`;
    const row = rowFor({
      channel: "sms",
      fields: [
        field({ field: "Message", new: body }),
        field({ field: "From", new: "" }),
      ],
    });
    expect(row?.["Message"]).toBe(body);
    expect(row).not.toHaveProperty("From");
    expect(row).not.toHaveProperty("Active");
    expect(row).not.toHaveProperty("Cadence");
  });

  it("keeps citations and warnings out of the row data", () => {
    const notion = notionFor([
      changeset({ blocked: "sender also delivers 1 other Braze message" }),
    ]);
    const rows = JSON.stringify(notion.newRows);
    expect(rows).not.toContain("strings_en.properties");
    expect(rows).not.toContain("sender also delivers");
    expect(notion.markdown).not.toContain("strings_en.properties");
  });

  it("writes an answered Active as a checkbox and names an unanswered one", () => {
    const withActive = (active: boolean | null) =>
      form({
        changesets: [
          changeset({
            fields: [
              field({ field: "Active", new: active, disposition: "propose" }),
            ],
          }),
        ],
      });
    expect(withActive(true).notion.newRows[0]?.rows[0]?.["Active"]).toBe(
      "__YES__",
    );
    expect(withActive(false).notion.newRows[0]?.rows[0]?.["Active"]).toBe(
      "__NO__",
    );
    expect(unresolvedActive(withActive(true))).toEqual([]);
    expect(unresolvedActive(withActive(null))).toEqual(["K#x"]);
  });

  it("configures each view with columns its schema defines and a valid wrap", () => {
    const groups = notionFor(
      (["emails", "notifications", "sms"] as const).map((channel) =>
        changeset({ key: `${channel}#x`, channel }),
      ),
    ).newRows;
    expect(groups).toHaveLength(3);
    for (const group of groups) {
      const shown = /^SHOW (.*?);/.exec(group.viewConfigure)?.[1] ?? "";
      for (const [, column] of shown.matchAll(/"([^"]+)"/g)) {
        expect(group.schema).toContain(`"${column}"`);
      }
      expect(group.viewConfigure).toMatch(/WRAP CELLS (true|false)$/);
    }
  });
});
