import type { Join, MatchStrength } from "./types.ts";

/** Lowercased, alphanumerics only — comparable across SCREAMING_SNAKE, camel, kebab. */
export const normalize = (value: string): string =>
  value.toLowerCase().replace(/[^a-z0-9]/g, "");

export const stripAffixes = (
  value: string,
  prefixes: readonly string[],
  suffixes: readonly string[],
): string => {
  let out = value;
  for (const prefix of prefixes) {
    if (out.startsWith(prefix)) {
      out = out.slice(prefix.length);
    }
  }
  for (const suffix of suffixes) {
    if (out.endsWith(suffix)) {
      out = out.slice(0, -suffix.length);
    }
  }
  return out;
};

export const camelToSnake = (value: string): string =>
  value
    .replace(/([a-z0-9])([A-Z])/g, "$1_$2")
    .replace(/([A-Z]+)([A-Z][a-z])/g, "$1_$2")
    .toLowerCase();

/**
 * Resolves one candidate against a pool, reporting how the match was made so a
 * weak join is visible downstream instead of being presented as fact.
 *
 * Order is deliberate: an exact normalized match beats a derived one, which
 * beats containment. Ambiguous containment is reported as unmatched rather than
 * picking arbitrarily.
 */
export const resolveJoin = <T>(
  candidates: readonly T[],
  nameOf: (candidate: T) => string,
  target: string,
  derivations: readonly string[] = [],
): { match: T | null; join: Join } => {
  const wanted = normalize(target);
  const hit = (match: T, strength: MatchStrength, note?: string) => ({
    match,
    join: {
      value: nameOf(match),
      strength,
      ...(note === undefined ? {} : { note }),
    },
  });

  const exact = only(candidates.filter((c) => normalize(nameOf(c)) === wanted));
  if (exact !== undefined) {
    return hit(exact, "exact");
  }

  for (const derivation of derivations) {
    const derived = only(
      candidates.filter((c) => normalize(nameOf(c)) === normalize(derivation)),
    );
    if (derived !== undefined) {
      return hit(derived, "derived", `matched via ${derivation}`);
    }
  }

  const contained = candidates.filter((c) =>
    overlaps(normalize(nameOf(c)), wanted),
  );
  const substring = only(contained);
  if (substring !== undefined) {
    return hit(substring, "fuzzy", `substring match against ${target}`);
  }

  /**
   * Containment bridges a prefix or suffix but never a *substitution*, so one
   * name spelled two ways defeats every substring test. A small edit distance
   * catches it while still refusing to choose between two near-misses.
   */
  const near = only(
    candidates.filter(
      (c) => editDistance(normalize(nameOf(c)), wanted) <= maxEdits(wanted),
    ),
  );
  if (near !== undefined) {
    return hit(near, "fuzzy", `spelling variant of ${target}`);
  }

  return {
    match: null,
    join: {
      value: null,
      strength: "unmatched",
      note:
        contained.length > 1
          ? `ambiguous: ${contained.map(nameOf).join(", ")}`
          : `no candidate for ${target}`,
    },
  };
};

const only = <T>(list: readonly T[]): T | undefined =>
  list.length === 1 ? list[0] : undefined;

/**
 * Containment alone is too loose: a short name is a prefix of many longer ones,
 * so `statement` would match `statement_payment`, `statement_available`, and
 * `statement_ready` indiscriminately. Requiring the shorter string to cover most
 * of the longer keeps genuine abbreviations (`fallback_instrument_charged` inside
 * `inform_fallback_instrument_charged`) and rejects bare prefixes.
 */
const MIN_OVERLAP_RATIO = 0.7;

/**
 * Scales with length so short names are not matched to each other: two edits on
 * a 24-character class name is a spelling variant, two edits on a 6-character
 * one is a different word.
 */
const maxEdits = (wanted: string): number =>
  wanted.length >= 16 ? 2 : wanted.length >= 10 ? 1 : 0;

const editDistance = (a: string, b: string): number => {
  if (a === b) {
    return 0;
  }
  let previous = Array.from({ length: b.length + 1 }, (_, i) => i);
  for (let i = 1; i <= a.length; i += 1) {
    const current = [i, ...new Array<number>(b.length).fill(0)];
    for (let j = 1; j <= b.length; j += 1) {
      const substitution =
        (previous[j - 1] ?? 0) + (a[i - 1] === b[j - 1] ? 0 : 1);
      current[j] = Math.min(
        substitution,
        (previous[j] ?? 0) + 1,
        (current[j - 1] ?? 0) + 1,
      );
    }
    previous = current;
  }
  return previous[b.length] ?? Number.MAX_SAFE_INTEGER;
};

const overlaps = (candidate: string, wanted: string): boolean => {
  if (candidate === "" || wanted === "") {
    return false;
  }
  if (!candidate.includes(wanted) && !wanted.includes(candidate)) {
    return false;
  }
  const shorter = Math.min(candidate.length, wanted.length);
  const longer = Math.max(candidate.length, wanted.length);
  return shorter / longer >= MIN_OVERLAP_RATIO;
};

/** Composite row identity, carried in every database's `Key` property. */
export const compositeKey = (entity: string, variant: string | null): string =>
  variant === null || variant === "" ? entity : `${entity}#${variant}`;

/**
 * The variant id for an in-code comm: the localization key with its namespace
 * and trailing `.text`/`.subject` removed, dots normalized to underscores, and
 * any leading echo of the entity's own name stripped.
 *
 * The echo strip turns
 * `retailer_user_notification.faire_pay_payment_failed_generic.text` into
 * `generic` rather than repeating the enum. When stripping would leave nothing
 * — a single-variant comm whose key *is* the entity name — the entity tail is
 * kept, so every row has a non-empty variant and adding a second variant later
 * never forces an existing key to change.
 */
export const variantFromStringKey = (
  stringKey: string,
  namespacePrefix: string,
  entityName: string,
): string => {
  const withoutNamespace = stringKey.startsWith(namespacePrefix)
    ? stringKey.slice(namespacePrefix.length)
    : stringKey;
  const candidate = withoutNamespace
    .replace(/\.(text|subject)$/, "")
    .replace(/[.]/g, "_")
    .replace(/^_+/, "")
    /**
     * Notification keys repeat the product name (`faire_pay_payment_failed_…`)
     * while email keys do not, because the email namespace already carries it.
     * Dropping it here lets one rule serve both.
     */
    .replace(/^faire_pay_/, "");

  const echo = entityTail(entityName);
  if (echo === "" || candidate === echo) {
    return candidate;
  }
  return candidate.startsWith(`${echo}_`)
    ? candidate.slice(echo.length + 1)
    : candidate;
};

/**
 * `R_T_USA_2405_FAIRE_PAY_STATEMENT` → `statement`,
 * `FAIRE_PAY_PAYMENT_FAILED` → `payment_failed`. Also the variant of last
 * resort: a comm whose copy is not built from a localization key still needs a
 * non-empty variant so its key does not have to change when one appears.
 */
export const entityTail = (entityName: string): string =>
  entityName
    .replace(/^R_T_USA_\d+_FAIRE_PAY_/, "")
    .replace(/^RetailerUserNotificationType\./, "")
    .replace(/^FAIRE_PAY_/, "")
    .toLowerCase();

/**
 * The Braze message identity. The asset id stays out of the key, so rebuilding
 * an asset does not churn every row under it.
 */
export const brazeVariant = (channel: string, messageId: string): string =>
  `${channel}_${messageId.split("-")[0] ?? messageId}`;

/**
 * The token the naming convention predicts. A fallback only: senders often set
 * a field the convention does not predict.
 */
export const brazeTokenForSender = (senderClass: string): string =>
  `${camelToSnake(stripAffixes(senderClass, [], ["BrazeEventSender"]))}_data`;
