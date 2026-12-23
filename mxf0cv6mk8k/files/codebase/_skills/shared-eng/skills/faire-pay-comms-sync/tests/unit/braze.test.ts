import { describe, expect, it } from "vitest";

import { assetMessageCount, resolveCopy } from "../../lib/inventory.ts";

const SHEET = {
  spreadsheetId: "sheet",
  tabName: "Day 3 Reminder",
  strings: { "0": "Your payment is due", "2": "Pay now to keep your terms" },
  copyTypes: { "0": "Subject Line", "2": "Body" },
  unresolved: null,
};

const PREAMBLE = `{% assign tab_name = "Day 3 Reminder" %}{{content_blocks.\${localized_connected_content}}}`;

describe("resolveCopy", () => {
  it.each<[string, string, string | null]>([
    [
      "reads the index the field names",
      `${PREAMBLE}{{loc_string[0]}}`,
      "Your payment is due",
    ],
    [
      "reads a body at a later index",
      `${PREAMBLE}{{loc_string[2]}}`,
      "Pay now to keep your terms",
    ],
    [
      "joins every index the field names, in order",
      `${PREAMBLE}{{loc_string[2]}} {{loc_string[0]}}`,
      "Pay now to keep your terms\nYour payment is due",
    ],
    [
      "keeps static copy beside a sheet",
      "Welcome to Faire Pay",
      "Welcome to Faire Pay",
    ],
    [
      "finds the subject row by type when a content block hides the index",
      PREAMBLE,
      "Your payment is due",
    ],
  ])("%s", (_, raw, expected) => {
    expect(resolveCopy(SHEET, raw, "emails")).toEqual({
      value: expected,
      unresolved: null,
      irreducible: null,
    });
  });

  it("takes an SMS tab's only row when the body names no index", () => {
    const sheet = { ...SHEET, strings: { "0": "Pay today" }, copyTypes: {} };
    expect(resolveCopy(sheet, PREAMBLE, "sms").value).toBe("Pay today");
  });

  it.each<[string, Parameters<typeof resolveCopy>[0], string, string]>([
    [
      "an unreadable sheet",
      { ...SHEET, strings: {}, unresolved: "403 from Sheets" },
      `${PREAMBLE}{{loc_string[2]}}`,
      "403 from Sheets",
    ],
    [
      "an index missing from the tab",
      { ...SHEET, strings: { "0": "x" } },
      `${PREAMBLE}{{loc_string[2]}}`,
      'loc_string[2] not in tab "Day 3 Reminder"',
    ],
    [
      "placeholders with no sheet read",
      null,
      `${PREAMBLE}{{loc_string[2]}}`,
      "no Connected Content was read",
    ],
    [
      "a hidden index with no subject row to fall back on",
      { ...SHEET, copyTypes: {} },
      PREAMBLE,
      "no single subject row",
    ],
  ])("reports %s instead of returning no copy", (_, cc, raw, reason) => {
    const copy = resolveCopy(cc, raw, "emails");
    expect(copy.value).toBeNull();
    expect(copy.unresolved).toContain(reason);
  });

  it("marks Liquid with no sheet behind it as irreducible, not unresolved", () => {
    const copy = resolveCopy(null, PREAMBLE, "emails");
    expect(copy).toEqual({
      value: null,
      unresolved: null,
      irreducible: expect.stringContaining("does not reduce"),
    });
  });
});

describe("assetMessageCount", () => {
  it.each<[number | null, number, string | null]>([
    [3, 1, "3"],
    [1, 1, "1"],
    [1, 2, "2"],
    [null, 1, null],
  ])("Braze says %s, braze.json holds %s", (reported, extracted, expected) => {
    expect(assetMessageCount(reported, extracted)).toBe(expected);
  });
});
