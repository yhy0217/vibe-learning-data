import { describe, expect, it } from "vitest";

import { reconcile } from "../../lib/reconcile.ts";
import type { CadenceChanges, ChangesetBundle, Join } from "../../lib/types.ts";
import type { InventoryRecord, NotionRow } from "./support.ts";
import { brazeRecord, emailRecord, inventoryOf, notionRow } from "./support.ts";

const BASELINE = "0a1b2c3d4e5f";

const run = (
  records: readonly InventoryRecord[],
  rows: readonly NotionRow[],
  cadence: CadenceChanges = { since: BASELINE, paths: [] },
) =>
  reconcile({
    inventory: inventoryOf(records, [], cadence),
    rows,
    sourceShas: { backend: "abc123def456" },
  });

const fieldOf = (bundle: ChangesetBundle, name: string) =>
  bundle.changesets.flatMap((c) => c.fields).find((f) => f.field === name);

const createdField = (record: InventoryRecord, name: string) =>
  fieldOf(run([record], []), name);

describe("joining", () => {
  it("proposes creation when code has a comm with no row", () => {
    const bundle = run([emailRecord({ key: "K#x" })], []);
    expect(bundle.changesets.map((c) => [c.operation, c.rowUrl])).toEqual([
      ["create", null],
    ]);
  });

  it("flags a row with no counterpart in code without proposing removal", () => {
    const bundle = run([], [notionRow({ syncKey: "GONE#x" })]);
    expect(bundle.changesets.map((c) => [c.operation, c.fields])).toEqual([
      ["flag", []],
    ]);
  });

  it("skips an unkeyed row rather than guessing which comm it is", () => {
    const bundle = run([], [notionRow({ syncKey: null })]);
    expect(bundle.changesets).toEqual([]);
    expect(bundle.skipped).toHaveLength(1);
    expect(bundle.skipped[0]?.reason).toContain("no Key value");
  });

  it("skips every row sharing a key and never stages a third", () => {
    const bundle = run(
      [emailRecord({ key: "K#x" })],
      [
        notionRow({ syncKey: "K#x", url: "https://notion.so/a" }),
        notionRow({ syncKey: "K#x", url: "https://notion.so/b" }),
      ],
    );
    expect(bundle.skipped.map((s) => s.rowUrl)).toEqual([
      "https://notion.so/a",
      "https://notion.so/b",
    ]);
    expect(bundle.skipped[0]?.reason).toContain("share this key");
    expect(bundle.changesets).toEqual([]);
  });

  it.each<[string, InventoryRecord, NotionRow, string]>([
    [
      "a Source disagreement",
      brazeRecord({ key: "K#x" }),
      notionRow({
        syncKey: "K#x",
        fields: {
          Source: "Code",
          Subject: "A Braze subject",
          From: "hello@email3.faire.com",
          "Template / compiler": "Backend: K",
        },
      }),
      "Braze-delivered",
    ],
    [
      "copy that could not be resolved",
      emailRecord({
        key: "K#x",
        fields: { Subject: null, CopyUnresolved: "sheet unreadable" },
      }),
      notionRow({ syncKey: "K#x" }),
      "sheet unreadable",
    ],
  ])(
    "reports %s on a row whose fields otherwise agree",
    (_, record, row, note) => {
      const bundle = run([record], [row]);
      expect(bundle.changesets).toHaveLength(1);
      expect(bundle.changesets[0]?.fields).toEqual([]);
      expect(bundle.changesets[0]?.blocked).toContain(note);
    },
  );

  it("does not report a weak join on a row with nothing proposed", () => {
    const bundle = run(
      [
        emailRecord({
          key: "K#x",
          joins: {
            compiler: { value: "X", strength: "fuzzy", note: "sub" },
          },
        }),
      ],
      [notionRow({ syncKey: "K#x" })],
    );
    expect(bundle.changesets).toEqual([]);
  });

  it.each<[string, Record<string, Join>, string | null]>([
    [
      "surfaces a weak join that decided a proposed value",
      { compiler: { value: "XEmailCompiler", strength: "fuzzy", note: "sub" } },
      "compiler: fuzzy (sub)",
    ],
    [
      "stays quiet about a weak join that feeds no documented field",
      { frontendTemplate: { value: null, strength: "unmatched" } },
      null,
    ],
    [
      "stays quiet about a spelling-variant match",
      {
        fetcher: {
          value: "FinishEnrollmentReminder",
          strength: "fuzzy",
          note: "spelling variant of FINISH_ENROLMENT_REMINDER",
        },
      },
      null,
    ],
  ])("%s", (_, joins, blocked) => {
    const bundle = run([emailRecord({ key: "K#x", joins })], []);
    expect(bundle.changesets[0]?.blocked).toBe(blocked);
  });
});

describe("derivable field drift", () => {
  it("marks a plain string mismatch as auto", () => {
    const bundle = run(
      [
        emailRecord({
          key: "K#x",
          fields: { Subject: "Payment is due Friday" },
        }),
      ],
      [notionRow({ syncKey: "K#x", fields: { Subject: "Payment is due" } })],
    );
    const subject = fieldOf(bundle, "Subject");
    expect([subject?.disposition, subject?.old, subject?.new]).toEqual([
      "auto",
      "Payment is due",
      "Payment is due Friday",
    ]);
  });

  it("downgrades to propose when Notion holds curated multi-variant prose", () => {
    const curated =
      'Three copy variants based on why the payment failed:\n\n• Generic: "Your payment failed."';
    const bundle = run(
      [
        emailRecord({
          key: "K#x",
          fields: { Message: "Your payment failed." },
        }),
      ],
      [notionRow({ syncKey: "K#x", fields: { Message: curated } })],
    );
    expect(fieldOf(bundle, "Message")?.disposition).toBe("propose");
  });

  it("never proposes an editorial field from a code value", () => {
    const bundle = run(
      [emailRecord({ key: "K#x", fields: { Cadence: "every 3 days" } })],
      [
        notionRow({
          syncKey: "K#x",
          fields: { Cadence: "Day 3, then weekly" },
        }),
      ],
    );
    expect(bundle.changesets).toEqual([]);
  });

  it("proposes the named placeholder form rather than the positional one", () => {
    const record = emailRecord({ key: "K#x" });
    const bundle = run(
      [
        {
          ...record,
          fields: {
            ...record.fields,
            Subject: {
              value: "Pay by {0}",
              citation: null,
              named: "Pay by {paymentDueAt}",
            },
          },
        },
      ],
      [notionRow({ syncKey: "K#x", fields: { Subject: "Pay now" } })],
    );
    expect(fieldOf(bundle, "Subject")?.new).toBe("Pay by {paymentDueAt}");
  });
});

describe("what counts as drift", () => {
  const PHONE = "+14158744371. Braze subscription group e00d193a";
  const ANNOTATED_PHONE =
    "+1 415 874 4371 (Faire Twilio long code). Braze subscription group e00d193a. NAM only.";

  it.each<[string, string, string, string, number]>([
    [
      "ignores a Notion auto-linked mailto",
      "From",
      "a@faire.com",
      "[a@faire.com](mailto:a@faire.com)",
      0,
    ],
    [
      "ignores Notion brace escaping",
      "Message",
      "Get a {0} bonus",
      String.raw`Get a \{bonusAmount\} bonus`,
      0,
    ],
    [
      "ignores a curly apostrophe",
      "Subject",
      "isn\u2019t set up",
      "isn't set up",
      0,
    ],
    ["ignores whitespace", "Subject", "Payment  is   due", "Payment is due", 0],
    [
      "ignores punctuation spacing in a structural field",
      "Template / compiler",
      "X / XEmailCompiler",
      "X/ XEmailCompiler",
      0,
    ],
    [
      "ignores a placeholder's name",
      "Subject",
      "Finish setup by {0}",
      "Finish setup by {date}",
      0,
    ],
    [
      "keeps a human annotation",
      "Handler / fetcher",
      "XFetcher",
      "XFetcher (job: XJobHandler)",
      0,
    ],
    [
      "keeps an interleaved phone-number annotation",
      "From",
      PHONE,
      ANNOTATED_PHONE,
      0,
    ],
    [
      "ignores an unchanged address",
      "From",
      "hello@email3.faire.com",
      "hello@email3.faire.com",
      0,
    ],
    [
      "reports a real copy change",
      "Subject",
      "Statement is available",
      "Statement is NOW available",
      1,
    ],
    [
      "reports changed words around a placeholder",
      "Subject",
      "Last call by {0}",
      "Final reminder by {date}",
      1,
    ],
    [
      "reports a changed placeholder count",
      "Message",
      "Save {0}% and get {1}",
      String.raw`Save \{rate\}%`,
      1,
    ],
    [
      "reports a move to a short sending subdomain",
      "From",
      "hello@e.faire.com",
      "hello@email3.faire.com",
      1,
    ],
    [
      "reports a move to a longer sending subdomain",
      "From",
      "hello@email1.faire.com",
      "hello@email3.faire.com",
      1,
    ],
    [
      "reports a change of mailbox",
      "From",
      "payments@faire.com",
      "fairepay@faire.com",
      1,
    ],
  ])("%s", (_, field, code, notion, expected) => {
    const bundle = run(
      [emailRecord({ key: "K#x", fields: { [field]: code } })],
      [notionRow({ syncKey: "K#x", fields: { [field]: notion } })],
    );
    const proposals = bundle.changesets
      .flatMap((c) => c.fields)
      .filter((f) => f.field === field);
    expect(proposals).toHaveLength(expected);
  });
});

describe("Active on an existing row", () => {
  it.each<[string, InventoryRecord, boolean, boolean | undefined, string]>([
    [
      "proposes No when code says the email cannot be sent",
      emailRecord({ key: "K#x", codeActive: false }),
      true,
      false,
      "active = false",
    ],
    [
      "proposes No when the template binding is gone",
      emailRecord({
        key: "K#x",
        joins: { compiler: { value: null, strength: "unmatched" } },
      }),
      true,
      false,
      "no template() binding",
    ],
    [
      "never proposes Yes for a code comm, even against a No",
      emailRecord({ key: "K#x", codeActive: true }),
      false,
      undefined,
      "",
    ],
    [
      "stays quiet when Notion already says No",
      emailRecord({ key: "K#x", codeActive: false }),
      false,
      undefined,
      "",
    ],
    [
      "proposes Yes for a live Braze asset with recent entries",
      brazeRecord({ key: "S#email_a", recentEntries: 78 }),
      false,
      true,
      "78",
    ],
    [
      "does not propose Yes for a live-looking asset with no traffic",
      brazeRecord({ key: "S#email_a", recentEntries: 0 }),
      false,
      undefined,
      "",
    ],
    [
      "proposes No for a Braze asset never launched",
      brazeRecord({ key: "S#email_a", draft: true, recentEntries: 0 }),
      true,
      false,
      "never been launched",
    ],
    [
      "does not settle Yes from a count several messages share",
      brazeRecord({
        key: "S#email_a",
        recentEntries: 99,
        fields: { AssetMessageCount: "2" },
      }),
      false,
      undefined,
      "",
    ],
    [
      "settles Yes when the asset holds one message",
      brazeRecord({
        key: "S#email_a",
        recentEntries: 99,
        fields: { AssetMessageCount: "1" },
      }),
      false,
      true,
      "",
    ],
    [
      "does not settle Yes when Braze did not report the message count",
      brazeRecord({
        key: "S#email_a",
        recentEntries: 99,
        fields: { AssetMessageCount: null },
      }),
      false,
      undefined,
      "",
    ],
    [
      "proposes No for an archived asset whatever its sibling count",
      brazeRecord({
        key: "S#email_a",
        archived: true,
        fields: { AssetMessageCount: "3" },
      }),
      true,
      false,
      "archived",
    ],
  ])("%s", (_, record, current, expected, note) => {
    const bundle = run(
      [record],
      [notionRow({ syncKey: record.key, fields: { Active: current } })],
    );
    const active = fieldOf(bundle, "Active");
    expect(active && [active.new, active.disposition]).toEqual(
      expected === undefined ? undefined : [expected, "propose"],
    );
    expect(active?.note ?? "").toContain(note);
  });

  it("blocks the changeset when unpublished Braze edits are pending", () => {
    const bundle = run(
      [
        brazeRecord({
          key: "S#email_a",
          hasPostLaunchDraft: true,
          fields: { Subject: "Changed in the draft" },
        }),
      ],
      [
        notionRow({
          syncKey: "S#email_a",
          fields: { Subject: "Live subject" },
        }),
      ],
    );
    expect(bundle.changesets[0]?.blocked).toContain("post-launch draft");
  });
});

describe("the sibling note", () => {
  const A = "Sender#email_a";
  const B = "Sender#email_b";
  const ROW = "https://app.notion.com/p/documented-row";

  it("counts undocumented siblings on each create", () => {
    const bundle = run([brazeRecord({ key: A }), brazeRecord({ key: B })], []);
    expect(bundle.changesets.map((c) => c.blocked)).toEqual([
      "sender also delivers 1 other Braze message, none documented yet",
      "sender also delivers 1 other Braze message, none documented yet",
    ]);
  });

  it("links a documented sibling from the create, and not the other way", () => {
    const bundle = run(
      [brazeRecord({ key: A }), brazeRecord({ key: B })],
      [notionRow({ syncKey: A, url: ROW, fields: { Source: "Braze" } })],
    );
    expect(bundle.changesets.map((c) => [c.operation, c.blocked])).toEqual([
      ["update", null],
      ["create", expect.stringContaining(`[${A}](${ROW}), already documented`)],
    ]);
  });

  it("stays quiet once every message has its own keyed row", () => {
    const bundle = run(
      [brazeRecord({ key: A }), brazeRecord({ key: B })],
      [A, B].map((key) =>
        notionRow({ syncKey: key, fields: { Source: "Braze" } }),
      ),
    );
    expect(bundle.changesets.map((c) => [c.operation, c.blocked])).toEqual([
      ["update", null],
      ["update", null],
    ]);
  });

  it("never treats code-delivered variants as siblings", () => {
    const bundle = run(
      [
        emailRecord({ key: "TEMPLATE#regular" }),
        emailRecord({ key: "TEMPLATE#warning" }),
        ...[
          emailRecord({ key: "TYPE#generic" }),
          emailRecord({ key: "TYPE#insufficient_funds" }),
        ].map((record) => ({ ...record, channel: "notifications" as const })),
      ],
      [],
    );
    expect(bundle.changesets.map((c) => c.blocked)).toEqual([
      null,
      null,
      null,
      null,
    ]);
  });
});

describe("the Source column", () => {
  it.each<[string, InventoryRecord]>([
    ["Code", emailRecord({ key: "K#x" })],
    ["Braze", brazeRecord({ key: "K#x" })],
  ])("proposes %s for a row that has none", (expected, record) => {
    const bundle = run(
      [record],
      [notionRow({ syncKey: "K#x", fields: { Source: null } })],
    );
    expect(fieldOf(bundle, "Source")?.new).toBe(expected);
  });

  it("says nothing when the row already agrees", () => {
    const bundle = run(
      [emailRecord({ key: "K#x" })],
      [notionRow({ syncKey: "K#x" })],
    );
    expect(fieldOf(bundle, "Source")).toBeUndefined();
  });

  it("reports a disagreement rather than proposing a value", () => {
    const bundle = run(
      [brazeRecord({ key: "K#x" })],
      [notionRow({ syncKey: "K#x", fields: { Source: "Code" } })],
    );
    expect(bundle.changesets[0]?.blocked).toContain("Braze-delivered");
    expect(bundle.changesets[0]?.blocked).toContain("Key");
    expect(fieldOf(bundle, "Source")).toBeUndefined();
  });

  it("leaves SMS rows out of it, that database having no such column", () => {
    const bundle = run([brazeRecord({ key: "S#sms_a", channel: "sms" })], []);
    expect(fieldOf(bundle, "Source")).toBeUndefined();
  });
});

describe("rows marked Key: N/A", () => {
  it("says nothing about untracked rows, however many or however written", () => {
    const bundle = run(
      [emailRecord({ key: "REAL#x" })],
      ["N/A", "n/a", " N/A ", "N/a"].map((syncKey, i) =>
        notionRow({
          syncKey,
          url: `https://n/${i}`,
          fields: { Active: false },
        }),
      ),
    );
    expect(bundle.skipped).toEqual([]);
    expect(bundle.changesets.map((c) => c.operation)).toEqual(["create"]);
  });

  it("speaks up when an untracked row is marked Active", () => {
    const bundle = run(
      [],
      [notionRow({ syncKey: "N/A", fields: { Active: true } })],
    );
    expect(bundle.skipped).toHaveLength(1);
    expect(bundle.skipped[0]?.reason).toContain("Active is checked");
  });
});

describe("a new row", () => {
  it.each<[string, InventoryRecord]>([
    [
      "Statement",
      emailRecord({ key: "R_T_USA_2405_FAIRE_PAY_STATEMENT#statement" }),
    ],
    [
      "Statement payment reminder",
      emailRecord({ key: "R_T_USA_2405_FAIRE_PAY_STATEMENT#payment_reminder" }),
    ],
    [
      "Payment overdue",
      emailRecord({ key: "R_T_USA_2405_FAIRE_PAY_OVERDUE#payment_overdue" }),
    ],
    [
      "Eligible",
      emailRecord({ key: "R_T_USA_2405_FAIRE_PAY_ELIGIBLE#eligible" }),
    ],
    [
      "UBO KYC rejection",
      emailRecord({
        key: "R_T_USA_2608_FAIRE_PAY_UBO_KYC_REJECTION#ubo_kyc_rejection",
      }),
    ],
    [
      "Limit increased (Braze)",
      brazeRecord({
        key: "FairePayLimitIncreasedBrazeEventSender#email_ef9b53b0",
      }),
    ],
  ])("is titled %s", (expected, record) => {
    expect(createdField(record, "Email")?.new).toBe(expected);
  });

  it("asks for a Cadence rather than guessing, naming any call sites", () => {
    const bare = createdField(emailRecord({ key: "K#x" }), "Cadence");
    const scheduled = createdField(
      emailRecord({ key: "K#x", cadenceCallSites: ["backend/x/Job.kt"] }),
      "Cadence",
    );
    expect([bare?.new, bare?.disposition]).toEqual([null, "propose"]);
    expect(bare?.note).toContain("no cadence call site found");
    expect(scheduled?.note).toContain("backend/x/Job.kt");
  });

  it("hands a code comm's Active to the adjudicator with the evidence", () => {
    const bare = createdField(emailRecord({ key: "K#x" }), "Active");
    const scheduled = createdField(
      emailRecord({ key: "K#x", cadenceCallSites: ["backend/x/Job.kt"] }),
      "Active",
    );
    expect([bare?.new, bare?.disposition]).toEqual([null, "propose"]);
    expect(bare?.note).toContain("active = true in code");
    expect(bare?.note).toContain("no scheduling call site found");
    expect(bare?.note).toContain("answer either way");
    expect(scheduled?.note).toContain("1 scheduling call site");
  });

  it.each<[string, InventoryRecord, boolean | null]>([
    [
      "checks Active for recent traffic",
      brazeRecord({ key: "S#email_a", recentEntries: 88 }),
      true,
    ],
    [
      "unchecks Active on disablement evidence",
      brazeRecord({ key: "S#email_a", archived: true }),
      false,
    ],
    [
      "leaves Active open with no traffic",
      brazeRecord({ key: "S#email_a", recentEntries: 0 }),
      null,
    ],
    [
      "leaves Active open when the traffic is shared",
      brazeRecord({
        key: "S#sms_a",
        channel: "sms",
        recentEntries: 99,
        fields: { AssetMessageCount: "2" },
      }),
      null,
    ],
  ])("%s on a Braze create", (_, record, expected) => {
    expect(createdField(record, "Active")?.new).toBe(expected);
  });

  it("adds none of the three to an existing row's drift", () => {
    const bundle = run(
      [emailRecord({ key: "K#x", fields: { Subject: "New" } })],
      [notionRow({ syncKey: "K#x", fields: { Subject: "Old" } })],
    );
    expect(bundle.changesets[0]?.fields.map((f) => f.field)).toEqual([
      "Subject",
    ]);
  });
});

describe("cadence tripwire", () => {
  const callSite = "backend/x/FairePayQueries.kt";
  const cadenceWhen = (cadence: CadenceChanges) =>
    run(
      [emailRecord({ key: "K#x", cadenceCallSites: [callSite] })],
      [
        notionRow({
          syncKey: "K#x",
          fields: { Cadence: "Day 3, then weekly" },
        }),
      ],
      cadence,
    );

  it("flags the row against the Hub's Cadence, without proposing replacement text", () => {
    const cadence = fieldOf(
      cadenceWhen({ since: BASELINE, paths: [callSite] }),
      "Cadence",
    );
    expect([
      cadence?.old,
      cadence?.new,
      cadence?.disposition,
      cadence?.note,
    ]).toEqual([
      "Day 3, then weekly",
      null,
      "propose",
      `changed since backend ${BASELINE}`,
    ]);
  });

  it("stays quiet when no cadence call site changed", () => {
    const bundle = cadenceWhen({
      since: BASELINE,
      paths: ["backend/some/other/File.kt"],
    });
    expect([bundle.changesets, bundle.cadenceOff]).toEqual([[], null]);
  });

  it("reports that it is off rather than passing as quiet", () => {
    const bundle = cadenceWhen({ off: "no previous run to compare against" });
    expect(bundle.changesets).toEqual([]);
    expect(bundle.cadenceOff).toBe("no previous run to compare against");
  });
});

it("carries the source SHAs and the extraction assertions through", () => {
  const bundle = reconcile({
    inventory: inventoryOf(
      [],
      [{ name: "templateBindings", expectedAtLeast: 14, actual: 0, ok: false }],
    ),
    rows: [],
    sourceShas: { backend: "abc123def456" },
  });
  expect(bundle.sourceShas).toEqual({ backend: "abc123def456" });
  expect(bundle.assertions[0]?.ok).toBe(false);
});
