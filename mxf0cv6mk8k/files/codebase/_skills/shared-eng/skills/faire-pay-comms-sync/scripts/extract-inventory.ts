#!/usr/bin/env node
/**
 * Code -> inventory.json. No network: MCP-only sources (Notion, Braze, Slack)
 * are fetched by the orchestrator and passed in as files.
 *
 *   node scripts/extract-inventory.ts \
 *     --backend ../../backend --frontend ../../frontend \
 *     [--braze braze.json] [--since-backend <previous run's sha>] --out inventory.json
 *
 * Exits non-zero when an extraction assertion fails, so a moved source path
 * stops the run instead of producing an empty inventory that reads as "no drift".
 */
import { readFileSync, writeFileSync } from "node:fs";
import { resolve } from "node:path";

import { buildInventory } from "../lib/inventory.ts";
import type { BrazeMessage } from "../lib/types.ts";
import { parseArgs } from "./args.ts";

const main = (): number => {
  const args = parseArgs(process.argv.slice(2));
  const backend = resolve(
    args.string("backend") ??
      process.env["FAIRE_BACKEND_DIR"] ??
      "../../backend",
  );
  const frontend = resolve(
    args.string("frontend") ??
      process.env["FAIRE_FRONTEND_DIR"] ??
      "../../frontend",
  );
  const brazePath = args.string("braze");
  const outPath = args.string("out") ?? "inventory.json";

  const braze: BrazeMessage[] =
    brazePath === undefined ? [] : readBrazeFile(brazePath);

  if (brazePath === undefined) {
    process.stderr.write(
      "No --braze file given; SMS records will be absent from the inventory.\n",
    );
  }

  const inventory = buildInventory(
    { backend, frontend },
    braze,
    args.string("since-backend"),
  );
  writeFileSync(outPath, `${JSON.stringify(inventory, null, 2)}\n`);

  const byChannel = new Map<string, number>();
  for (const record of inventory.records) {
    byChannel.set(record.channel, (byChannel.get(record.channel) ?? 0) + 1);
  }
  process.stdout.write(
    `inventory: ${inventory.records.length} records (${[...byChannel]
      .map(([channel, count]) => `${channel} ${count}`)
      .join(", ")}) -> ${outPath}\n`,
  );

  process.stdout.write(
    "off" in inventory.cadence
      ? `cadence tripwire: OFF, ${inventory.cadence.off}\n`
      : `cadence tripwire: ${inventory.cadence.paths.length} cadence file(s) changed since backend ${inventory.cadence.since}\n`,
  );

  const failed = inventory.assertions.filter((a) => !a.ok);
  for (const assertion of inventory.assertions) {
    process.stdout.write(
      `  ${assertion.ok ? "ok  " : "FAIL"} ${assertion.name}: ${assertion.actual} (>= ${assertion.expectedAtLeast})\n`,
    );
  }

  const weak = inventory.records.flatMap((record) =>
    Object.entries(record.joins)
      .filter(
        ([, join]) =>
          join.strength === "fuzzy" || join.strength === "unmatched",
      )
      .map(
        ([name, join]) =>
          `  weak join  ${record.key} ${name}: ${join.strength} ${join.note ?? ""}`,
      ),
  );
  for (const line of weak) {
    process.stdout.write(`${line}\n`);
  }

  if (failed.length > 0) {
    process.stderr.write(
      `\n${failed.length} assertion(s) failed. A source path in lib/config.ts has probably moved.\n`,
    );
    return 1;
  }
  return 0;
};

/**
 * The Braze file is written by an agent, so its shape is not guaranteed. A
 * wrapped array (`{"messages": […]}`) is the likely mistake, and left unchecked
 * it surfaces as "messages is not iterable" from deep inside the extractor —
 * an expensive thing to debug when the orchestrator is mid-run.
 */
const readBrazeFile = (path: string): BrazeMessage[] => {
  const parsed: unknown = JSON.parse(readFileSync(path, "utf8"));
  if (Array.isArray(parsed)) {
    return parsed as BrazeMessage[];
  }
  const keys =
    parsed !== null && typeof parsed === "object"
      ? Object.keys(parsed).join(", ")
      : typeof parsed;
  throw new Error(
    `${path} must be a JSON array of Braze messages, got an object with keys: ${keys}. ` +
      `Write the array itself, not a wrapper.`,
  );
};

process.exit(main());
