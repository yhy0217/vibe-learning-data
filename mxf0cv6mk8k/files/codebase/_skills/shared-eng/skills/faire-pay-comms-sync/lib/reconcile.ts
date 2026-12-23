import { NOTION } from "./config.ts";
import { normalize } from "./naming.ts";
import { samePlaceholderShape } from "./placeholders.ts";
import { comparable, emailAddressIn, fromNotionMarkdown } from "./text.ts";
import { EDITORIAL_FIELDS, isDerivable } from "./policy.ts";
import type {
  CadenceChanges,
  Changeset,
  ChangesetBundle,
  ChangesetField,
  FieldValue,
  Inventory,
  InventoryRecord,
  Join,
  NotionRow,
  SkippedRow,
} from "./types.ts";

interface ReconcileInput {
  readonly inventory: Inventory;
  readonly rows: readonly NotionRow[];
  readonly sourceShas: Readonly<Record<string, string>>;
}

/**
 * Pure. Joins inventory against Notion on the composite key and emits one
 * changeset per row that needs attention. Never decides *why* something
 * changed and never writes prose — that is the adjudicator's job.
 */
export const reconcile = (input: ReconcileInput): ChangesetBundle => {
  const changesets: Changeset[] = [];
  const skipped: SkippedRow[] = [];

  const grouped = new Map<string, NotionRow[]>();
  for (const row of input.rows) {
    if (isUntracked(row)) {
      const contradiction = untrackedButActive(row);
      if (contradiction !== null) {
        skipped.push({ key: null, rowUrl: row.url, reason: contradiction });
      }
      continue;
    }
    if (row.syncKey === null || row.syncKey.trim() === "") {
      skipped.push({
        key: null,
        rowUrl: row.url,
        reason: `row has no ${NOTION.keyProperty} value; cannot be joined`,
      });
      continue;
    }
    const existing = grouped.get(row.syncKey) ?? [];
    existing.push(row);
    grouped.set(row.syncKey, existing);
  }

  const rowByKey = new Map<string, NotionRow>();
  /**
   * Keys the Hub already holds more than once. Their records get no `create`:
   * the skip already asks for a split, and a staging row would add a third.
   */
  const duplicatedKeys = new Set<string>();
  for (const [key, rows] of grouped) {
    const [only] = rows;
    if (rows.length === 1 && only !== undefined) {
      rowByKey.set(key, only);
      continue;
    }
    duplicatedKeys.add(key);
    for (const row of rows) {
      skipped.push({
        key,
        rowUrl: row.url,
        reason: `${rows.length} rows share this key; split them before syncing`,
      });
    }
  }

  const matchedKeys = new Set<string>();
  const siblingsByEntity = brazeSiblingsByEntity(
    input.inventory.records,
    rowByKey,
  );

  for (const record of input.inventory.records) {
    const row = rowByKey.get(record.key);

    if (duplicatedKeys.has(record.key)) {
      continue;
    }
    if (row === undefined) {
      changesets.push(
        creationFor(record, siblingsByEntity.get(record.entity) ?? null),
      );
      continue;
    }
    matchedKeys.add(record.key);

    const fields = [
      ...driftFields(record, row),
      ...cadenceTripwire(record, row, input.inventory.cadence),
    ];
    /**
     * A matched row is already keyed one-to-one, so it needs no sibling note
     * however many the sender has — the sibling that lacks a row raises it on
     * its own `create`. With nothing proposed, only the notes that stand on
     * their own are worth a changeset; the rest qualify a proposal.
     */
    const blocked =
      fields.length > 0
        ? blockers(record, null, row)
        : standaloneBlockers(record, row);
    if (fields.length > 0 || blocked !== null) {
      changesets.push({
        key: record.key,
        channel: record.channel,
        operation: "update",
        rowUrl: row.url,
        fields,
        reasoning: null,
        confidence: null,
        blocked,
      });
    }
  }

  for (const [key, row] of rowByKey) {
    if (matchedKeys.has(key)) {
      continue;
    }
    changesets.push({
      key,
      channel: row.channel,
      operation: "flag",
      rowUrl: row.url,
      fields: [],
      reasoning: null,
      confidence: null,
      blocked:
        "row has no counterpart in code; may be intentionally documented-but-dead",
    });
  }

  return {
    generatedAt: new Date().toISOString(),
    sourceShas: input.sourceShas,
    changesets,
    skipped,
    assertions: input.inventory.assertions,
    cadenceOff:
      "off" in input.inventory.cadence ? input.inventory.cadence.off : null,
  };
};

/**
 * `Key: N/A` marks a row a human deliberately excluded. Checked before grouping,
 * or every such row would collide on the literal key.
 */
const isUntracked = (row: NotionRow): boolean =>
  row.syncKey?.trim().toUpperCase() === NOTION.untrackedKey;

/**
 * The one thing still worth saying about an untracked row: it claims to be
 * reaching retailers, which nothing verifies.
 */
const untrackedButActive = (row: NotionRow): string | null =>
  row.fields["Active"] === true
    ? `row is marked ${NOTION.keyProperty} ${NOTION.untrackedKey} but Active is checked; ` +
      `an untracked row that claims to be reaching retailers is either missing its ` +
      `${NOTION.keyProperty} or has a stale Active`
    : null;

/** A Braze message reached through the same sender as the record in hand. */
interface Sibling {
  readonly key: string;
  /** The row documenting it, when one exists. */
  readonly rowUrl: string | null;
}

/**
 * Braze assets can hold several messages under one sender, and the Notion side
 * may not have a row for each yet. Braze records only: in-code variants of one
 * template are separate comms, not siblings.
 */
const brazeSiblingsByEntity = (
  records: readonly InventoryRecord[],
  rowByKey: ReadonlyMap<string, NotionRow>,
): Map<string, Sibling[]> => {
  const byEntity = new Map<string, Sibling[]>();
  for (const record of records) {
    if (record.source !== "braze") {
      continue;
    }
    const existing = byEntity.get(record.entity) ?? [];
    existing.push({
      key: record.key,
      rowUrl: rowByKey.get(record.key)?.url ?? null,
    });
    byEntity.set(record.entity, existing);
  }
  return byEntity;
};

const fieldChange = (
  record: InventoryRecord,
  field: string,
  change: Partial<Omit<ChangesetField, "field" | "variant">>,
): ChangesetField => ({
  field,
  variant: record.variant,
  old: null,
  new: null,
  disposition: "propose",
  citation: null,
  note: null,
  ...change,
});

const creationFor = (
  record: InventoryRecord,
  siblings: readonly Sibling[] | null,
): Changeset => ({
  key: record.key,
  channel: record.channel,
  operation: "create",
  rowUrl: null,
  fields: Object.entries(record.fields)
    .filter(([field]) => isDerivable(field))
    .map(([field, value]) =>
      fieldChange(record, field, {
        new: proposedValue(value),
        disposition: "auto",
        citation: value.citation,
      }),
    )
    .concat(editorialFields(record)),
  reasoning: null,
  confidence: null,
  blocked: blockers(record, siblings, null),
});

/**
 * The name, cadence, and liveness a new row needs. All three are `propose`,
 * which routes every create to the adjudicator; references/field-policy.md
 * explains why a create fills fields an update leaves alone.
 */
const editorialFields = (record: InventoryRecord): ChangesetField[] => [
  fieldChange(record, NOTION.titleProperty[record.channel], {
    new: descriptiveTitle(record),
    note: "derived from the identifier — rename it to whatever a reader would call this comm",
  }),
  fieldChange(record, "Cadence", {
    note:
      record.cadenceCallSites.length === 0
        ? "no cadence call site found; read the send path and describe when this fires"
        : `read ${record.cadenceCallSites
            .map((site) => `${site.path}:${site.line}`)
            .join(", ")} and describe when this fires`,
  }),
  fieldChange(record, "Active", {
    new: activeForNewRow(record),
    note: activeNote(record),
  }),
];

/**
 * Braze is settled by traffic. Code is settled by reading the logic, which is
 * the adjudicator's job, so null here means "not answerable from extraction",
 * never "leave it blank".
 */
const activeForNewRow = (record: InventoryRecord): boolean | null => {
  if (disablementEvidence(record) !== null) {
    return false;
  }
  return record.source === "braze" && isBrazeLive(record) ? true : null;
};

const activeNote = (record: InventoryRecord): string => {
  const disabled = disablementEvidence(record);
  if (disabled !== null) {
    return disabled;
  }
  if (record.source === "braze") {
    return isBrazeLive(record)
      ? brazeLiveNote(record)
      : "Braze asset shows no recent traffic; confirm before checking this";
  }
  return `${codeActiveEvidence(record)} — decide from the send path, and answer either way`;
};

/**
 * What extraction knows about a code-delivered comm's liveness, so the
 * adjudicator starts from facts. None of it is conclusive on its own.
 */
const codeActiveEvidence = (record: InventoryRecord): string => {
  const facts = [
    record.fields["CodeActive"]?.value === true
      ? "active = true in code"
      : null,
    record.joins["compiler"]?.value != null ? "has a template() binding" : null,
    record.joins["fetcher"]?.value != null ? "has a data fetcher" : null,
    record.cadenceCallSites.length > 0
      ? `${record.cadenceCallSites.length} scheduling call site(s)`
      : "no scheduling call site found",
  ].filter((fact) => fact !== null);
  return facts.join("; ");
};

/**
 * A readable name for a new row, for the adjudicator to improve. Braze rows get
 * the "(Braze)" suffix the Hub uses, since the same concept often has both a
 * code and a Braze row.
 */
const descriptiveTitle = (record: InventoryRecord): string => {
  const entity = titleWords(conceptOf(record));
  const variant = titleWords(record.variant ?? "");
  const named = sentenceCase(joinConcept(entity, variant));
  return record.source === "braze" ? `${named} (Braze)` : named;
};

/**
 * Entity and variant, without repeating whichever already contains the other.
 *
 * They overlap in both directions: `STATEMENT#payment_reminder` needs both
 * halves, `OVERDUE#payment_overdue` would otherwise read "Overdue payment
 * overdue", and `ELIGIBLE#eligible` would read "Eligible eligible".
 */
const joinConcept = (entity: string, variant: string): string => {
  if (variant === "") {
    return entity;
  }
  const a = entity.toLowerCase();
  const b = variant.toLowerCase();
  if (a.includes(b)) {
    return entity;
  }
  if (b.includes(a)) {
    return variant;
  }
  return `${entity} ${b}`;
};

/** The identifier with its scaffolding removed; the affixes live in config. */
const conceptOf = (record: InventoryRecord): string =>
  NOTION.titleAffixes.reduce(
    (name, affix) => name.replace(affix, ""),
    record.entity,
  );

const titleWords = (value: string): string =>
  value
    // A Braze variant is `email_ef9b53b0`; the hex says nothing to a reader.
    .replace(/^(email|sms)_[0-9a-f]+$/i, "")
    .replace(/([a-z0-9])([A-Z])/g, "$1 $2")
    .replace(/_/g, " ")
    .trim()
    .replace(/\s+/g, " ");

const ABBREVIATIONS = new Set<string>(NOTION.titleAbbreviations);

const sentenceCase = (value: string): string => {
  const words = value
    .toLowerCase()
    .split(" ")
    .filter((word) => word !== "")
    .map((word) => (ABBREVIATIONS.has(word) ? word.toUpperCase() : word));
  const [first, ...rest] = words;
  if (first === undefined) {
    return "";
  }
  const lead = ABBREVIATIONS.has(first.toLowerCase())
    ? first
    : first.charAt(0).toUpperCase() + first.slice(1);
  return [lead, ...rest].join(" ");
};

/**
 * The value to put in front of a human: the named form whenever derivation
 * produced one. Comparison still runs against the unnamed value.
 */
const proposedValue = (value: FieldValue): string | boolean | null =>
  normalizeForNotion(value.named ?? value.value);

const driftFields = (
  record: InventoryRecord,
  row: NotionRow,
): ChangesetField[] => {
  const fields: ChangesetField[] = [];

  /**
   * A row whose `Source` contradicts the record is reported through `blocked`,
   * not patched. Proposing a value here would both contradict that note and
   * bless a join the note says not to trust.
   */
  const distrusted = sourceDisagreement(record, row) !== null;

  for (const [field, value] of Object.entries(record.fields)) {
    if (!isDerivable(field)) {
      continue;
    }
    if (distrusted && field === NOTION.sourceProperty) {
      continue;
    }
    const current = row.fields[field] ?? null;
    const next = normalizeForNotion(value.value);
    if (next === null || equivalent(current, next, field)) {
      continue;
    }
    fields.push(
      fieldChange(record, field, {
        old: current,
        new: proposedValue(value),
        /**
         * `old` matching what we last knew is the safety property for an
         * unattended write. When Notion holds curated prose that no longer
         * matches code, the change becomes a proposal instead.
         */
        disposition: looksCurated(current) ? "propose" : "auto",
        citation: value.citation,
      }),
    );
  }

  fields.push(...activeFields(record, row));
  return fields;
};

/**
 * Asymmetric for code-delivered comms, which have no traffic signal, so only
 * disablement is derivable and Yes is never proposed. Symmetric for Braze,
 * where real entry traffic can settle Yes. references/field-policy.md.
 */
const activeFields = (
  record: InventoryRecord,
  row: NotionRow,
): ChangesetField[] => {
  const current = row.fields["Active"] ?? null;
  const disabled = disablementEvidence(record);

  if (disabled !== null) {
    return current === false
      ? []
      : [
          fieldChange(record, "Active", {
            old: current,
            new: false,
            citation: record.fields["CodeActive"]?.citation ?? null,
            note: disabled,
          }),
        ];
  }

  if (current !== true && isBrazeLive(record)) {
    return [
      fieldChange(record, "Active", {
        old: current,
        new: true,
        note: brazeLiveNote(record),
      }),
    ];
  }

  return [];
};

const disablementEvidence = (record: InventoryRecord): string | null => {
  if (record.fields["CodeActive"]?.value === false) {
    return "active = false in code";
  }
  if (record.channel === "emails" && record.joins["compiler"]?.value === null) {
    return "no template() binding, so nothing can compile this email";
  }
  if (record.fields["AssetArchived"]?.value === true) {
    return "Braze asset is archived";
  }
  if (record.fields["AssetDraft"]?.value === true) {
    return "Braze asset has never been launched";
  }
  if (record.fields["AssetEnabled"]?.value === false) {
    return "Braze asset is disabled";
  }
  if (record.fields["StepReachable"]?.value === false) {
    return "Braze message step is unreachable from the asset entry";
  }
  return null;
};

/**
 * Traffic can only settle `Active` when the asset holds a single message:
 * Braze counts entries per asset, so on a branching asset the count attributes
 * to none of the branches. An unknown count is not a count of one.
 */
const isBrazeLive = (record: InventoryRecord): boolean => {
  const entries = Number(record.fields["RecentEntries"]?.value ?? "0");
  return (
    record.fields["AssetEnabled"]?.value === true &&
    record.fields["AssetDraft"]?.value === false &&
    record.fields["AssetArchived"]?.value === false &&
    record.fields["StepReachable"]?.value !== false &&
    record.fields["AssetMessageCount"]?.value === "1" &&
    Number.isFinite(entries) &&
    entries > 0
  );
};

const brazeLiveNote = (record: InventoryRecord): string =>
  `Braze asset is live and took ${record.fields["RecentEntries"]?.value ?? "?"} entries in the recent window`;

/**
 * A live asset with unpublished edits pending is not what the API just
 * returned, so copy read from it cannot be trusted. Blocks the changeset rather
 * than syncing content that is not sending.
 */
const postLaunchDraftNote = (record: InventoryRecord): string | null =>
  record.fields["AssetHasPostLaunchDraft"]?.value === true
    ? "Braze asset has an unpublished post-launch draft; the copy read here is not what is currently sending"
    : null;

/**
 * Cadence is never derived. When a file that decides cadence changed, the row
 * is flagged with no `new` value and the Hub's current Cadence as `old`: the
 * question is whether the Hub's text still describes the logic, not what the
 * code used to say.
 */
const cadenceTripwire = (
  record: InventoryRecord,
  row: NotionRow,
  cadence: CadenceChanges,
): ChangesetField[] => {
  if ("off" in cadence || record.cadenceCallSites.length === 0) {
    return [];
  }
  const changed = new Set(cadence.paths);
  const touched = record.cadenceCallSites.filter((site) =>
    changed.has(site.path),
  );
  if (touched.length === 0) {
    return [];
  }
  return [
    fieldChange(record, "Cadence", {
      old: row.fields["Cadence"] ?? null,
      citation: touched[0] ?? null,
      note: `changed since backend ${cadence.since}`,
    }),
  ];
};

/** Everything that makes a changeset unsafe to apply as-is, joined for `blocked`. */
const blockers = (
  record: InventoryRecord,
  siblings: readonly Sibling[] | null,
  row: NotionRow | null,
): string | null => {
  const notes = [
    weakJoinNote(record),
    postLaunchDraftNote(record),
    copyUnresolvedNote(record),
    copyIrreducibleNote(record),
    row === null ? null : sourceMismatchNote(record, row),
    siblings === null ? null : siblingNote(record, siblings),
  ].filter((note) => note !== null);
  return notes.length === 0 ? null : notes.join("; ");
};

/**
 * The notes that matter on a row with nothing proposed: each says the row
 * cannot be trusted to agree, so staying quiet would read as agreement.
 */
const standaloneBlockers = (
  record: InventoryRecord,
  row: NotionRow,
): string | null => {
  const notes = [
    copyUnresolvedNote(record),
    sourceMismatchNote(record, row),
  ].filter((note) => note !== null);
  return notes.length === 0 ? null : notes.join("; ");
};

/** Copy the reader could not resolve is unknown, not in agreement with the Hub. */
const copyUnresolvedNote = (record: InventoryRecord): string | null => {
  const reason = record.fields["CopyUnresolved"]?.value;
  return typeof reason === "string" && reason !== ""
    ? `copy could not be resolved (${reason}), so it was not compared`
    : null;
};

/**
 * Tells a reader that this message is a branch of a canvas they may already
 * have documented, and points at the row.
 */
const siblingNote = (
  record: InventoryRecord,
  siblings: readonly Sibling[],
): string | null => {
  const others = siblings.filter((sibling) => sibling.key !== record.key);
  if (others.length === 0) {
    return null;
  }

  const documented = others.filter((sibling) => sibling.rowUrl !== null);
  const count = `${others.length} other Braze ${others.length === 1 ? "message" : "messages"}`;

  if (documented.length === 0) {
    return `sender also delivers ${count}, none documented yet`;
  }

  const links = documented
    .map((sibling) => `[${sibling.key}](${sibling.rowUrl ?? ""})`)
    .join(", ");
  const preamble =
    documented.length === others.length
      ? `sender also delivers ${links}, already documented`
      : `sender also delivers ${count}, ${documented.length} already documented (${links})`;
  return `${preamble} — confirm this is a distinct comm rather than a variant of that row`;
};

/**
 * Not standalone: nothing a human does makes this Liquid readable, so it
 * qualifies a proposal rather than reporting the same row on every run.
 */
const copyIrreducibleNote = (record: InventoryRecord): string | null => {
  const reason = record.fields["CopyIrreducible"]?.value;
  return typeof reason === "string" && reason !== ""
    ? `copy is ${reason}, so it was not compared`
    : null;
};

/**
 * The documented `Source` when it contradicts where the record actually came
 * from, else null. The only cross-check the automation has on the key itself.
 */
const sourceDisagreement = (
  record: InventoryRecord,
  row: NotionRow,
): string | null => {
  const documented = row.fields[NOTION.sourceProperty];
  if (typeof documented !== "string" || documented.trim() === "") {
    return null;
  }
  const expected = NOTION.sourceLabels[record.source];
  return comparable(documented) === comparable(expected) ? null : documented;
};

/** Reported rather than resolved: the likelier fault is the derived key. */
const sourceMismatchNote = (
  record: InventoryRecord,
  row: NotionRow,
): string | null => {
  const documented = sourceDisagreement(record, row);
  return documented === null
    ? null
    : `row says ${NOTION.sourceProperty} "${documented}" but this key resolves to a ` +
        `${NOTION.sourceLabels[record.source]}-delivered comm; the ${NOTION.keyProperty} is probably wrong, ` +
        `so treat the other fields on this row as unverified`;
};

/**
 * A weak join is only worth a human's attention when it determined a proposed
 * value; `frontendTemplate` feeds no documented field.
 */
const JOINS_AFFECTING_PROPOSALS = new Set(["compiler", "fetcher", "sender"]);

const weakJoinNote = (record: InventoryRecord): string | null => {
  const weak = Object.entries(record.joins).filter(
    ([name, join]) =>
      JOINS_AFFECTING_PROPOSALS.has(name) &&
      (join.strength === "fuzzy" || join.strength === "unmatched") &&
      !isKnownSpellingVariance(join),
  );
  if (weak.length === 0) {
    return null;
  }
  return weak
    .map(
      ([name, join]) =>
        `${name}: ${join.strength}${join.note ? ` (${join.note})` : ""}`,
    )
    .join("; ");
};

/**
 * The edit-distance tier accepts only a lone near-miss, in practice one name
 * spelled two ways, so its matches are not treated as blockers.
 */
const isKnownSpellingVariance = (join: Join): boolean =>
  join.strength === "fuzzy" && /spelling variant/i.test(join.note ?? "");

const normalizeForNotion = (
  value: string | boolean | null,
): string | boolean | null =>
  typeof value === "string" ? value.trim() : value;

/**
 * Fields whose Notion value is routinely a *superset* of the code value: a
 * human has appended the job handler, the consumer, a formatted phone number,
 * or a coverage note. Overwriting those strips the annotation, so containment
 * counts as equivalent for them.
 */
const ANNOTATED_FIELDS = new Set([
  "Handler / fetcher",
  "Template / compiler",
  "From",
]);

/**
 * Two values are equivalent when nothing a reader would notice differs:
 * transport encoding, typography, and placeholder naming are folded out.
 */
const equivalent = (
  a: string | boolean | null,
  b: string | boolean | null,
  field: string,
): boolean => {
  if (typeof a !== "string" || typeof b !== "string") {
    return a === b;
  }
  const left = comparable(a);
  const right = comparable(b);
  if (samePlaceholderShape(left, right)) {
    return true;
  }
  if (ANNOTATED_FIELDS.has(field)) {
    return alreadyStated(left, right);
  }
  return false;
};

/**
 * True when the Hub already states every fact the code contributes, so the
 * proposal would only delete human context. Checked per token, because the
 * annotation is often interleaved rather than appended.
 */
const alreadyStated = (current: string, proposed: string): boolean => {
  /**
   * An address is compared whole: tokenized, a short sending subdomain falls
   * below the three-character floor and a change of domain would go unseen.
   */
  const address = emailAddressIn(proposed);
  if (
    address !== null &&
    !current.toLowerCase().includes(address.toLowerCase())
  ) {
    return false;
  }

  const haystack = normalize(current);
  const tokens = proposed.split(/[^A-Za-z0-9]+/).filter((t) => t.length >= 3);
  if (tokens.length === 0) {
    return haystack.includes(normalize(proposed));
  }
  return tokens.every((token) => haystack.includes(token.toLowerCase()));
};

/**
 * Human-curated multi-variant prose — bullet lists, "Two variants…" preambles,
 * embedded `Subject:` labels. Overwriting these loses work, so a mismatch
 * becomes a proposal rather than an automatic write.
 */
const looksCurated = (value: string | boolean | null): boolean => {
  if (typeof value !== "string") {
    return false;
  }
  const text = fromNotionMarkdown(value);
  return (
    text.includes("•") ||
    text.includes("\n") ||
    /\b(variants?|based on)\b/i.test(text) ||
    EDITORIAL_FIELDS.some((field) => text.startsWith(`${field}:`))
  );
};
