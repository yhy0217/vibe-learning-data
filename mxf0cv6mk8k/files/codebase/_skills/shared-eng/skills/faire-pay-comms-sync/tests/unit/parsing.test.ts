import { describe, expect, it } from "vitest";

import {
  parseBrazeEventBindings,
  parseBrazePropertyField,
  parseClassDeclarationLine,
  parseEmailContacts,
  parseEnumEntries,
  parseStringKeys,
  parseTemplateBindings,
} from "../../lib/kotlin.ts";
import {
  applyPlaceholderNames,
  placeholderNameFor,
  samePlaceholderShape,
} from "../../lib/placeholders.ts";
import {
  brazeVariant,
  camelToSnake,
  compositeKey,
  resolveJoin,
  stripAffixes,
  variantFromStringKey,
} from "../../lib/naming.ts";

describe("parseEnumEntries", () => {
  const source = [
    "enum class EmailTemplate(",
    "    R_T_USA_2405_FAIRE_PAY_STATEMENT(",
    "        template = ProtoEmailTemplate.R_T_USA_2405_FAIRE_PAY_STATEMENT,",
    "        from = FAIRE_PAY,",
    "        promotional = false,",
    "    ),",
    '    @Deprecated("Not used once fallback instruments are enforced")',
    "    R_T_USA_2505_FAIRE_PAY_SETUP_REMINDER(",
    "        template = ProtoEmailTemplate.R_T_USA_2505_FAIRE_PAY_SETUP_REMINDER,",
    "        from = FAIRE_PAY,",
    "        active = false,",
    "    ),",
    "}",
  ].join("\n");

  it("reads each entry's parameters with their line numbers", () => {
    const entries = parseEnumEntries(source);

    expect(entries.map((e) => e.name)).toEqual([
      "R_T_USA_2405_FAIRE_PAY_STATEMENT",
      "R_T_USA_2505_FAIRE_PAY_SETUP_REMINDER",
    ]);
    expect(entries[0]?.params["from"]?.value).toBe("FAIRE_PAY");
    expect(entries[0]?.params["from"]?.line).toBe(4);
  });

  it("distinguishes an omitted active from an explicit false, and reads @Deprecated", () => {
    const [statement, reminder] = parseEnumEntries(source);

    expect(statement?.params["active"]).toBeUndefined();
    expect(reminder?.params["active"]?.value).toBe("false");
    expect([statement?.deprecated, reminder?.deprecated]).toEqual([
      false,
      true,
    ]);
  });
});

describe("parseTemplateBindings", () => {
  it("reads bindings written on one line and wrapped across two", () => {
    const source = [
      "override fun bindEmailCompilers() {",
      "    template(EmailTemplate.R_T_USA_2405_FAIRE_PAY_STATEMENT).to<FairePayStatementEmailCompiler>()",
      "    template(EmailTemplate.R_T_USA_2602_FAIRE_PAY_FALLBACK_INSTRUMENT_CHARGED_NOTICE)",
      "        .to<FairePayInformFallbackInstrumentChargedEmailCompiler>()",
      "}",
    ].join("\n");

    const bindings = parseTemplateBindings(source, "backend/Module.kt");

    expect(bindings.get("R_T_USA_2405_FAIRE_PAY_STATEMENT")?.compiler).toBe(
      "FairePayStatementEmailCompiler",
    );
    expect(
      bindings.get("R_T_USA_2602_FAIRE_PAY_FALLBACK_INSTRUMENT_CHARGED_NOTICE")
        ?.compiler,
    ).toBe("FairePayInformFallbackInstrumentChargedEmailCompiler");
  });
});

describe("parseStringKeys", () => {
  it("finds keys whether the call is inline, wrapped, or a StringProperties", () => {
    const source = [
      "class C {",
      '    fun a() = builder.subject(stringTranslator.get("emails.faire_pay.payment_failed.subject"))',
      "    fun b() = builder.subject(",
      "        stringTranslator.get(",
      '            "emails.faire_pay.ubo_limit_increase.subject",',
      "        ),",
      "    )",
      '    val c = StringProperties(stringKey = "retailer_user_notification.faire_pay_defaulted.text")',
      "}",
    ].join("\n");

    expect(parseStringKeys(source, "backend/C.kt").map((k) => k.key)).toEqual([
      "emails.faire_pay.payment_failed.subject",
      "emails.faire_pay.ubo_limit_increase.subject",
      "retailer_user_notification.faire_pay_defaulted.text",
    ]);
  });

  it("captures call-site arguments, treating a nested call as one argument", () => {
    const source = [
      "class C {",
      "    fun a() = stringTranslator.get(",
      '        "emails.faire_pay.statement_payment_reminder.subject",',
      "        dateFormatter.format(paymentDueAtInRetailerTimeZone, SHORT_DATE),",
      "    )",
      "    fun b() = stringTranslator.get(",
      '        "emails.faire_pay.finish_setup_reminder.regular_variant.subject",',
      "        fetchedData.formattedFinishSetupByDate,",
      "    )",
      '    fun c() = stringTranslator.get("emails.faire_pay.statement.subject")',
      "}",
    ].join("\n");

    const refs = parseStringKeys(source, "backend/C.kt");
    const byKey = new Map(refs.map((r) => [r.key, r.args]));

    expect(
      byKey.get("emails.faire_pay.statement_payment_reminder.subject"),
    ).toEqual([
      "dateFormatter.format(paymentDueAtInRetailerTimeZone, SHORT_DATE)",
    ]);
    expect(
      byKey.get(
        "emails.faire_pay.finish_setup_reminder.regular_variant.subject",
      ),
    ).toEqual(["fetchedData.formattedFinishSetupByDate"]);
    expect(byKey.get("emails.faire_pay.statement.subject")).toEqual([]);
  });
});

describe("parseClassDeclarationLine", () => {
  it("finds the declaration rather than defaulting to line 1", () => {
    const source = [
      "package com.faire.retailers.notifications.data",
      "",
      "import jakarta.inject.Singleton",
      "",
      "@Singleton",
      "internal class FairePayDefaultedNotificationDataFetcher @Inject constructor(",
      ") : RetailerUserNotificationDataFetcher {",
      "}",
    ].join("\n");

    expect(
      parseClassDeclarationLine(
        source,
        "FairePayDefaultedNotificationDataFetcher",
      ),
    ).toBe(6);
  });

  it("returns null rather than a wrong line when the class is absent", () => {
    expect(
      parseClassDeclarationLine("package com.faire", "Missing"),
    ).toBeNull();
  });
});

describe("placeholder names", () => {
  it("derives a readable name from an argument expression", () => {
    expect(placeholderNameFor("fetchedData.formattedFinishSetupByDate")).toBe(
      "finishSetupByDate",
    );
    expect(
      placeholderNameFor(
        "dateFormatter.format(paymentDueAtInRetailerTimeZone, SHORT_DATE)",
      ),
    ).toBe("paymentDueAtInRetailerTimeZone");
  });

  it("returns null when the expression is all plumbing", () => {
    expect(placeholderNameFor("SHORT_DATE")).toBeNull();
    expect(placeholderNameFor("fetchedData")).toBeNull();
  });

  it("substitutes derived names and leaves unnamed indices positional", () => {
    expect(
      applyPlaceholderNames("Due {0} for {1}", ["paymentDueAt", null]),
    ).toBe("Due {paymentDueAt} for {1}");
  });

  it("collapses placeholders for comparison while preserving count", () => {
    expect(samePlaceholderShape("Pay by {0}", "Pay by {date}")).toBe(true);
    expect(samePlaceholderShape("Pay by {0}", "Pay by {0} for {1}")).toBe(
      false,
    );
    expect(samePlaceholderShape("Pay by {0}", "Pay now")).toBe(false);
  });
});

describe("parseBrazeEventBindings", () => {
  const source = [
    "internal class BackendFairePayModule : FaireModule() {",
    "    install(",
    "        BrazeEventConfiguration",
    "            .builder<FairePayThreeDayRecoveryEventParameters>()",
    "            .eventName(BrazeEventName.FAIRE_PAY_THREE_DAY_RECOVERY)",
    "            .senderClass<FairePayThreeDayRecoveryBrazeEventSender>()",
    "            .buildModule(),",
    "    )",
    "}",
  ].join("\n");

  it("links event name and sender across the wrapped chain", () => {
    const bindings = parseBrazeEventBindings(source, "backend/Module.kt");

    expect(bindings).toHaveLength(1);
    expect(bindings[0]?.eventName).toBe("FAIRE_PAY_THREE_DAY_RECOVERY");
    expect(bindings[0]?.senderClass).toBe(
      "FairePayThreeDayRecoveryBrazeEventSender",
    );
    expect(bindings[0]?.citation.line).toBe(3);
  });
});

describe("parseBrazePropertyField", () => {
  it("reads the BrazeEventProperties field the sender populates", () => {
    const source = [
      "return BrazeCompilationResult.Success(",
      "    BrazeEventProperties(",
      "        fairePayThreeDayRecoveryData = BrazeEventProperties.FairePayThreeDayRecoveryData(",
      "            retailerToken = eventParameters.retailerToken,",
      "        ),",
      "    ),",
      ")",
    ].join("\n");

    expect(parseBrazePropertyField(source)).toBe(
      "fairePayThreeDayRecoveryData",
    );
  });

  it("returns null rather than guessing when there is no properties call", () => {
    expect(
      parseBrazePropertyField('return BrazeCompilationResult.Skip("x")'),
    ).toBeNull();
  });
});

describe("parseEmailContacts", () => {
  it("resolves the contact symbol to an address", () => {
    const source = [
      "object EmailContacts {",
      '    val FAIRE_PAY = create(name = "Faire", email = "fairepay@faire.com")',
      "}",
    ].join("\n");

    const contacts = parseEmailContacts(source, "backend/EmailContacts.kt");

    expect(contacts.get("FAIRE_PAY")?.email).toBe("fairepay@faire.com");
    expect(contacts.get("FAIRE_PAY")?.citation.line).toBe(2);
  });
});

describe("naming", () => {
  it("builds a composite key only when there is a variant", () => {
    expect(compositeKey("FAIRE_PAY_PAYMENT_FAILED", "insufficient_funds")).toBe(
      "FAIRE_PAY_PAYMENT_FAILED#insufficient_funds",
    );
    expect(compositeKey("FAIRE_PAY_DEFAULTED", null)).toBe(
      "FAIRE_PAY_DEFAULTED",
    );
  });

  it.each([
    [
      "strips the entity echo",
      "retailer_user_notification.faire_pay_payment_failed_insufficient_funds.text",
      "FAIRE_PAY_PAYMENT_FAILED",
      "insufficient_funds",
    ],
    [
      "joins nested key segments",
      "retailer_user_notification.faire_pay_finish_setup_reminder_post_trial_period.intro_offer.text",
      "FAIRE_PAY_FINISH_SETUP_REMINDER",
      "post_trial_period_intro_offer",
    ],
    [
      "strips an email entity's echo",
      "emails.faire_pay.statement_payment_reminder.subject",
      "R_T_USA_2405_FAIRE_PAY_STATEMENT",
      "payment_reminder",
    ],
    [
      "keeps the entity tail when stripping would leave nothing",
      "retailer_user_notification.faire_pay_defaulted.text",
      "FAIRE_PAY_DEFAULTED",
      "defaulted",
    ],
    [
      "keeps an email entity's tail too",
      "emails.faire_pay.statement.subject",
      "R_T_USA_2405_FAIRE_PAY_STATEMENT",
      "statement",
    ],
    [
      "leaves a key that does not echo the entity alone",
      "emails.faire_pay.inform_alternate_instrument_charged.subject",
      "R_T_USA_2602_FAIRE_PAY_FALLBACK_INSTRUMENT_CHARGED_NOTICE",
      "inform_alternate_instrument_charged",
    ],
    [
      "drops the product name only notification keys carry",
      "retailer_user_notification.faire_pay_statement_payment_reminder_with_date.text",
      "FAIRE_PAY_STATEMENT_PAYMENT_REMINDER",
      "with_date",
    ],
    [
      "drops it before stripping the echo",
      "retailer_user_notification.faire_pay_limit_reached_pre_enrolled.text",
      "FAIRE_PAY_LIMIT_REACHED",
      "pre_enrolled",
    ],
  ])("variantFromStringKey %s", (_, key, entity, expected) => {
    const namespace = key.startsWith("emails.")
      ? "emails.faire_pay."
      : "retailer_user_notification.";
    expect(variantFromStringKey(key, namespace, entity)).toBe(expected);
  });

  it("builds a Braze variant from channel and message id", () => {
    expect(brazeVariant("email", "6312ed0d-1d3a-44f0-b921-63d6a2db6d51")).toBe(
      "email_6312ed0d",
    );
    expect(brazeVariant("sms", "c5013011-d13a-4fe2-9dfd-d9baa3c84f49")).toBe(
      "sms_c5013011",
    );
  });

  it("strips class affixes and converts to snake_case", () => {
    expect(
      camelToSnake(
        stripAffixes(
          "FairePayStatementPaymentReminderBrazeEventSender",
          [],
          ["BrazeEventSender"],
        ),
      ),
    ).toBe("faire_pay_statement_payment_reminder");
  });

  it("reports how a join was made rather than hiding it", () => {
    const pool = [
      { name: "ubo_limit_increase" },
      { name: "inform_fallback_instrument_charged" },
    ];

    expect(
      resolveJoin(pool, (c) => c.name, "UboLimitIncrease").join.strength,
    ).toBe("exact");
    expect(
      resolveJoin(pool, (c) => c.name, "fallback_instrument_charged").join
        .strength,
    ).toBe("fuzzy");
    expect(
      resolveJoin(pool, (c) => c.name, "nothing_like_this").join.strength,
    ).toBe("unmatched");
  });

  it("rejects a bare prefix rather than binding to it", () => {
    const pool = [{ name: "statement" }, { name: "statement_reminder" }];
    const resolved = resolveJoin(pool, (c) => c.name, "statement_payment");

    expect(resolved.match).toBeNull();
    expect(resolved.join.strength).toBe("unmatched");
  });

  it("still accepts a substantial abbreviation", () => {
    const pool = [{ name: "inform_fallback_instrument_charged" }];
    const resolved = resolveJoin(
      pool,
      (c) => c.name,
      "fallback_instrument_charged",
    );

    expect(resolved.match?.name).toBe("inform_fallback_instrument_charged");
    expect(resolved.join.strength).toBe("fuzzy");
  });

  it("refuses to pick when two candidates both plausibly contain the target", () => {
    const pool = [
      { name: "faire_pay_statement_available" },
      { name: "faire_pay_statement_available_manual" },
    ];
    const resolved = resolveJoin(
      pool,
      (c) => c.name,
      "faire_pay_statement_available_manual_pay",
    );

    expect(resolved.match).toBeNull();
    expect(resolved.join.note).toContain("ambiguous");
  });
});

describe("StringProperties arguments", () => {
  const source = `
internal class FairePayEligibleNotificationDataFetcher @Inject constructor() {
    override fun getNotificationData(info: SupportedInfoForNotification): RetailerUserNotificationData {
        val message = StringProperties(
            stringKey = "retailer_user_notification.faire_pay_eligible.text",
            arguments = listOf(
                moneyFormatter.format(bonusAmount, LOCALE),
                fairePayRewardBps,
            ),
        )
        return RetailerUserNotificationData(message = message)
    }
}
`;

  it("reads arguments from the sibling listOf and names them", () => {
    const [reference] = parseStringKeys(source, "x.kt");
    expect(reference?.key).toBe(
      "retailer_user_notification.faire_pay_eligible.text",
    );
    expect(reference?.args.map((arg) => placeholderNameFor(arg))).toEqual([
      "bonusAmount",
      "fairePayRewardBps",
    ]);
  });

  it("does not attach an unrelated listOf further down the file", () => {
    const [reference] = parseStringKeys(
      `val m = StringProperties(stringKey = "a.b.text")
       val unrelated = listOf(somethingElse, andAnother)`,
      "x.kt",
    );
    expect(reference?.args).toEqual([]);
  });
});
