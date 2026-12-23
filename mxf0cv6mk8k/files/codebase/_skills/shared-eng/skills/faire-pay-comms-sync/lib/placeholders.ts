/**
 * Backend strings carry positional placeholders (`{0}`); the Hub carries
 * readable ones (`{date}`). Comparison ignores placeholder names but keeps
 * their count and position, and proposals substitute a name derived from the
 * call site. references/field-policy.md.
 */

const PLACEHOLDER = /\{[^{}]*\}/g;

/**
 * Collapses every placeholder to `{}`, leaving surrounding text and placeholder
 * count intact. Two strings that differ only in how their placeholders are
 * named compare equal; a changed word, or a changed number of placeholders,
 * still differs.
 */
const normalizePlaceholders = (text: string): string =>
  text.replace(PLACEHOLDER, "{}");

/** True when two strings say the same thing modulo placeholder naming. */
export const samePlaceholderShape = (a: string, b: string): boolean =>
  normalizePlaceholders(a) === normalizePlaceholders(b);

/**
 * Tokens that appear in a call-site argument but describe plumbing rather than
 * the value, so they are skipped when choosing a name.
 */
const NOISE = new Set([
  "fetchedData",
  "emailData",
  "data",
  "dateFormatter",
  "moneyFormatter",
  "numberFormatter",
  "stringTranslator",
  "format",
  "formatted",
  "get",
  "toString",
  "name",
  "value",
  "let",
  "it",
]);

const FORMAT_CONSTANT = /^[A-Z][A-Z0-9_]*$/;

/**
 * A readable placeholder name for one argument expression.
 *
 * `fetchedData.formattedFinishSetupByDate` → `finishSetupByDate`
 * `dateFormatter.format(paymentDueAt, SHORT_DATE)` → `paymentDueAt`
 *
 * Returns null when nothing meaningful survives, so the caller keeps the
 * positional form rather than inventing a worse label.
 */
export const placeholderNameFor = (expression: string): string | null => {
  const tokens = expression
    .split(/[^A-Za-z0-9_]+/)
    .filter((token) => token !== "")
    .filter((token) => !NOISE.has(token))
    .filter((token) => !FORMAT_CONSTANT.test(token));

  const first = tokens[0];
  if (first === undefined) {
    return null;
  }

  const trimmed = first.replace(/^formatted/, "");
  const name = trimmed === "" ? first : trimmed;
  return `${name.charAt(0).toLowerCase()}${name.slice(1)}`;
};

/**
 * Substitutes derived names for positional placeholders. Indices with no
 * derived name keep their positional form, so a partial derivation degrades
 * rather than producing a misleading label.
 */
export const applyPlaceholderNames = (
  text: string,
  names: readonly (string | null)[],
): string =>
  text.replace(/\{(\d+)\}/g, (whole, index: string) => {
    const name = names[Number(index)];
    return name === undefined || name === null ? whole : `{${name}}`;
  });
