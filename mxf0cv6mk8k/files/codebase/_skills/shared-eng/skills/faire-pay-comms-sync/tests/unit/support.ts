import type {
  Assertion,
  CadenceChanges,
  Citation,
  FieldValue,
  Inventory,
  InventoryRecord,
  Join,
  NotionRow,
} from "../../lib/types.ts";

export type { InventoryRecord, NotionRow } from "../../lib/types.ts";

const CITATION: Citation = {
  path: "backend/core/core-email/core-email-api/src/main/kotlin/com/faire/email/EmailTemplate.kt",
  line: 2224,
};

const cited = (value: string | boolean | null): FieldValue => ({
  value,
  citation: CITATION,
});

export const emailRecord = (overrides: {
  key: string;
  fields?: Record<string, string | boolean | null>;
  codeActive?: boolean;
  cadenceCallSites?: readonly string[];
  joins?: Record<string, Join>;
}): InventoryRecord => {
  const [entity, variant] = overrides.key.split("#");
  return {
    key: overrides.key,
    channel: "emails",
    source: "code",
    entity: entity ?? overrides.key,
    variant: variant ?? null,
    fields: {
      Subject: cited("A subject"),
      From: cited("fairepay@faire.com"),
      Source: cited("Code"),
      "Template / compiler": cited(`${entity} / SomeEmailCompiler`),
      CodeActive: cited(overrides.codeActive ?? true),
      Deprecated: cited(false),
      ...Object.fromEntries(
        Object.entries(overrides.fields ?? {}).map(([key, value]) => [
          key,
          cited(value),
        ]),
      ),
    },
    cadenceCallSites: (overrides.cadenceCallSites ?? []).map((path) => ({
      path,
      line: 1,
    })),
    joins: overrides.joins ?? {
      compiler: { value: "SomeEmailCompiler", strength: "exact" },
    },
  };
};

/** A Braze-delivered record, keyed on the sender rather than an enum. */
export const brazeRecord = (overrides: {
  key: string;
  channel?: "emails" | "sms";
  enabled?: boolean;
  archived?: boolean;
  draft?: boolean;
  hasPostLaunchDraft?: boolean;
  reachable?: boolean;
  recentEntries?: number | null;
  fields?: Record<string, string | boolean | null>;
  joins?: Record<string, Join>;
}): InventoryRecord => {
  const [entity, variant] = overrides.key.split("#");
  return {
    key: overrides.key,
    channel: overrides.channel ?? "emails",
    source: "braze",
    entity: entity ?? overrides.key,
    variant: variant ?? null,
    fields: {
      Subject: cited("A Braze subject"),
      From: cited("hello@email3.faire.com"),
      ...((overrides.channel ?? "emails") === "emails"
        ? { Source: cited("Braze") }
        : {}),
      "Template / compiler": cited(`Backend: ${entity}`),
      AssetEnabled: cited(overrides.enabled ?? true),
      AssetArchived: cited(overrides.archived ?? false),
      AssetDraft: cited(overrides.draft ?? false),
      AssetHasPostLaunchDraft: cited(overrides.hasPostLaunchDraft ?? false),
      StepReachable: cited(overrides.reachable ?? true),
      RecentEntries: cited(
        overrides.recentEntries === null ||
          overrides.recentEntries === undefined
          ? null
          : String(overrides.recentEntries),
      ),
      AssetMessageCount: cited("1"),
      ...Object.fromEntries(
        Object.entries(overrides.fields ?? {}).map(([key, value]) => [
          key,
          cited(value),
        ]),
      ),
    },
    cadenceCallSites: [],
    joins: overrides.joins ?? {
      sender: { value: entity ?? "", strength: "exact" },
    },
  };
};

export const notionRow = (overrides: {
  syncKey: string | null;
  url?: string;
  channel?: "emails" | "notifications" | "sms";
  fields?: Record<string, string | boolean | null>;
}): NotionRow => ({
  url: overrides.url ?? "https://app.notion.com/row",
  channel: overrides.channel ?? "emails",
  syncKey: overrides.syncKey,
  fields: {
    Subject: "A subject",
    From: "fairepay@faire.com",
    "Template / compiler": `${overrides.syncKey?.split("#")[0] ?? ""} / SomeEmailCompiler`,
    Active: true,
    Cadence: "Some cadence",
    // Every email row in the Hub carries this; only that database has it.
    ...((overrides.channel ?? "emails") === "emails" ? { Source: "Code" } : {}),
    ...overrides.fields,
  },
});

export const inventoryOf = (
  records: readonly InventoryRecord[],
  assertions: readonly Assertion[] = [],
  cadence: CadenceChanges = { off: "no previous run to compare against" },
): Inventory => ({
  generatedAt: "2026-08-25T00:00:00.000Z",
  sources: { backend: "/repos/backend", frontend: "/repos/frontend" },
  records,
  brazeSenders: [],
  cadence,
  assertions,
});
