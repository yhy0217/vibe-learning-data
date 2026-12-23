import { execFileSync } from "node:child_process";
import { existsSync, readdirSync, readFileSync, statSync } from "node:fs";
import { basename, join } from "node:path";

import { ASSERTIONS, BACKEND, FRONTEND, NOTION } from "./config.ts";
import {
  parseBrazeEventBindings,
  parseBrazePropertyField,
  parseClassDeclarationLine,
  parseEmailContacts,
  parseEnumEntries,
  parseStringKeys,
  parseTemplateBindings,
  type BrazeEventBinding,
  type StringKeyReference,
} from "./kotlin.ts";
import {
  brazeTokenForSender,
  brazeVariant,
  camelToSnake,
  compositeKey,
  entityTail,
  normalize,
  resolveJoin,
  stripAffixes,
  variantFromStringKey,
} from "./naming.ts";
import { applyPlaceholderNames, placeholderNameFor } from "./placeholders.ts";
import { loadStringTable, type StringTable } from "./strings.ts";
import { emailAddressIn, looksLikeLiquid, reduceLiquid } from "./text.ts";
import type {
  Assertion,
  BrazeMessage,
  CadenceChanges,
  Channel,
  Citation,
  FieldValue,
  Inventory,
  InventoryRecord,
  Join,
} from "./types.ts";

interface Repos {
  readonly backend: string;
  readonly frontend: string;
}

const FAIRE_PAY_CONTACT = "FAIRE_PAY";
const EMAIL_NAMESPACE = "emails.faire_pay.";
const NOTIFICATION_NAMESPACE = "retailer_user_notification.";

export const buildInventory = (
  repos: Repos,
  braze: readonly BrazeMessage[],
  cadenceSince: string | undefined,
): Inventory => {
  const strings = loadStringTable(
    BACKEND.stringFiles.map((path) => ({
      absolutePath: required(repos.backend, path),
      citationPath: `backend/${path}`,
    })),
  );

  const contacts = parseEmailContacts(
    read(repos.backend, BACKEND.emailContacts),
    `backend/${BACKEND.emailContacts}`,
  );
  const cadenceFiles = collectCadenceFiles(repos.backend);
  const compilers = walkKotlin(repos.backend, BACKEND.emailCompilerDir);
  const fetchers = walkKotlin(repos.backend, BACKEND.notificationFetcherDir);
  const frontendTemplates = collectFrontendTemplates(repos.frontend);
  const bindings = collectBrazeEventBindings(repos.backend);
  const senders = collectBrazeSenders(repos.backend, bindings);

  const templateBindings = parseTemplateBindings(
    read(repos.backend, BACKEND.fairePayModule),
    `backend/${BACKEND.fairePayModule}`,
  );

  const emailRecords = buildEmailRecords({
    repos,
    strings,
    contacts,
    bindings: templateBindings,
    compilers,
    frontendTemplates,
    cadenceFiles,
  });
  const notificationRecords = buildNotificationRecords({
    repos,
    strings,
    fetchers,
    cadenceFiles,
  });
  const brazeRecords = buildBrazeRecords({ senders, braze, cadenceFiles });

  const assertions: Assertion[] = [
    assert(
      "templateBindings",
      ASSERTIONS.templateBindings,
      templateBindings.size,
    ),
    assert(
      "emailCompilers",
      ASSERTIONS.emailCompilers,
      compilers.filter(isFairePayFile).length,
    ),
    assert(
      "notificationFetchers",
      ASSERTIONS.notificationFetchers,
      fetchers.filter(isFairePayFile).length,
    ),
    assert(
      "brazeEventBindings",
      ASSERTIONS.brazeEventBindings,
      bindings.length,
    ),
    assert(
      "frontendTemplates",
      ASSERTIONS.frontendTemplates,
      frontendTemplates.length,
    ),
    assert(
      "emailRecords",
      ASSERTIONS.emailEnumEntries,
      distinctEntities(emailRecords),
    ),
    assert(
      "notificationRecords",
      ASSERTIONS.notificationTypes,
      distinctEntities(notificationRecords),
    ),
  ];

  return {
    generatedAt: new Date().toISOString(),
    sources: {
      backend: repos.backend,
      frontend: repos.frontend,
      stringKeys: String(strings.size),
      duplicateStringKeys: strings.duplicates.join(",") || "none",
      brazeMessages: String(braze.length),
    },
    records: [...emailRecords, ...notificationRecords, ...brazeRecords],
    brazeSenders: senders.map((sender) => ({
      senderClass: sender.binding.senderClass,
      eventName: sender.binding.eventName,
      tokens: [
        ...new Set(
          [
            sender.token,
            brazeTokenForSender(sender.binding.senderClass),
          ].filter((token): token is string => token !== null),
        ),
      ],
    })),
    cadence: cadenceChangesSince(repos.backend, cadenceSince),
    assertions,
  };
};

const buildEmailRecords = (ctx: {
  repos: Repos;
  strings: StringTable;
  contacts: Map<string, { email: string; citation: Citation }>;
  bindings: Map<string, { compiler: string; citation: Citation }>;
  compilers: readonly SourceFile[];
  frontendTemplates: readonly FrontendTemplate[];
  cadenceFiles: readonly SourceFile[];
}): InventoryRecord[] => {
  const templatePath = `backend/${BACKEND.emailTemplate}`;
  const entries = parseEnumEntries(
    read(ctx.repos.backend, BACKEND.emailTemplate),
  ).filter(
    (entry) =>
      entry.name.includes("FAIRE_PAY") ||
      entry.params["from"]?.value === FAIRE_PAY_CONTACT,
  );

  const records: InventoryRecord[] = [];

  for (const entry of entries) {
    const binding = ctx.bindings.get(entry.name);
    const compilerFile =
      binding === undefined
        ? null
        : (ctx.compilers.find(
            (f) => basename(f.path, ".kt") === binding.compiler,
          ) ?? null);

    const concept =
      binding === undefined
        ? entry.name
        : stripAffixes(binding.compiler, ["FairePay"], ["EmailCompiler"]);

    const subjectKeys =
      compilerFile === null
        ? []
        : parseStringKeys(
            compilerFile.source,
            compilerFile.citationPath,
          ).filter((k) => k.key.includes(".subject"));

    const fromContact = entry.params["from"]?.value ?? null;
    const contact =
      fromContact === null ? undefined : ctx.contacts.get(fromContact);
    const activeParam = entry.params["active"];

    const frontend = resolveJoin(
      ctx.frontendTemplates,
      (t) => t.protoConcept,
      concept,
      [camelToSnake(concept), entry.name],
    );

    const joins: Record<string, Join> = {
      compiler:
        binding === undefined
          ? {
              value: null,
              strength: "unmatched",
              note: "no template() binding",
            }
          : { value: binding.compiler, strength: "exact" },
      frontendTemplate: frontend.join,
    };
    const cadenceCallSites = matchCadenceFiles(ctx.cadenceFiles, concept);

    /**
     * One record per subject string key. A template with two subjects (statement
     * vs. payment reminder) is two comms and must be two Notion rows.
     */
    const variants =
      subjectKeys.length === 0
        ? [entityTail(entry.name)]
        : subjectKeys.map((k) =>
            variantFromStringKey(k.key, EMAIL_NAMESPACE, entry.name),
          );

    variants.forEach((variant, index) => {
      const subjectKey = subjectKeys[index];
      const subject =
        subjectKey === undefined ? undefined : ctx.strings.get(subjectKey.key);

      records.push({
        key: compositeKey(entry.name, variant),
        channel: "emails",
        source: "code",
        entity: entry.name,
        variant,
        fields: {
          Subject: withNames(
            subject?.value ?? null,
            subject?.citation ?? subjectKey?.citation ?? null,
            subjectKey,
          ),
          From: {
            value: contact?.email ?? fromContact,
            citation: contact?.citation ?? {
              path: templatePath,
              line: entry.params["from"]?.line ?? entry.line,
            },
          },
          Source: { value: NOTION.sourceLabels.code, citation: null },
          "Template / compiler": {
            value:
              binding === undefined
                ? entry.name
                : `${entry.name} / ${binding.compiler}`,
            citation: binding?.citation ?? {
              path: templatePath,
              line: entry.line,
            },
          },
          /**
           * `active` defaults to true and is omitted on most entries, so
           * absence is meaningful rather than unknown. Notion's `Active` means
           * "reaching retailers", a superset — see references/field-policy.md.
           */
          CodeActive: {
            value:
              activeParam === undefined ? true : activeParam.value === "true",
            citation: {
              path: templatePath,
              line: activeParam?.line ?? entry.line,
            },
          },
          Deprecated: {
            value: entry.deprecated,
            citation: { path: templatePath, line: entry.line },
          },
        },
        cadenceCallSites,
        joins,
      });
    });
  }

  return records;
};

const buildNotificationRecords = (ctx: {
  repos: Repos;
  strings: StringTable;
  fetchers: readonly SourceFile[];
  cadenceFiles: readonly SourceFile[];
}): InventoryRecord[] => {
  const typePath = `backend/${BACKEND.notificationType}`;
  const entries = parseEnumEntries(
    read(ctx.repos.backend, BACKEND.notificationType),
  ).filter((entry) => entry.name.startsWith("FAIRE_PAY"));

  const records: InventoryRecord[] = [];

  for (const entry of entries) {
    const concept = stripAffixes(entry.name, ["FAIRE_PAY_"], []);
    /**
     * Fetcher names do not always spell the concept the way the enum does;
     * resolveJoin's fuzzy tier catches that and reports the weakness.
     */
    const fetcher = resolveJoin(
      ctx.fetchers.filter(isFairePayFile),
      (f) =>
        stripAffixes(
          basename(f.path, ".kt"),
          ["FairePay"],
          ["NotificationDataFetcher"],
        ),
      concept,
    );

    const stringKeys =
      fetcher.match === null
        ? []
        : parseStringKeys(
            fetcher.match.source,
            fetcher.match.citationPath,
          ).filter((k) => k.key.startsWith(NOTIFICATION_NAMESPACE));

    const joins: Record<string, Join> = { fetcher: fetcher.join };
    const cadenceCallSites = matchCadenceFiles(ctx.cadenceFiles, concept);

    const variants =
      stringKeys.length === 0
        ? [entityTail(entry.name)]
        : stringKeys.map((k) =>
            variantFromStringKey(k.key, NOTIFICATION_NAMESPACE, entry.name),
          );

    variants.forEach((variant, index) => {
      const stringKey = stringKeys[index];
      const message =
        stringKey === undefined ? undefined : ctx.strings.get(stringKey.key);

      records.push({
        key: compositeKey(entry.name, variant),
        channel: "notifications",
        source: "code",
        entity: entry.name,
        variant,
        fields: {
          Message: withNames(
            message?.value ?? null,
            message?.citation ?? stringKey?.citation ?? null,
            stringKey,
          ),
          Type: {
            value: `RetailerUserNotificationType.${entry.name}`,
            citation: { path: typePath, line: entry.line },
          },
          "Handler / fetcher": {
            value:
              fetcher.match === null
                ? null
                : basename(fetcher.match.path, ".kt"),
            citation: declarationCitation(fetcher.match),
          },
          Deprecated: {
            value: entry.deprecated,
            citation: { path: typePath, line: entry.line },
          },
        },
        cadenceCallSites,
        joins,
      });
    });
  }

  return records;
};

interface BrazeSender {
  readonly binding: BrazeEventBinding;
  /** The `BrazeEventProperties` field, snake_cased. Null when unparsed. */
  readonly token: string | null;
}

/**
 * Braze delivers both emails and SMS, so records route to the emails or SMS
 * database by the message's own channel. Code contributes the sender, event
 * name, and property token; Braze contributes copy, sender address,
 * subscription group, reachability, and liveness.
 */
const buildBrazeRecords = (ctx: {
  senders: readonly BrazeSender[];
  braze: readonly BrazeMessage[];
  cadenceFiles: readonly SourceFile[];
}): InventoryRecord[] => {
  const tokensByAsset = tokensPerAsset(ctx.braze);
  const messagesByAsset = countPerAsset(ctx.braze);

  return ctx.braze.flatMap((message) => {
    const channel = channelFor(message.channel);
    if (channel === null) {
      return [];
    }

    const sender = resolveSender(
      ctx.senders,
      message,
      tokensByAsset.get(message.asset.id) ?? [],
    );
    const senderClass = sender.match?.binding.senderClass ?? null;
    const concept =
      senderClass === null
        ? (message.stepName ?? message.asset.name)
        : stripAffixes(senderClass, ["FairePay"], ["BrazeEventSender"]);

    const entity = senderClass ?? `Braze:${message.asset.id}`;
    const copy = resolveCopy(
      message.connectedContent,
      channel === "emails" ? message.subject : message.body,
      channel,
    );

    return [
      {
        key: compositeKey(
          entity,
          brazeVariant(message.channel, message.messageId),
        ),
        channel,
        source: "braze" as const,
        entity,
        variant: brazeVariant(message.channel, message.messageId),
        fields: {
          ...(channel === "emails"
            ? { Subject: { value: copy.value, citation: null } }
            : { Message: { value: copy.value, citation: null } }),
          CopyUnresolved: { value: copy.unresolved, citation: null },
          CopyIrreducible: { value: copy.irreducible, citation: null },
          From: { value: brazeFrom(message, channel), citation: null },
          ...(channel === "emails"
            ? { Source: { value: NOTION.sourceLabels.braze, citation: null } }
            : {}),
          /**
           * No citation: the value combines code facts with Braze facts, and no
           * single source line supports all of it.
           */
          "Template / compiler": {
            value: describeAsset(message, sender.match?.binding ?? null),
            citation: null,
          },
          AssetEnabled: { value: message.asset.enabled, citation: null },
          AssetArchived: { value: message.asset.archived, citation: null },
          AssetDraft: { value: message.asset.draft, citation: null },
          AssetHasPostLaunchDraft: {
            value: message.asset.hasPostLaunchDraft,
            citation: null,
          },
          StepReachable: { value: message.reachable, citation: null },
          RecentEntries: {
            value:
              message.asset.recentEntries === null
                ? null
                : String(message.asset.recentEntries),
            citation: null,
          },
          AssetMessageCount: {
            value: assetMessageCount(
              message.asset.messageCount,
              messagesByAsset.get(message.asset.id) ?? 1,
            ),
            citation: null,
          },
          ConnectedContentSource: {
            value:
              message.connectedContent === null
                ? null
                : `Google Sheet ${message.connectedContent.spreadsheetId}, tab "${message.connectedContent.tabName}"`,
            citation: null,
          },
        },
        cadenceCallSites: matchCadenceFiles(ctx.cadenceFiles, concept),
        joins: { sender: sender.join },
      },
    ];
  });
};

/**
 * The emails database holds a bare address, so Braze's display-name wrapper is
 * stripped. SMS keeps the full sender plus the subscription group that decides
 * who can receive the message.
 */
const brazeFrom = (message: BrazeMessage, channel: Channel): string => {
  const senders = message.from.join(", ");
  if (channel === "emails") {
    return emailAddressIn(senders) ?? senders;
  }
  return [
    senders,
    message.subscriptionGroupId === null
      ? null
      : `Braze subscription group ${message.subscriptionGroupId}`,
  ]
    .filter((part) => part !== null && part !== "")
    .join(". ");
};

/**
 * How many messages the asset holds, which says whether its entry count can be
 * attributed to one message. Taken from Braze, because `braze.json` may carry
 * only the messages that matched a token; null when Braze did not say.
 */
export const assetMessageCount = (
  reported: number | null,
  extracted: number,
): string | null =>
  reported === null ? null : String(Math.max(reported, extracted));

const countPerAsset = (
  messages: readonly BrazeMessage[],
): Map<string, number> => {
  const counts = new Map<string, number>();
  for (const message of messages) {
    counts.set(message.asset.id, (counts.get(message.asset.id) ?? 0) + 1);
  }
  return counts;
};

/**
 * Every message in one asset is triggered by the same backend event, so tokens
 * pool at the asset level and a static branch with no token of its own still
 * joins to its sender.
 */
const tokensPerAsset = (
  messages: readonly BrazeMessage[],
): Map<string, string[]> => {
  const byAsset = new Map<string, Set<string>>();
  for (const message of messages) {
    const existing = byAsset.get(message.asset.id) ?? new Set<string>();
    for (const token of message.entryPropertyTokens) {
      existing.add(token);
    }
    byAsset.set(message.asset.id, existing);
  }
  return new Map([...byAsset].map(([id, tokens]) => [id, [...tokens]]));
};

/**
 * Tries the sender's parsed `BrazeEventProperties` field before the
 * name-derived guess, since senders often set a field the convention does not
 * predict. The fuzzy tier behind both is a safety net.
 */
const resolveSender = (
  senders: readonly BrazeSender[],
  message: BrazeMessage,
  assetTokens: readonly string[],
): { match: BrazeSender | null; join: Join } => {
  const own = message.entryPropertyTokens;
  const tokens = [
    ...own,
    ...assetTokens.filter((token) => !own.includes(token)),
  ];

  for (const token of tokens) {
    const exact = senders.filter((s) => s.token === token);
    if (exact.length === 1) {
      return {
        match: exact[0] ?? null,
        join: {
          value: exact[0]?.binding.senderClass ?? null,
          strength: "exact",
          ...(own.includes(token)
            ? {}
            : { note: `token inherited from a sibling message in the asset` }),
        },
      };
    }
  }

  if (tokens.length === 0) {
    return {
      match: null,
      join: {
        value: null,
        strength: "unmatched",
        note: `no entry-property token in this message or elsewhere in ${message.asset.kind} ${message.asset.id}`,
      },
    };
  }

  return resolveJoin(
    senders,
    (s) => s.token ?? brazeTokenForSender(s.binding.senderClass),
    tokens[0] ?? "",
    tokens.slice(1),
  );
};

interface ResolvedCopy {
  readonly value: string | null;
  /**
   * Why the copy is unknown when someone could fix that — the sheet or the
   * reader. Null copy alone means "none".
   */
  readonly unresolved: string | null;
  /**
   * Why the copy is unknown when nobody can: Liquid with no sheet behind it
   * that does not reduce to plain copy. Worth a note beside a proposal, not a
   * report of its own on every run.
   */
  readonly irreducible: string | null;
}

const LOC_STRING = /loc_string\[\s*(\d+)\s*\]/g;

const resolved = (
  value: string | null,
  reasons: Partial<Pick<ResolvedCopy, "unresolved" | "irreducible">> = {},
): ResolvedCopy => ({
  value,
  unresolved: reasons.unresolved ?? null,
  irreducible: reasons.irreducible ?? null,
});

/**
 * Braze copy is either Connected Content placeholders whose text lives in a
 * Google Sheet, or Liquid. Both are reduced to readable copy where that can be
 * done faithfully, and null otherwise: raw Liquid must never be proposed.
 *
 * The sheet row is whichever `loc_string[N]` the field itself references —
 * an SMS body is usually index 0, an email body a later one. A field whose
 * reference sits inside a content block names no index, so the row is found
 * by its Copy Type instead.
 */
export const resolveCopy = (
  connectedContent: BrazeMessage["connectedContent"],
  raw: string | null,
  channel: Channel,
): ResolvedCopy => {
  if (raw === null) {
    return resolved(null);
  }
  const indices = [
    ...new Set([...raw.matchAll(LOC_STRING)].map((match) => match[1] ?? "")),
  ];
  if (indices.length === 0) {
    const plain = readable(raw);
    if (plain !== null) {
      return resolved(plain);
    }
    if (connectedContent === null) {
      return resolved(null, {
        irreducible: "Liquid that does not reduce to plain copy",
      });
    }
    if (connectedContent.unresolved !== null) {
      return resolved(null, { unresolved: connectedContent.unresolved });
    }
    const row = sheetRowFor(connectedContent, channel);
    return row === null
      ? resolved(null, {
          unresolved: `the field names no loc_string and no single ${channel === "emails" ? "subject" : "message"} row was found in tab "${connectedContent.tabName}"`,
        })
      : resolved(readable(row));
  }
  if (connectedContent === null) {
    return resolved(null, {
      unresolved: "references loc_string but no Connected Content was read",
    });
  }
  if (connectedContent.unresolved !== null) {
    return resolved(null, { unresolved: connectedContent.unresolved });
  }
  const missing = indices.filter(
    (index) => connectedContent.strings[index] === undefined,
  );
  if (missing.length > 0) {
    return resolved(null, {
      unresolved: `${missing.map((index) => `loc_string[${index}]`).join(", ")} not in tab "${connectedContent.tabName}"`,
    });
  }
  return resolved(
    readable(
      indices.map((index) => connectedContent.strings[index]).join("\n"),
    ),
  );
};

/**
 * The sheet row a field draws from when it names no index. An email subject
 * is the one row typed as a subject; an SMS is the tab's only row. Anything
 * less certain is null, never a guess.
 */
const sheetRowFor = (
  connectedContent: NonNullable<BrazeMessage["connectedContent"]>,
  channel: Channel,
): string | null => {
  const indices = Object.keys(connectedContent.strings);
  const candidates =
    channel === "emails"
      ? indices.filter((index) =>
          /^subject/i.test(connectedContent.copyTypes?.[index] ?? ""),
        )
      : indices;
  const [only] = candidates;
  return candidates.length === 1 && only !== undefined
    ? (connectedContent.strings[only] ?? null)
    : null;
};

const readable = (source: string): string | null =>
  looksLikeLiquid(source) ? reduceLiquid(source) : source;

const describeAsset = (
  message: BrazeMessage,
  binding: BrazeEventBinding | null,
): string =>
  [
    binding === null
      ? null
      : `Backend: ${binding.senderClass} (BrazeEventName.${binding.eventName})`,
    `Braze ${message.asset.kind} "${message.asset.name}" (id ${message.asset.id})`,
    message.branchPath.length === 0
      ? null
      : `branch ${message.branchPath.join(" / ")}`,
    message.connectedContent === null
      ? null
      : `copy from Connected Content, tab "${message.connectedContent.tabName}"`,
  ]
    .filter((part) => part !== null)
    .join(" → ");

const channelFor = (brazeChannel: string): Channel | null => {
  if (brazeChannel === "email") {
    return "emails";
  }
  if (brazeChannel === "sms") {
    return "sms";
  }
  return null;
};

interface SourceFile {
  readonly path: string;
  readonly citationPath: string;
  readonly source: string;
}

/**
 * Attaches a readable form of a copy string alongside the raw one. Backend
 * strings use positional placeholders; the Hub uses named ones, so a proposal
 * that showed `{0}` would be asking a human to fix it by hand.
 */
const withNames = (
  value: string | null,
  citation: Citation | null,
  reference: StringKeyReference | undefined,
): FieldValue => {
  if (
    value === null ||
    reference === undefined ||
    reference.args.length === 0
  ) {
    return { value, citation };
  }
  const named = applyPlaceholderNames(
    value,
    reference.args.map((arg) => placeholderNameFor(arg)),
  );
  return named === value ? { value, citation } : { value, citation, named };
};

/**
 * Cites the class declaration rather than line 1, which is the `package`
 * statement and supports nothing.
 */
const declarationCitation = (file: SourceFile | null): Citation | null => {
  if (file === null) {
    return null;
  }
  const line = parseClassDeclarationLine(
    file.source,
    basename(file.path, ".kt"),
  );
  return line === null ? null : { path: file.citationPath, line };
};

interface FrontendTemplate {
  /** Snake-case tail of the proto request type, after `r_t_usa_NNNN_faire_pay_`. */
  readonly protoConcept: string;
}

const collectBrazeEventBindings = (repoRoot: string): BrazeEventBinding[] =>
  BACKEND.brazeBindingScanDirs
    .flatMap((dir) => walkKotlin(repoRoot, dir))
    .flatMap((file) => parseBrazeEventBindings(file.source, file.citationPath))
    .filter((binding) => binding.eventName.startsWith("FAIRE_PAY"));

const collectBrazeSenders = (
  repoRoot: string,
  bindings: readonly BrazeEventBinding[],
): BrazeSender[] => {
  const files = BACKEND.brazeSenderScanDirs.flatMap((dir) =>
    walkKotlin(repoRoot, dir),
  );
  return bindings.map((binding) => {
    const file = files.find(
      (f) => basename(f.path, ".kt") === binding.senderClass,
    );
    const field =
      file === undefined ? null : parseBrazePropertyField(file.source);
    return {
      binding,
      token: field === null ? null : camelToSnake(field),
    };
  });
};

const PROTO_IMPORT =
  /email_renderer\/templates\/render_(r_t_usa_\d+_)?(?:faire_pay_)?([a-z0-9_]+?)_request_pb/;

const collectFrontendTemplates = (frontendRoot: string): FrontendTemplate[] => {
  const root = join(frontendRoot, FRONTEND.emailTemplateDir);
  if (!existsSync(root)) {
    return [];
  }
  return readdirSync(root)
    .filter((entry) => entry !== "components")
    .map((entry) => {
      const file = join(root, entry, "index.email.tsx");
      if (!existsSync(file)) {
        return null;
      }
      const match = PROTO_IMPORT.exec(readFileSync(file, "utf8"));
      return {
        protoConcept:
          match?.[2] ?? entry.replace(/^faire-pay-/, "").replace(/-/g, "_"),
      };
    })
    .filter((t): t is FrontendTemplate => t !== null);
};

const isFairePayFile = (file: SourceFile): boolean =>
  basename(file.path).startsWith("FairePay");

const CADENCE_FILE = /(Task|JobHandler|Queries|EventConsumer)\.kt$/;

const collectCadenceFiles = (repoRoot: string): SourceFile[] =>
  BACKEND.cadenceScanDirs
    .flatMap((dir) => walkKotlin(repoRoot, dir))
    .filter((f) => CADENCE_FILE.test(basename(f.path)));

export const cadenceChangesSince = (
  backendRoot: string,
  since: string | undefined,
): CadenceChanges => {
  if (since === undefined) {
    return { off: "no previous run to compare against" };
  }
  const git = (...args: string[]): string =>
    execFileSync("git", ["-C", backendRoot, ...args], {
      encoding: "utf8",
      stdio: ["ignore", "pipe", "pipe"],
    });
  try {
    git("cat-file", "-e", `${since}^{commit}`);
  } catch {
    return { off: `backend commit ${since} is not in the checkout` };
  }
  return {
    since,
    paths: git(
      "diff",
      "--name-only",
      `${since}^{commit}`,
      "HEAD",
      "--",
      ...BACKEND.cadenceScanDirs,
    )
      .split("\n")
      .filter((path) => CADENCE_FILE.test(basename(path)))
      .map((path) => `backend/${path}`),
  };
};

const walkKotlin = (repoRoot: string, relativeDir: string): SourceFile[] => {
  const root = join(repoRoot, relativeDir);
  if (!existsSync(root)) {
    return [];
  }
  const out: SourceFile[] = [];
  for (const entry of readdirSync(root)) {
    const absolute = join(root, entry);
    if (statSync(absolute).isDirectory()) {
      out.push(...walkKotlin(repoRoot, `${relativeDir}/${entry}`));
      continue;
    }
    if (entry.endsWith(".kt")) {
      out.push({
        path: absolute,
        citationPath: `backend/${relativeDir}/${entry}`,
        source: readFileSync(absolute, "utf8"),
      });
    }
  }
  return out;
};

/**
 * Coarse by design: matches cadence-deciding files by name against the comm's
 * concept. Used only to mark Cadence as possibly stale, never to derive it, so
 * a false positive costs a human one glance and a false negative is caught by
 * the next real change.
 */
const matchCadenceFiles = (
  files: readonly SourceFile[],
  concept: string,
): Citation[] => {
  const wanted = normalize(concept);
  if (wanted === "") {
    return [];
  }
  return files
    .filter((file) => {
      const name = normalize(basename(file.path, ".kt"));
      return (
        name.includes(wanted) || wanted.includes(name.replace("fairepay", ""))
      );
    })
    .map((file) => ({ path: file.citationPath, line: 1 }));
};

const required = (repoRoot: string, relativePath: string): string => {
  const absolute = join(repoRoot, relativePath);
  if (!existsSync(absolute)) {
    throw new Error(
      `Missing required source: ${relativePath}. Update lib/config.ts if it moved.`,
    );
  }
  return absolute;
};

const read = (repoRoot: string, relativePath: string): string =>
  readFileSync(required(repoRoot, relativePath), "utf8");

/** Enum entries, not records: one entry can yield a record per variant. */
const distinctEntities = (records: readonly InventoryRecord[]): number =>
  new Set(records.map((record) => record.entity)).size;

const assert = (
  name: string,
  expectedAtLeast: number,
  actual: number,
): Assertion => ({
  name,
  expectedAtLeast,
  actual,
  ok: actual >= expectedAtLeast,
});
