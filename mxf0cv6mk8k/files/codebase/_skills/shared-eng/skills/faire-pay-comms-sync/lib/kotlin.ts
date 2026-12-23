import type { Citation } from "./types.ts";

interface EnumEntry {
  readonly name: string;
  readonly line: number;
  readonly params: Readonly<Record<string, { value: string; line: number }>>;
  readonly deprecated: boolean;
}

const ENUM_HEAD = /^(\s+)([A-Z][A-Z0-9_]*)\($/;
const PARAM = /^\s*([A-Za-z][A-Za-z0-9]*)\s*=\s*(.+?),?\s*$/;

/**
 * Parses top-level `NAME(\n  param = value,\n)` entries out of a Kotlin enum
 * file. Only entries whose parameters span their own lines are recognised,
 * which is the shape every FAIRE_PAY entry in EmailTemplate.kt and
 * RetailerUserNotificationType.kt uses.
 */
export const parseEnumEntries = (source: string): EnumEntry[] => {
  const lines = source.split("\n");
  const entries: EnumEntry[] = [];

  for (let i = 0; i < lines.length; i += 1) {
    const head = ENUM_HEAD.exec(lines[i] ?? "");
    if (head === null) {
      continue;
    }
    const indent = head[1] ?? "";
    const name = head[2] ?? "";
    const closer = `${indent}),`;
    const params: Record<string, { value: string; line: number }> = {};

    let j = i + 1;
    for (; j < lines.length; j += 1) {
      const line = lines[j] ?? "";
      if (line.startsWith(closer) || line === `${indent})`) {
        break;
      }
      const param = PARAM.exec(line);
      if (param !== null) {
        params[param[1] ?? ""] = {
          value: (param[2] ?? "").replace(/,$/, "").trim(),
          line: j + 1,
        };
      }
    }
    if (j >= lines.length) {
      continue;
    }

    entries.push({
      name,
      line: i + 1,
      params,
      deprecated: precedingAnnotations(lines, i).some((a) =>
        a.startsWith("@Deprecated"),
      ),
    });
    i = j;
  }

  return entries;
};

const precedingAnnotations = (
  lines: readonly string[],
  index: number,
): string[] => {
  const annotations: string[] = [];
  for (let i = index - 1; i >= 0; i -= 1) {
    const line = (lines[i] ?? "").trim();
    if (line === "" || line.startsWith("//")) {
      continue;
    }
    if (line.startsWith("@")) {
      annotations.push(line);
      continue;
    }
    break;
  }
  return annotations;
};

const TEMPLATE_BINDING =
  /template\(EmailTemplate\.([A-Z0-9_]+)\)\s*\.to<(\w+)>\(\)/g;

/** Extracts `template(EmailTemplate.X).to<YCompiler>()` bindings. */
export const parseTemplateBindings = (
  source: string,
  path: string,
): Map<string, { compiler: string; citation: Citation }> => {
  const { flat, cite } = flatten(source, path);
  const found = new Map<string, { compiler: string; citation: Citation }>();

  for (const match of flat.matchAll(TEMPLATE_BINDING)) {
    found.set(match[1] ?? "", {
      compiler: match[2] ?? "",
      citation: cite(match.index),
    });
  }
  return found;
};

const BRAZE_BINDING =
  /BrazeEventConfiguration\s*\.\s*builder<\w+>\(\)\s*\.\s*eventName\(BrazeEventName\.([A-Z0-9_]+)\)\s*\.\s*senderClass<(\w+)>\(\)/g;

export interface BrazeEventBinding {
  readonly eventName: string;
  readonly senderClass: string;
  readonly citation: Citation;
}

/**
 * The authoritative event-name → sender link; senders declare no event name of
 * their own.
 */
export const parseBrazeEventBindings = (
  source: string,
  path: string,
): BrazeEventBinding[] => {
  const { flat, cite } = flatten(source, path);
  return [...flat.matchAll(BRAZE_BINDING)].map((match) => ({
    eventName: match[1] ?? "",
    senderClass: match[2] ?? "",
    citation: cite(match.index),
  }));
};

const BRAZE_PROPERTY_FIELD = /BrazeEventProperties\s*\(\s*(\w+)\s*=/;

/**
 * The `BrazeEventProperties` field a sender populates. Its snake_case form is
 * the token Braze content references, so it is the code↔Braze join.
 */
export const parseBrazePropertyField = (source: string): string | null => {
  const match = BRAZE_PROPERTY_FIELD.exec(source.replace(/\s+/g, " "));
  return match?.[1] ?? null;
};

const STRING_KEY_PROPERTY = /stringKey\s*=\s*"([^"]+)"/g;
const TRANSLATOR_CALL = /stringTranslator\s*\.\s*get\s*\(/g;

export interface StringKeyReference {
  readonly key: string;
  readonly citation: Citation;
  /**
   * Argument expressions passed alongside the key, in order. These name the
   * values that fill `{0}`, `{1}`, … so a proposal can use a readable
   * placeholder instead of a positional one.
   */
  readonly args: readonly string[];
}

/** All localization keys referenced by a Kotlin file, in source order. */
export const parseStringKeys = (
  source: string,
  path: string,
): StringKeyReference[] => {
  const { flat, cite } = flatten(source, path);
  const out: StringKeyReference[] = [];

  for (const match of flat.matchAll(TRANSLATOR_CALL)) {
    const open = match.index + match[0].length;
    const args = readArgumentList(flat, open);
    if (args === null) {
      continue;
    }
    const key = /^"([^"]+)"$/.exec(args[0] ?? "")?.[1];
    if (key === undefined) {
      continue;
    }
    out.push({ key, citation: cite(match.index), args: args.slice(1) });
  }

  /**
   * Notifications build `StringProperties(stringKey = "…", arguments =
   * listOf(…))` instead, so their arguments are a sibling named parameter.
   */
  for (const match of flat.matchAll(STRING_KEY_PROPERTY)) {
    out.push({
      key: match[1] ?? "",
      citation: cite(match.index),
      args: readSiblingArguments(flat, match.index + match[0].length),
    });
  }

  return out.sort((a, b) => a.citation.line - b.citation.line);
};

const ARGUMENTS_PARAMETER = /^\s*,\s*arguments\s*=\s*listOf\s*\(/;

/**
 * Reads `arguments = listOf(…)` when it immediately follows `stringKey = "…"`
 * in the same constructor call. Scoped to the adjacent parameter on purpose: a
 * broader search would pick up an unrelated `listOf` further down the file and
 * attach the wrong names to the copy.
 */
const readSiblingArguments = (
  flat: string,
  from: number,
): readonly string[] => {
  const header = ARGUMENTS_PARAMETER.exec(flat.slice(from));
  if (header === null) {
    return [];
  }
  return readArgumentList(flat, from + header[0].length) ?? [];
};

/**
 * Splits a call's arguments on top-level commas, respecting nested parens,
 * brackets, and string literals. Needed because arguments are themselves calls:
 * `dateFormatter.format(paymentDueAt, SHORT_DATE)` is one argument, not two.
 */
const readArgumentList = (flat: string, openIndex: number): string[] | null => {
  const args: string[] = [];
  let depth = 1;
  let current = "";
  let inString = false;

  for (let i = openIndex; i < flat.length; i += 1) {
    const char = flat[i] ?? "";

    if (inString) {
      current += char;
      if (char === '"' && flat[i - 1] !== "\\") {
        inString = false;
      }
      continue;
    }
    if (char === '"') {
      inString = true;
      current += char;
      continue;
    }
    if (char === "(" || char === "[" || char === "{") {
      depth += 1;
    } else if (char === ")" || char === "]" || char === "}") {
      depth -= 1;
      if (depth === 0) {
        if (current.trim() !== "") {
          args.push(current.trim());
        }
        return args;
      }
    }
    if (char === "," && depth === 1) {
      args.push(current.trim());
      current = "";
      continue;
    }
    current += char;
  }
  return null;
};

/** The line a class is declared on. */
export const parseClassDeclarationLine = (
  source: string,
  className: string,
): number | null => {
  const lines = source.split("\n");
  const pattern = new RegExp(`\\b(class|object|interface)\\s+${className}\\b`);
  for (let i = 0; i < lines.length; i += 1) {
    if (pattern.test(lines[i] ?? "")) {
      return i + 1;
    }
  }
  return null;
};

const CONTACT =
  /val\s+([A-Z][A-Z0-9_]*)\s*=\s*create\(\s*name\s*=\s*"([^"]*)"\s*,\s*email\s*=\s*"([^"]*)"/g;

export const parseEmailContacts = (
  source: string,
  path: string,
): Map<string, { email: string; citation: Citation }> => {
  const lineOf = lineIndexer(source);
  const contacts = new Map<string, { email: string; citation: Citation }>();
  for (const match of source.matchAll(CONTACT)) {
    contacts.set(match[1] ?? "", {
      email: match[3] ?? "",
      citation: { path, line: lineOf(match.index) },
    });
  }
  return contacts;
};

const lineIndexer = (source: string) => {
  const starts: number[] = [0];
  for (let i = 0; i < source.length; i += 1) {
    if (source[i] === "\n") {
      starts.push(i + 1);
    }
  }
  return (offset: number): number => {
    let low = 0;
    let high = starts.length - 1;
    while (low < high) {
      const mid = Math.ceil((low + high) / 2);
      if ((starts[mid] ?? 0) <= offset) {
        low = mid;
      } else {
        high = mid - 1;
      }
    }
    return low + 1;
  };
};

/**
 * The source with every whitespace run collapsed to one space, since the
 * constructs parsed here are wrapped whenever their names get long, and a way
 * back from an offset in that text to a citation in the original.
 */
const flatten = (source: string, path: string) => {
  const lineOf = lineIndexer(source);
  const offsets = flatToOriginalOffsets(source);
  return {
    flat: source.replace(/\s+/g, " "),
    cite: (offset: number): Citation => ({
      path,
      line: lineOf(offsets[offset] ?? 0),
    }),
  };
};

/**
 * Maps each offset in the whitespace-collapsed string back to its offset in the
 * original, so a match found in the flattened text still yields a real line.
 */
const flatToOriginalOffsets = (source: string): number[] => {
  const offsets: number[] = [];
  let inRun = false;
  for (let i = 0; i < source.length; i += 1) {
    const isSpace = /\s/.test(source[i] ?? "");
    if (isSpace) {
      if (!inRun) {
        offsets.push(i);
        inRun = true;
      }
      continue;
    }
    inRun = false;
    offsets.push(i);
  }
  return offsets;
};
