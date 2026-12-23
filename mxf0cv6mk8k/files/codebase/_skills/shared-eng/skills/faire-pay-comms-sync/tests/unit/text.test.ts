import { describe, expect, it } from "vitest";

import {
  comparable,
  emailAddressIn,
  escapeNotionMarkdown,
  escapeNotionProse,
  foldTypography,
  fromNotionMarkdown,
  fromProperties,
  looksLikeLiquid,
  reduceLiquid,
} from "../../lib/text.ts";

describe("fromNotionMarkdown", () => {
  it.each([
    [
      "unwraps an auto-linked mailto",
      "[fairepay@faire.com](mailto:fairepay@faire.com)",
      "fairepay@faire.com",
    ],
    [
      "unwraps a self-referential URL link",
      "[https://www.faire.com/faire-pay](https://www.faire.com/faire-pay)",
      "https://www.faire.com/faire-pay",
    ],
    [
      "keeps a link whose label differs from its target",
      "[Review and apply](https://app.notion.com/p/abc)",
      "[Review and apply](https://app.notion.com/p/abc)",
    ],
    [
      "unescapes braces",
      String.raw`Get a \{bonusAmount\} intro bonus`,
      "Get a {bonusAmount} intro bonus",
    ],
    [
      "unescapes a dollar sign",
      String.raw`get \$\{intro_credit_amount\} in credit`,
      "get ${intro_credit_amount} in credit",
    ],
    [
      "converts <br> to a newline and strips emphasis",
      "**With intro credit**: copy<br>Text STOP to opt out.",
      "With intro credit: copy\nText STOP to opt out.",
    ],
  ])("%s", (_, input, expected) => {
    expect(fromNotionMarkdown(input)).toBe(expected);
  });
});

describe("comparison", () => {
  it("unescapes the MessageFormat doubled apostrophe when a file is loaded", () => {
    expect(fromProperties("You''re eligible")).toBe("You're eligible");
  });

  it("folds the curly apostrophe the two sources disagree about", () => {
    expect(foldTypography("account isn\u2019t setup")).toBe(
      "account isn't setup",
    );
  });

  it.each([
    [
      "a curly apostrophe",
      "isn't setup for payments",
      "isn\u2019t setup for payments",
    ],
    [
      "a Notion-escaped dollar",
      String.raw`get \${credit_amount} in credit.`,
      "get ${credit_amount} in credit.",
    ],
  ])("makes %s compare equal", (_, notion, code) => {
    expect(comparable(notion)).toBe(comparable(code));
  });

  it("still distinguishes a genuine copy change", () => {
    expect(comparable("Your statement is NOW available")).not.toBe(
      comparable("Your statement is available"),
    );
  });
});

describe("reduceLiquid", () => {
  it("reduces an assign-then-interpolate body to readable copy", () => {
    const body = [
      "{% assign due_date = {{canvas_entry_properties.${faire_pay_statement_payment_reminder_event_data}.formatted_due_date}} %}",
      "Reminder: your Faire Pay statement is due by {{due_date}}.",
      "Text STOP to opt out.",
    ].join("\n");
    expect(reduceLiquid(body)).toBe(
      "Reminder: your Faire Pay statement is due by {due_date}.\nText STOP to opt out.",
    );
  });

  it("unwraps Liquid surviving inside Connected Content sheet copy", () => {
    expect(
      reduceLiquid("Your balance is {{days_past_due}} days past due"),
    ).toBe("Your balance is {days_past_due} days past due");
  });

  it.each([
    [
      "a conditional, which would flatten to nonsense",
      "{% if fname and fname.size < 45 %}{{ fname }}, your{% else %}Your{% endif %} Faire Pay statement is available.",
    ],
    [
      "a content block, whose expansion is not visible",
      "{% assign total = {{canvas_entry_properties.${x}.amount_cents}} | plus: 0 %}\n{{content_blocks.${localized_currency_number}}}",
    ],
    [
      "a capture block",
      "{% capture n %}{{ total_offer_cents | divided_by: 100.0 | round}}{% endcapture %}\nSave with Faire Pay",
    ],
  ])("refuses %s", (_, body) => {
    expect(reduceLiquid(body)).toBeNull();
  });

  it("leaves plain copy alone", () => {
    expect(looksLikeLiquid("Save 3% every checkout with Faire Pay")).toBe(
      false,
    );
  });
});

describe("emailAddressIn", () => {
  it.each([
    ["Faire <hello@email3.faire.com>", "hello@email3.faire.com"],
    ["Faire <hello@e.faire.com>", "hello@e.faire.com"],
    ["fairepay@faire.com", "fairepay@faire.com"],
    ["+14158744371. Braze subscription group e00d193a", null],
  ])("reads %s as %s", (sender, expected) => {
    expect(emailAddressIn(sender)).toBe(expected);
  });
});

describe("escaping on the way into Notion", () => {
  it("escapes every character the spec reserves", () => {
    for (const ch of "\\*~`$[]<>{}|^") {
      expect(escapeNotionMarkdown(`a${ch}b`)).toBe(`a\\${ch}b`);
    }
  });

  it("round-trips through the reader", () => {
    const original = "get ${amount} | a `tick` <tag> ~strike~ ^caret^";
    expect(fromNotionMarkdown(escapeNotionMarkdown(original))).toBe(original);
  });

  it.each([
    [
      "sender also delivers [K#x](https://app.notion.com/p/abc), already documented",
      "sender also delivers [K#x](https://app.notion.com/p/abc), already documented",
    ],
    ["a ` [x](y) b `", "a \\` [x](y) b \\`"],
    ["cost ~ $5", "cost \\~ \\$5"],
  ])("escapes prose around its links: %s", (prose, expected) => {
    expect(escapeNotionProse(prose)).toBe(expected);
  });
});
