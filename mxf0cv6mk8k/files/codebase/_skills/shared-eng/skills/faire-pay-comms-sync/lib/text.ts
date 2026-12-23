/**
 * Every character Notion-flavoured Markdown reserves, per its spec, plus the
 * few it escapes in practice that the spec omits (`(`, `)`, `#`, `_`).
 */
const RESERVED = "\\*~`$[]<>{}|^()#_";

const RESERVED_CLASS = `[${RESERVED.replace(/[\\\]^-]/g, "\\$&")}]`;

const RESERVED_ESCAPE = new RegExp(`\\\\(${RESERVED_CLASS})`, "g");

/**
 * Notion's MCP returns Notion-flavoured Markdown, not plain text. Braces are
 * backslash-escaped, bare emails and URLs come back auto-linked, newlines may
 * be `<br>`, and emphasis is marked up. None of that is content.
 */
export const fromNotionMarkdown = (value: string): string =>
  value
    // [text](url) where the label and target are the same thing
    .replace(/\[([^\]]+)\]\(mailto:([^)]+)\)/g, (_, label: string) => label)
    .replace(
      /\[([^\]]+)\]\(([^)]+)\)/g,
      (whole, label: string, href: string) =>
        label.trim() === href.trim() ? label : whole,
    )
    .replace(/<br\s*\/?>/gi, "\n")
    .replace(RESERVED_ESCAPE, "$1")
    .replace(/\*\*([^*]+)\*\*/g, "$1")
    .replace(/(^|\s)\*([^*]+)\*(?=\s|$)/g, "$1$2");

/**
 * Java `.properties` values destined for `MessageFormat` escape a literal
 * apostrophe by doubling it, so `You''re` is `You're`. Left alone it reads as a
 * typo the automation is trying to introduce.
 */
export const fromProperties = (value: string): string =>
  value.replace(/''/g, "'");

/**
 * Typographic variants that mean the same thing to a reader. Faire's strings
 * mix them freely — `You''re` in one file, `You’ve` in another, `isn't` in
 * Notion against `isn’t` in code — and none of those differences are worth a
 * human's attention.
 */
export const foldTypography = (value: string): string =>
  value
    .replace(/[\u2018\u2019\u201B\u02BC]/g, "'")
    .replace(/[\u201C\u201D\u201F]/g, '"')
    .replace(/[\u2010-\u2015]/g, "-")
    .replace(/\u2026/g, "...")
    .replace(/\u00A0/g, " ");

const collapseWhitespace = (value: string): string =>
  value.replace(/\s+/g, " ").trim();

/**
 * The comparison form: everything that is not content removed. Used only to
 * decide whether two values differ, never to produce a proposal.
 */
export const comparable = (value: string): string =>
  collapseWhitespace(foldTypography(fromNotionMarkdown(value)));

/**
 * Reduces Braze Liquid to readable copy, or returns null when it cannot be
 * reduced faithfully.
 *
 * The common shape is a run of `{% assign %}` directives that name entry
 * properties, followed by prose interpolating them:
 *
 *   {% assign new_limit = {{canvas_entry_properties.${…}.new_limit}} %}
 *   We've increased your Faire Pay credit limit to {{new_limit}}
 *
 * Dropping the directives and unwrapping `{{var}}` to `{var}` gives copy that
 * compares cleanly against the Hub's `{newLimit}`.
 *
 * Anything with control flow or an external content block is **not** reducible:
 * `{% if fname … %}{{fname}}, your{% else %}Your{% endif %}` would flatten to
 * "{fname}, yourYour", and `{{content_blocks.${x}}}` hides arbitrary text. In
 * those cases null is returned so nothing is proposed, because a wrong subject
 * is worse than an absent one.
 */
export const reduceLiquid = (value: string): string | null => {
  if (
    /\{%\s*(if|elsif|else|endif|unless|endunless|for|endfor|capture|case|when)\b/i.test(
      value,
    )
  ) {
    return null;
  }
  if (/content_blocks\./.test(value)) {
    return null;
  }

  const withoutDirectives = value.replace(/\{%[^%]*%\}/g, "");
  if (/\{%|%\}/.test(withoutDirectives)) {
    return null;
  }

  const interpolated = withoutDirectives.replace(
    /\{\{\s*([^{}|]+?)\s*\}\}/g,
    (_, expression: string) => `{${lastSegment(expression)}}`,
  );

  // A surviving brace pair means something more complex than a plain variable.
  if (/\{\{|\}\}/.test(interpolated)) {
    return null;
  }

  const cleaned = interpolated
    .split("\n")
    .map((line) => line.trim())
    .filter((line) => line !== "")
    .join("\n");

  return cleaned === "" ? null : cleaned;
};

/** `canvas_entry_properties.${x}.new_limit` → `new_limit`; `fname` → `fname`. */
const lastSegment = (expression: string): string => {
  const parts = expression.replace(/\$\{[^}]*\}/g, "").split(".");
  const tail =
    parts.reverse().find((part) => /[A-Za-z0-9_]/.test(part)) ?? expression;
  return tail.replace(/[^A-Za-z0-9_]/g, "");
};

/** True when the value still looks like unreduced Liquid or a Braze tag. */
export const looksLikeLiquid = (value: string): boolean =>
  /\{%|\{\{|content_blocks\./.test(value);

/**
 * Escapes content — copy and agent-written prose — about to be interpolated
 * into Notion markdown, where one unbalanced backtick can swallow the rest of
 * an entry. Never apply it to our own markup, or inside a code span: the
 * spec's backslash escaping does not apply there, so an escape would show.
 */
export const escapeNotionMarkdown = (value: string): string =>
  value.replace(RESERVED_CHARACTER, "\\$&");

const RESERVED_CHARACTER = new RegExp(RESERVED_CLASS, "g");

const MARKDOWN_LINK = /\[[^\]]*\]\([^)]*\)/g;

/**
 * The same escaping, but leaving well-formed `[label](url)` links alone.
 *
 * Two kinds of link have to survive: the ones this automation builds — the
 * sibling note links a documented row — and the ones Notion hands back, since
 * a value read from the Hub may already be an auto-linked address. Escaping
 * either would turn a working link into visible punctuation.
 */
export const escapeNotionProse = (value: string): string => {
  let out = "";
  let cursor = 0;
  for (const match of value.matchAll(MARKDOWN_LINK)) {
    out += escapeNotionMarkdown(value.slice(cursor, match.index));
    out += match[0];
    cursor = match.index + match[0].length;
  }
  return out + escapeNotionMarkdown(value.slice(cursor));
};

const EMAIL_ADDRESS = /[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}/;

/** The first email address in a string, or null. */
export const emailAddressIn = (value: string): string | null =>
  EMAIL_ADDRESS.exec(value)?.[0] ?? null;
