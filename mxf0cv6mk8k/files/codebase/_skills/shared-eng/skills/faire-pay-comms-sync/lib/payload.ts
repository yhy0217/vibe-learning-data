import {
  NOTION,
  SLACK_CHANNEL,
  SLACK_CHANNEL_NAME,
  SLACK_MAX_MESSAGE_CHARS,
} from "./config.ts";
import { escapeNotionProse } from "./text.ts";
import type {
  Assertion,
  Changeset,
  ChangesetBundle,
  ChangesetField,
  Channel,
} from "./types.ts";

/**
 * What the run is allowed to write; SKILL.md defines each mode.
 *
 * - `dry` — writes nothing, sends nothing.
 * - `dry-send-results` — appends to the Change Set page and DMs the Slack
 *   message to whoever is authenticated on the Slack MCP.
 * - `live` — appends to the Change Set page and posts to the channel.
 */
export type RunMode = "dry" | "dry-send-results" | "live";

export interface Payload {
  readonly mode: RunMode;
  readonly runDate: string;
  readonly notion: NotionPayload;
  readonly slack: SlackPayload;
  readonly empty: boolean;
}

/**
 * A channel's new rows, with everything the orchestrator needs to build the
 * database it belongs in. The script renders prose; only MCP can create a
 * Notion database, so the two halves meet at `placeholder`.
 */
interface NewRowGroup {
  readonly channel: Channel;
  readonly databaseTitle: string;
  readonly icon: string;
  /** `CREATE TABLE` DDL for `notion-create-database`. */
  readonly schema: string;
  /** Notion view DSL for `notion-update-view`, matching the Templates toggle. */
  readonly viewConfigure: string;
  /** View name where the template's differs from Notion's default. */
  readonly viewName: string | null;
  /** Token in `markdown` to replace with the `<database url=…>` tag. */
  readonly placeholder: string;
  /** Notion page properties, one entry per row. */
  readonly rows: readonly Record<string, string>[];
}

interface NotionPayload {
  /** Toggle summary. One toggle per calendar day — merge, never duplicate. */
  readonly toggleTitle: string;
  readonly markdown: string;
  /** Page this mode appends to, or null when it appends nowhere. */
  readonly pageId: string | null;
  readonly deliverTo: "none" | "change-set";
  /** Empty when the run found no new comms. */
  readonly newRows: readonly NewRowGroup[];
}

/**
 * `text` is standard Markdown, which is what `slack_send_message` expects.
 * Slack's own mrkdwn link syntax (`<url|label>`) renders literally through that
 * tool, so links here are `[label](url)` and lists use `-`.
 */
interface SlackPayload {
  /** The configured channel. Where a **live** run posts, and nowhere else. */
  readonly channel: string;
  readonly text: string;
  /**
   * Machine-readable destination for this run, so the orchestrator does not
   * have to infer it from the banner prose.
   */
  readonly deliverTo: "none" | "authed-user-dm" | "channel";
  /**
   * The exact text to DM, present **only** in `dry-send-results`. Absent in `live` on
   * purpose: an agent following this payload then has nothing to DM during a
   * real run, so a preview can never be mistaken for the post or vice versa.
   */
  readonly dmText?: string;
}

/**
 * One line above the exact message, so a preview cannot be read as the real
 * post or pasted into the channel verbatim, while the message below still
 * renders as it would there. Standard Markdown only, like the body.
 */
const DM_HEADER =
  `**Send-results run.** The Change Set page has been updated. This message was ` +
  `**not** posted to ${SLACK_CHANNEL_NAME} — you are seeing it as a DM instead. ` +
  `Below is exactly what a live run would post.\n\n`;

const slackPayload = (text: string, mode: RunMode): SlackPayload => {
  const base = { channel: SLACK_CHANNEL, text } as const;
  switch (mode) {
    case "live":
      return { ...base, deliverTo: "channel" };
    case "dry-send-results":
      return {
        ...base,
        deliverTo: "authed-user-dm",
        dmText: `${DM_HEADER}${text}`,
      };
    default:
      return { ...base, deliverTo: "none" };
  }
};

/**
 * The Change Set page a run in this mode appends to. A dry run appends nowhere,
 * so it links the page a live run would use; either way a reader following the
 * Slack link lands where the entry is, or would be.
 */
const changeSetPage = (mode: RunMode): string =>
  mode === "dry-send-results"
    ? NOTION.changeSetPage.drySendResults
    : NOTION.changeSetPage.live;

export const changeSetUrl = (mode: RunMode): string =>
  `https://app.notion.com/p/${changeSetPage(mode)}`;

const notionTarget = (
  mode: RunMode,
): Pick<NotionPayload, "pageId" | "deliverTo"> =>
  mode === "dry"
    ? { pageId: null, deliverTo: "none" }
    : { pageId: changeSetPage(mode), deliverTo: "change-set" };

/**
 * Dismissed only with a non-empty reason. The adjudicator may well write
 * `"dismissed": null` to mean "not dismissed", and reading that as a dismissal
 * would silently drop a live proposal.
 */
const isDismissed = (changeset: Changeset): boolean =>
  typeof changeset.dismissed === "string" && changeset.dismissed.trim() !== "";

export const formPayload = (
  bundle: ChangesetBundle,
  options: { readonly mode: RunMode; readonly runDate: string },
): Payload => {
  const live = bundle.changesets.filter((c) => !isDismissed(c));
  const creates = live.filter((c) => c.operation === "create");
  const updates = live.filter((c) => c.operation === "update");
  const flags = live.filter((c) => c.operation === "flag");
  const failed = bundle.assertions.filter((a) => !a.ok);

  /**
   * An unchecked Cadence is not empty: the toggle's `Source:` line is the only
   * place a baseline is stored, so a quiet run that wrote nothing would leave
   * the tripwire unarmed on every run after it.
   */
  const empty =
    live.length === 0 &&
    bundle.skipped.length === 0 &&
    failed.length === 0 &&
    bundle.cadenceOff === null;

  return {
    mode: options.mode,
    runDate: options.runDate,
    empty,
    notion: {
      ...notionTarget(options.mode),
      toggleTitle: options.runDate,
      markdown: renderNotion(bundle, {
        creates,
        updates,
        failed,
        others: flags.length + bundle.skipped.length,
      }),
      newRows: newRowGroups(creates),
    },
    slack: slackPayload(
      renderSlack(bundle, {
        creates,
        updates,
        flags,
        failed,
        changeSetUrl: changeSetUrl(options.mode),
        runDate: options.runDate,
      }),
      options.mode,
    ),
  };
};

const renderNotion = (
  bundle: ChangesetBundle,
  groups: {
    creates: readonly Changeset[];
    updates: readonly Changeset[];
    failed: readonly Assertion[];
    /** Orphans and skips: counted in Slack, not rendered here. */
    others: number;
  },
): string => {
  const out: string[] = [];
  const shas = Object.entries(bundle.sourceShas)
    .map(([repo, sha]) => `${repo} \`${sha.slice(0, 12)}\``)
    .join(", ");
  out.push(`Source: ${shas || "unknown"}`);

  if (groups.failed.length > 0) {
    out.push("");
    out.push(
      "**Extraction assertions failed — treat this run as unreliable.**",
    );
    out.push(...groups.failed.map(renderAssertion));
  }

  if (groups.creates.length > 0) {
    out.push("");
    out.push(`## New comms with no row (${groups.creates.length})`);
    out.push(...renderCreateTables(groups.creates));
  }

  // Only the template's two finding sections render; see notion-schema.md.

  if (groups.updates.length > 0) {
    out.push("");
    out.push(`## Rows that changed (${groups.updates.length})`);
    for (const changeset of groups.updates) {
      out.push("");
      out.push(`### [\`${changeset.key}\`](${changeset.rowUrl ?? ""})`);
      out.push(...renderReasoning(changeset));
      for (const field of changeset.fields) {
        out.push(...renderFieldChange(field));
      }
      out.push(...renderBlocked(changeset));
    }
  }

  /**
   * Never "everything agrees": a written toggle means something was found or
   * left unchecked, even when none of it belongs in the template's sections.
   */
  if (out.length === 1) {
    out.push("");
    out.push(
      [
        "No new or changed rows.",
        ...(groups.others > 0
          ? [
              `${groups.others} orphaned or skipped ${groups.others === 1 ? "row is" : "rows are"} listed in the Slack summary.`,
            ]
          : []),
        ...(bundle.cadenceOff === null
          ? []
          : [
              `Cadence was not checked: ${escapeNotionProse(bundle.cadenceOff)}.`,
            ]),
      ].join(" "),
    );
  }

  return out.join("\n");
};

const CHANNEL_ORDER = ["emails", "notifications", "sms"] as const;

/**
 * A token the orchestrator replaces with a `<database url=…>` tag once it has
 * created that channel's database, which only MCP can do.
 */
const databasePlaceholder = (channel: Channel): string =>
  `{{DATABASE:${channel}}}`;

const renderCreateTables = (creates: readonly Changeset[]): string[] => {
  const out: string[] = [];

  for (const channel of CHANNEL_ORDER) {
    if (!creates.some((changeset) => changeset.channel === channel)) {
      continue;
    }
    out.push("");
    out.push(databasePlaceholder(channel));
  }

  return out;
};

const stagingColumns = (channel: Channel): [string, string][] =>
  Object.entries(NOTION.staging[channel].columns);

/**
 * Creates whose `Active` nobody settled. Such a row would paste unchecked and
 * document a live comm as dormant, so it is named rather than defaulted.
 */
export const unresolvedActive = (payload: Payload): readonly string[] =>
  payload.notion.newRows.flatMap((group) =>
    group.rows
      .filter((row) => row["Active"] === undefined)
      .map((row) => row[NOTION.keyProperty] ?? "(unkeyed)"),
  );

const newRowGroups = (creates: readonly Changeset[]): NewRowGroup[] =>
  CHANNEL_ORDER.flatMap((channel) => {
    const changesets = creates.filter((c) => c.channel === channel);
    if (changesets.length === 0) {
      return [];
    }
    const staging = NOTION.staging[channel];
    return [
      {
        channel,
        databaseTitle: staging.title,
        icon: staging.icon,
        schema: `CREATE TABLE (${stagingColumns(channel)
          .map(([name, type]) => `"${name}" ${type}`)
          .join(", ")})`,
        viewConfigure: staging.viewConfigure,
        viewName: staging.viewName,
        placeholder: databasePlaceholder(channel),
        rows: changesets.map((changeset) => rowProperties(channel, changeset)),
      },
    ];
  });

/**
 * One row as Notion page properties. An absent value stays absent rather than
 * becoming an empty string, so it reads as missing rather than blank.
 */
const rowProperties = (
  channel: Channel,
  changeset: Changeset,
): Record<string, string> => {
  const byField = new Map(
    changeset.fields.map((field) => [field.field, field.new]),
  );
  const properties: Record<string, string> = {
    // The key is the fallback, not the intent: a row nobody named is still
    // better identified by its key than by an empty title.
    [NOTION.titleProperty[channel]]: changeset.key,
    [NOTION.keyProperty]: changeset.key,
  };
  for (const [column, type] of stagingColumns(channel)) {
    if (type === "FILES") {
      continue;
    }
    const value = byField.get(column);
    if (typeof value === "string" && value.trim() !== "") {
      properties[column] = value;
    }
    if (typeof value === "boolean") {
      properties[column] = value ? "__YES__" : "__NO__";
    }
  }
  return properties;
};

const renderFieldChange = (field: ChangesetField): string[] => {
  const label = escapeNotionProse(
    field.variant === null ? field.field : `${field.field} · ${field.variant}`,
  );
  const tag = field.disposition === "propose" ? " _(review)_" : "";

  if (field.field === "Cadence" && field.new === null) {
    return [
      `- **${label}**${tag}: cadence logic changed — re-read and update by hand${renderCitation(field)}`,
      `  - in the Hub: ${renderValue(field.old)}`,
      ...renderNote(field),
    ];
  }
  return [
    `- **${label}**${tag}${renderCitation(field)}`,
    `  - was: ${renderValue(field.old)}`,
    `  - now: ${renderValue(field.new)}`,
    ...renderNote(field),
  ];
};

const renderNote = (field: ChangesetField): string[] =>
  field.note === null ? [] : [`  - ${escapeNotionProse(field.note)}`];

const renderReasoning = (changeset: Changeset): string[] => {
  if (changeset.reasoning === null) {
    return [];
  }
  const confidence =
    changeset.confidence === null
      ? ""
      : ` _(confidence: ${changeset.confidence})_`;
  return [`${escapeNotionProse(changeset.reasoning)}${confidence}`, ""];
};

const renderBlocked = (changeset: Changeset): string[] =>
  changeset.blocked === null
    ? []
    : [`- ⚠️ ${escapeNotionProse(changeset.blocked)}`];

const renderAssertion = (assertion: Assertion): string =>
  `- \`${assertion.name}\`: found ${assertion.actual}, expected at least ${assertion.expectedAtLeast}`;

const renderCitation = (field: ChangesetField): string =>
  field.citation === null
    ? ""
    : ` (\`${field.citation.path}:${field.citation.line}\`)`;

const renderValue = (value: string | boolean | null): string => {
  if (value === null) {
    return "_empty_";
  }
  if (typeof value === "boolean") {
    return value ? "Yes" : "No";
  }
  const collapsed = value.replace(/\n/g, " ⏎ ");
  const clipped =
    collapsed.length > 300 ? `${collapsed.slice(0, 300)}…` : collapsed;
  // Escape after clipping, so a cut can never land mid-escape-sequence.
  return escapeNotionProse(clipped);
};

const renderSlack = (
  bundle: ChangesetBundle,
  ctx: {
    creates: readonly Changeset[];
    updates: readonly Changeset[];
    flags: readonly Changeset[];
    failed: readonly Assertion[];
    changeSetUrl: string;
    runDate: string;
  },
): string => {
  if (ctx.failed.length > 0) {
    return [
      `:warning: Faire Pay comms sync (${ctx.runDate}) could not trust its own extraction.`,
      ...ctx.failed.map(renderAssertion),
      "A source path probably moved — see `lib/config.ts`.",
      `[Change Set](${ctx.changeSetUrl})`,
    ].join("\n");
  }

  const counts = [
    ctx.creates.length > 0 ? `${ctx.creates.length} new` : null,
    ctx.updates.length > 0 ? `${ctx.updates.length} changed` : null,
    ctx.flags.length > 0 ? `${ctx.flags.length} orphaned` : null,
    bundle.skipped.length > 0 ? `${bundle.skipped.length} skipped` : null,
  ].filter((part) => part !== null);

  const cadenceNote =
    bundle.cadenceOff === null
      ? []
      : [`Cadence was not checked: ${bundle.cadenceOff}.`];

  /**
   * Agreement is only claimed when Cadence was checked too; otherwise the run
   * says what it found and what it did not look at.
   */
  if (counts.length === 0) {
    return [
      bundle.cadenceOff === null
        ? `Faire Pay comms sync (${ctx.runDate}): no changes. Code, Braze, and the Comms Hub agree.`
        : `Faire Pay comms sync (${ctx.runDate}): no new or changed rows.`,
      ...cadenceNote,
    ].join("\n");
  }

  /**
   * Entries the adjudicator marked `highlight` lead, in their existing order,
   * and the rest follow in reconcile's order.
   */
  const ranked = [...ctx.creates, ...ctx.updates];
  const lines = [
    ...ranked.filter((changeset) => changeset.highlight === true),
    ...ranked.filter((changeset) => changeset.highlight !== true),
  ].map((changeset) => {
    const what =
      changeset.operation === "create"
        ? "not documented yet"
        : changeset.fields.length === 0
          ? "needs a look"
          : changeset.fields.map((f) => f.field).join(", ");
    return `- \`${changeset.key}\` — ${what}`;
  });

  const heading = `Faire Pay comms sync (${ctx.runDate}): ${counts.join(", ")}.`;
  const footer = `[Review and apply in the Change Set](${ctx.changeSetUrl})`;

  const frame = [heading, ...cadenceNote, footer];
  return [
    heading,
    ...fitToSlackLimit(lines, frame),
    ...cadenceNote,
    footer,
  ].join("\n");
};

const fitToSlackLimit = (
  lines: readonly string[],
  frame: readonly string[],
): string[] => {
  const overhead = frame.reduce((total, part) => total + part.length + 1, 0);
  const budget = SLACK_MAX_MESSAGE_CHARS - overhead;

  const fits: string[] = [];
  let used = 0;
  for (const line of lines) {
    const remaining = lines.length - fits.length;
    const omission = `- …and ${remaining} more`;
    if (used + line.length + 1 + omission.length + 1 > budget) {
      fits.push(omission);
      return fits;
    }
    fits.push(line);
    used += line.length + 1;
  }
  return fits;
};
