import { readFileSync } from "node:fs";

import { fromProperties } from "./text.ts";
import type { Citation } from "./types.ts";

interface StringEntry {
  readonly value: string;
  readonly citation: Citation;
}

/**
 * Faire Pay copy is spread across five `strings_en.properties` files. They are
 * merged into one lookup; a key defined twice is a real problem worth surfacing
 * rather than silently resolving, so duplicates are reported.
 */
export interface StringTable {
  readonly get: (key: string) => StringEntry | undefined;
  readonly duplicates: readonly string[];
  readonly size: number;
}

export const loadStringTable = (
  files: readonly { absolutePath: string; citationPath: string }[],
): StringTable => {
  const table = new Map<string, StringEntry>();
  const duplicates: string[] = [];

  for (const file of files) {
    const lines = readFileSync(file.absolutePath, "utf8").split("\n");
    lines.forEach((raw, index) => {
      const line = raw.trimStart();
      if (line === "" || line.startsWith("#") || line.startsWith("!")) {
        return;
      }
      const split = line.indexOf("=");
      if (split <= 0) {
        return;
      }
      const key = line.slice(0, split).trim();
      const value = unescapeProperties(line.slice(split + 1));
      if (table.has(key)) {
        duplicates.push(key);
      }
      table.set(key, {
        value,
        citation: { path: file.citationPath, line: index + 1 },
      });
    });
  }

  return {
    get: (key) => table.get(key),
    duplicates,
    size: table.size,
  };
};

const unescapeProperties = (value: string): string =>
  fromProperties(
    value
      .trim()
      .replace(/\\u([0-9a-fA-F]{4})/g, (_, hex: string) =>
        String.fromCharCode(Number.parseInt(hex, 16)),
      )
      .replace(/\\n/g, "\n")
      .replace(/\\:/g, ":")
      .replace(/\\=/g, "="),
  );
