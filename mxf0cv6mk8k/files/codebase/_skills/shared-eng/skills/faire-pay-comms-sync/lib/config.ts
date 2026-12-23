/**
 * Every path the extractor reads. Paths are repo-relative; the repo roots come
 * from --backend / --frontend (or FAIRE_BACKEND_DIR / FAIRE_FRONTEND_DIR).
 *
 * The extractor resolves comms by *symbol* within these paths and asserts
 * minimum counts, so a moved file fails the run loudly instead of silently
 * producing an empty inventory. When an assertion trips, fix the path here.
 */
export const BACKEND = {
  emailTemplate:
    "core/core-email/core-email-api/src/main/kotlin/com/faire/email/EmailTemplate.kt",
  emailContacts:
    "core/core-email/core-email-api/src/main/kotlin/com/faire/email/EmailContacts.kt",
  fairePayModule:
    "backend/backend-payments/src/main/kotlin/com/faire/payments/faire_pay/BackendFairePayModule.kt",
  emailCompilerDir:
    "backend/backend-payments/src/main/kotlin/com/faire/email/faire_pay",
  notificationType:
    "core/core-retailers/core-retailers-api/src/main/kotlin/com/faire/retailers/notifications/RetailerUserNotificationType.kt",
  notificationFetcherDir:
    "backend/backend-retailers/src/main/kotlin/com/faire/retailers/notifications/data",
  /**
   * Guice modules declaring `BrazeEventConfiguration.builder<P>()
   *   .eventName(BrazeEventName.X).senderClass<Y>()`. Those bindings are not
   * confined to the Faire Pay module, so this is a set of directories to scan:
   * widen it rather than narrowing the scan.
   */
  brazeBindingScanDirs: [
    "backend/backend-payments/src/main/kotlin/com/faire/payments/faire_pay",
    "backend/backend-marketing-emails/src/main/kotlin/com/faire/email/marketing",
  ],
  brazeSenderScanDirs: [
    "backend/backend-payments/src/main/kotlin/com/faire/payments/faire_pay/braze",
    "backend/backend-marketing-emails/src/main/kotlin/com/faire/email/marketing/faire_pay",
  ],
  /**
   * Cadence is not extracted. These directories are scanned for the files that
   * *decide* cadence — the scheduled task, the selection query, and the job
   * handler branches — so reconcile can flag a row when any of them changes.
   */
  cadenceScanDirs: [
    "payments/src/main/kotlin/com/faire/payments/faire_pay",
    "backend/backend-payments/src/main/kotlin/com/faire/payments/faire_pay",
    "backend/backend-payments/backend-payments-persistence/src/main/kotlin/com/faire/faire_pay",
  ],
  stringFiles: [
    "backend/backend-payments/src/main/resources/backend_payments/strings_en.properties",
    "backend/backend-retailers/src/main/resources/backend_retailers/strings_en.properties",
    "backend/backend-emails/src/main/resources/backend_emails/strings_en.properties",
    "backend/backend-mobile/src/main/resources/backend_mobile/strings_en.properties",
    "core/core-localization/core-localization-api/src/main/resources/strings_en.properties",
  ],
} as const;

export const FRONTEND = {
  emailTemplateDir: "packages/email/email-server/src/emails/faire-pay",
} as const;

const SOURCE_LABELS = { code: "Code", braze: "Braze" } as const;

export const NOTION = {
  /**
   * Where each writing mode appends its dated toggle. `live` is the page the
   * pod reads, so `drySendResults` must never point at it: a run under review
   * would land in front of the pod as if it were real.
   */
  changeSetPage: {
    drySendResults: "3c72efb5c25a8041a1e9c0afd57f32a5",
    live: "3e62efb5c25a803da068e7fd8b83c091",
  },
  dataSources: {
    emails: "collection://e842efb5-c25a-83aa-bb49-87968696f91e",
    notifications: "collection://34f2efb5-c25a-8252-a043-87cb19062756",
    sms: "collection://ea12efb5-c25a-836c-9c5b-870b866806ed",
  },
  /** All three databases carry the composite key in a `Key` text property. */
  keyProperty: "Key",
  /**
   * A `Key` of `N/A` means "deliberately not tracked by this automation" — a
   * retired Braze campaign kept for the record, say. Distinct from an empty
   * `Key`, which means nobody has keyed the row yet and is worth reporting.
   */
  untrackedKey: "N/A",
  titleProperty: {
    emails: "Email",
    notifications: "Notification",
    sms: "SMS",
  },
  /**
   * A select on the **emails** database only, with options `Code` and `Braze`.
   * Emails are the one channel fed by both delivery paths; SMS is entirely
   * Braze today and notifications entirely code, so the column would carry no
   * information there.
   */
  sourceProperty: "Source",
  sourceLabels: SOURCE_LABELS,
  /**
   * Scaffolding stripped from an identifier before it becomes a row title, and
   * the abbreviations left upper-case when it is sentence-cased.
   *
   * Conventions rather than individual comms, and here rather than inline so
   * that a renamed prefix or a new abbreviation is a config edit. Both only
   * affect how a suggested title reads — the adjudicator rewrites it, and
   * nothing joins on it.
   */
  titleAffixes: [
    /^R_T_USA_\d+_/,
    /^FAIRE_PAY_/,
    /^FairePay/,
    /BrazeEventSender$/,
    /(Email)?Compiler$/,
  ],
  titleAbbreviations: ["ubo", "kyb", "kyc", "nmi", "apr", "scc", "sms"],
  /**
   * The database a run creates for each channel's new rows.
   *
   * `columns` mirror the Hub's schema in order, each with its Notion DDL type,
   * so a pasted row lands in the right column by name. `Screenshots` is in the
   * schema but never written: it is a file property, and no text value can
   * populate it.
   *
   * `viewConfigure` is the Notion view DSL copied from the corresponding view
   * in the Change Set page's "Templates" toggle — column order and sorts both —
   * so a staging table reads the way the Hub's does. `viewName` is set only
   * where the template's differs from Notion's default. `WRAP CELLS true` is
   * the one deliberate addition on all three: every channel has a long
   * free-text column, and an unwrapped table truncates exactly the copy a
   * reviewer is there to read.
   */
  staging: {
    emails: {
      title: "Faire Pay Emails",
      icon: "📧",
      columns: {
        Email: "TITLE",
        Key: "RICH_TEXT",
        Source: `SELECT('${SOURCE_LABELS.code}':blue, '${SOURCE_LABELS.braze}':purple)`,
        Subject: "RICH_TEXT",
        From: "RICH_TEXT",
        "Template / compiler": "RICH_TEXT",
        Active: "CHECKBOX",
        Cadence: "RICH_TEXT",
        Screenshots: "FILES",
      },
      viewName: "Quick reference",
      viewConfigure:
        'SHOW "Active", "Email", "Source", "From", "Subject", "Cadence", "Template / compiler", "Screenshots", "Key"; ' +
        'SORT BY "Active" DESC, "Source" ASC; WRAP CELLS true',
    },
    notifications: {
      title: "Faire Pay Notifications",
      icon: "🔔",
      columns: {
        Notification: "TITLE",
        Key: "RICH_TEXT",
        Message: "RICH_TEXT",
        Type: "RICH_TEXT",
        "Handler / fetcher": "RICH_TEXT",
        Active: "CHECKBOX",
        Cadence: "RICH_TEXT",
      },
      viewName: null,
      viewConfigure:
        'SHOW "Active", "Notification", "Message", "Cadence", "Handler / fetcher", "Type", "Key"; ' +
        'SORT BY "Active" DESC, "Notification" ASC; WRAP CELLS true',
    },
    sms: {
      title: "Faire Pay SMS",
      icon: "💬",
      columns: {
        SMS: "TITLE",
        Key: "RICH_TEXT",
        Message: "RICH_TEXT",
        From: "RICH_TEXT",
        "Template / compiler": "RICH_TEXT",
        Active: "CHECKBOX",
        Cadence: "RICH_TEXT",
      },
      viewName: null,
      viewConfigure:
        'SHOW "Active", "SMS", "Cadence", "From", "Message", "Template / compiler", "Key"; ' +
        "WRAP CELLS true",
    },
  },
} as const;

/**
 * `#pod-faire-pay-eng` — the public Faire Pay pod engineering channel in the
 * `faire-wholesale` workspace, and the only channel this automation posts to.
 * https://faire-wholesale.slack.com/archives/C07V8JU97N0
 */
export const SLACK_CHANNEL = "C07V8JU97N0";

/**
 * For message text only. `slack_send_message` takes standard Markdown, so
 * Slack's own `<#C07V8JU97N0>` channel-mention syntax renders literally through
 * it — the same trap as its `<url|label>` link syntax. Write the name instead.
 */
export const SLACK_CHANNEL_NAME = "#pod-faire-pay-eng";

export const SLACK_MAX_MESSAGE_CHARS = 5000;

/**
 * Minimum counts the extractor asserts. Set slightly below the current real
 * counts so ordinary additions do not trip them, but a broken path does.
 */
export const ASSERTIONS = {
  emailEnumEntries: 14,
  templateBindings: 14,
  emailCompilers: 14,
  notificationTypes: 10,
  notificationFetchers: 6,
  brazeEventBindings: 8,
  frontendTemplates: 12,
} as const;
