export type Channel = "emails" | "notifications" | "sms";

/** How a join between two artifacts was established, so a weak join stays visible. */
export type MatchStrength = "exact" | "derived" | "fuzzy" | "unmatched";

export interface Citation {
  /** Repo-relative path, prefixed with the repo name: `backend/core/...`. */
  readonly path: string;
  readonly line: number;
}

export interface Join {
  readonly value: string | null;
  readonly strength: MatchStrength;
  readonly note?: string;
}

/**
 * One retailer-facing comm as it exists in code (and Braze) right now.
 * `key` is the composite identity that reconciliation joins on, and must match
 * the `Key` property in Notion.
 */
export interface InventoryRecord {
  readonly key: string;
  readonly channel: Channel;
  /**
   * Where the comm is delivered from. Both sources feed the emails and SMS
   * databases, so channel alone cannot distinguish them — and several checks
   * (notably the multi-message split warning) apply only to Braze.
   */
  readonly source: "code" | "braze";
  /** Enum value or sender class, depending on source. */
  readonly entity: string;
  /** Variant discriminator: string-key suffix, or Braze message step id. */
  readonly variant: string | null;
  readonly fields: Readonly<Record<string, FieldValue>>;
  /** Files whose change should mark this record's Cadence as possibly stale. */
  readonly cadenceCallSites: readonly Citation[];
  readonly joins: Readonly<Record<string, Join>>;
}

export interface FieldValue {
  readonly value: string | boolean | null;
  readonly citation: Citation | null;
  /**
   * Set on copy fields whose value carried positional placeholders. Holds the
   * value with names substituted from the call-site arguments, which is what a
   * proposal should show a human instead of `{0}`.
   */
  readonly named?: string;
}

export interface Inventory {
  readonly generatedAt: string;
  readonly sources: Readonly<Record<string, string>>;
  readonly records: readonly InventoryRecord[];
  readonly brazeSenders: readonly BrazeSenderSummary[];
  readonly cadence: CadenceChanges;
  readonly assertions: readonly Assertion[];
}

export type CadenceChanges =
  | { readonly since: string; readonly paths: readonly string[] }
  | { readonly off: string };

interface BrazeSenderSummary {
  readonly senderClass: string;
  readonly eventName: string;
  readonly tokens: readonly string[];
}

export interface Assertion {
  readonly name: string;
  readonly expectedAtLeast: number;
  readonly actual: number;
  readonly ok: boolean;
}

export interface NotionRow {
  readonly url: string;
  readonly channel: Channel;
  readonly syncKey: string | null;
  readonly fields: Readonly<Record<string, string | boolean | null>>;
}

/** Canvases nest messages under steps; campaigns hold them at the top level. */
type BrazeAssetKind = "canvas" | "campaign";

interface BrazeAsset {
  readonly kind: BrazeAssetKind;
  readonly id: string;
  readonly name: string;
  readonly tags: readonly string[];
  readonly enabled: boolean;
  readonly archived: boolean;
  readonly draft: boolean;
  /**
   * True when a live version has unpublished edits pending, which means the
   * content this API returned is *not* what is currently sending.
   */
  readonly hasPostLaunchDraft: boolean;
  readonly lastEntry: string | null;
  /** Entries over the last 14 days; null when not fetched. */
  readonly recentEntries: number | null;
  /**
   * Message steps in the whole asset as Braze reports it, not the ones emitted
   * here. Null when not counted, which keeps traffic from settling `Active`.
   */
  readonly messageCount: number | null;
}

export interface BrazeMessage {
  readonly asset: BrazeAsset;
  /** Null for campaigns, which have no step layer. */
  readonly stepId: string | null;
  readonly stepName: string | null;
  readonly messageId: string;
  readonly channel: string;
  readonly subject: string | null;
  readonly body: string;
  readonly from: readonly string[];
  readonly replyTo: string | null;
  readonly subscriptionGroupId: string | null;
  /** False when no path from the entry step reaches this message step. */
  readonly reachable: boolean;
  /** Decision-split branch labels traversed to reach this step. */
  readonly branchPath: readonly string[];
  /**
   * Property-bag tokens found in subject, preheader, body, or a referenced
   * content block. Canvases write `canvas_entry_properties.${token}`,
   * campaigns write `event_properties.${token}` — both are collected bare.
   */
  readonly entryPropertyTokens: readonly string[];
  /** Set when the copy lives in a Google Sheet rather than in Braze. */
  readonly connectedContent: ConnectedContent | null;
}

/**
 * Braze Connected Content pulls copy from a Google Sheet at send time, so the
 * message body holds `{{loc_string[N]}}` placeholders rather than text. The
 * real copy is resolved from the sheet.
 */
interface ConnectedContent {
  readonly spreadsheetId: string;
  readonly tabName: string;
  /** Resolved `loc_string` index → canonical-locale text. */
  readonly strings: Readonly<Record<string, string>>;
  /** `loc_string` index → the sheet's "Copy Type" (Subject Line, Heading, …). */
  readonly copyTypes?: Readonly<Record<string, string>>;
  /** Set when the sheet or tab could not be read. */
  readonly unresolved: string | null;
}

type Disposition = "auto" | "propose";

type Operation = "create" | "update" | "flag";

export interface ChangesetField {
  readonly field: string;
  /** Sub-path within a multi-variant prose field, e.g. a string-key suffix. */
  readonly variant: string | null;
  readonly old: string | boolean | null;
  readonly new: string | boolean | null;
  readonly disposition: Disposition;
  readonly citation: Citation | null;
  /** Context for the reviewer, from reconcile or the adjudicator. */
  readonly note: string | null;
}

export interface Changeset {
  readonly key: string;
  readonly channel: Channel;
  readonly operation: Operation;
  readonly rowUrl: string | null;
  readonly fields: readonly ChangesetField[];
  /** Set by the adjudicator. */
  readonly reasoning: string | null;
  readonly confidence: "high" | "medium" | "low" | null;
  /** Why the changeset is unsafe to apply as-is; reconcile and the verifier. */
  readonly blocked: string | null;
  /**
   * Set by the adjudicator when it concludes the proposal should not be acted
   * on at all — a deprecated enum, a soft-deleted notification type. A
   * dismissed changeset is dropped from the page and from the Slack counts.
   */
  readonly dismissed?: string;
  /** Set by the adjudicator to lead the Slack summary. */
  readonly highlight?: boolean;
}

export interface ChangesetBundle {
  readonly generatedAt: string;
  readonly sourceShas: Readonly<Record<string, string>>;
  readonly changesets: readonly Changeset[];
  readonly skipped: readonly SkippedRow[];
  readonly assertions: readonly Assertion[];
  readonly cadenceOff: string | null;
}

export interface SkippedRow {
  readonly key: string | null;
  readonly rowUrl: string | null;
  readonly reason: string;
}
