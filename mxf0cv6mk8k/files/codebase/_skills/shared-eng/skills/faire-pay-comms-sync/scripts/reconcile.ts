#!/usr/bin/env node
/**
 * inventory.json + notion.json -> changesets.json
 *
 *   node scripts/reconcile.ts \
 *     --inventory inventory.json --notion notion.json \
 *     [--sha-backend abc --sha-frontend def] --out changesets.json
 *
 * Pure set arithmetic. The model never computes a diff; it only adjudicates
 * what this script could not answer.
 */
import { readFileSync, writeFileSync } from "node:fs";

import { reconcile } from "../lib/reconcile.ts";
import type { Inventory, NotionRow } from "../lib/types.ts";
import { parseArgs } from "./args.ts";

const main = (): number => {
  const args = parseArgs(process.argv.slice(2));
  const inventoryPath = args.string("inventory") ?? "inventory.json";
  const notionPath = args.string("notion") ?? "notion.json";
  const outPath = args.string("out") ?? "changesets.json";

  const inventory: Inventory = JSON.parse(readFileSync(inventoryPath, "utf8"));
  const rows: NotionRow[] = JSON.parse(readFileSync(notionPath, "utf8"));

  const sourceShas: Record<string, string> = {};
  const backendSha = args.string("sha-backend");
  const frontendSha = args.string("sha-frontend");
  if (backendSha !== undefined) {
    sourceShas["backend"] = backendSha;
  }
  if (frontendSha !== undefined) {
    sourceShas["frontend"] = frontendSha;
  }

  const bundle = reconcile({ inventory, rows, sourceShas });
  writeFileSync(outPath, `${JSON.stringify(bundle, null, 2)}\n`);

  const counts = { create: 0, update: 0, flag: 0 };
  for (const changeset of bundle.changesets) {
    counts[changeset.operation] += 1;
  }
  /**
   * Must match SKILL.md step 7, which delegates anything with a
   * `propose` field **or** a non-null `blocked`.
   */
  const proposed = bundle.changesets.filter((changeset) =>
    changeset.fields.some((field) => field.disposition === "propose"),
  );
  const blocked = bundle.changesets.filter(
    (changeset) => changeset.blocked !== null,
  );
  const needsAdjudication = new Set([...proposed, ...blocked]).size;

  process.stdout.write(
    `changesets: ${counts.create} create, ${counts.update} update, ${counts.flag} flag, ` +
      `${bundle.skipped.length} skipped -> ${outPath}\n` +
      `${needsAdjudication} changeset(s) need adjudication ` +
      `(${proposed.length} with a proposed field, ${blocked.length} blocked) ` +
      `-- send all of them to the adjudicator\n` +
      `cadence tripwire: ${bundle.cadenceOff === null ? "on" : `OFF, ${bundle.cadenceOff}`}\n`,
  );

  return 0;
};

process.exit(main());
