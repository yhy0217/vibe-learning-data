#!/usr/bin/env node
/**
 * changesets.json -> the byte-exact Notion toggle body and Slack message.
 *
 *   node scripts/form-payload.ts --changesets changesets.json \
 *     [--mode dry|dry-send-results|live] [--date YYYY-MM-DD] [--out payload.json]
 *
 * Renders only. It cannot write to Notion or post to Slack — both are MCP-only,
 * so the orchestrator performs those calls. `--mode` is therefore a label on
 * the output, not a hard gate; the gate lives in SKILL.md and in whether
 * the automation prompt's first line is exactly one of the mode tokens.
 */
import { readFileSync, writeFileSync } from "node:fs";

import {
  changeSetUrl,
  formPayload,
  unresolvedActive,
  type Payload,
  type RunMode,
} from "../lib/payload.ts";
import type { ChangesetBundle } from "../lib/types.ts";
import { parseArgs } from "./args.ts";

const main = (): number => {
  const args = parseArgs(process.argv.slice(2));
  const bundlePath = args.string("changesets") ?? "changesets.json";
  const mode = resolveMode(args.string("mode"));
  const runDate = args.string("date") ?? new Date().toISOString().slice(0, 10);

  const bundle: ChangesetBundle = JSON.parse(readFileSync(bundlePath, "utf8"));
  const payload = formPayload(bundle, { mode, runDate });

  const outPath = args.string("out");
  if (outPath !== undefined) {
    writeFileSync(outPath, `${JSON.stringify(payload, null, 2)}\n`);
  }

  process.stdout.write(
    [
      `=== ${BANNERS[mode]} ===`,
      "",
      `--- NOTION: ${
        payload.notion.deliverTo === "change-set"
          ? "append"
          : "suppressed. Would append"
      } under toggle "${payload.notion.toggleTitle}" on ${changeSetUrl(mode)}`,
      "--- (merge into an existing toggle for this date; never create a second one)",
      "",
      payload.notion.markdown,
      "",
      ...slackSection(payload),
      "",
      ...unresolvedActiveWarning(payload),
      payload.empty
        ? "--- Nothing to report. In live mode, post nothing and append nothing."
        : "--- End of payload.",
      "",
    ].join("\n"),
  );

  return 0;
};

const unresolvedActiveWarning = (payload: Payload): string[] => {
  const keys = unresolvedActive(payload);
  if (keys.length === 0) {
    return [];
  }
  return [
    `--- WARNING: ${keys.length} new row(s) have no Active decision; they would paste unchecked.`,
    "--- The adjudicator must answer Active for every create. Re-run step 7 for:",
    ...keys.map((key) => `---   ${key}`),
    "",
  ];
};

const BANNERS: Record<RunMode, string> = {
  dry: "DRY RUN — DO NOT WRITE OR POST",
  "dry-send-results":
    "DRY RUN, SEND RESULTS — APPEND TO THE CHANGE SET AND DM; DO NOT POST TO THE CHANNEL",
  live: "LIVE",
};

/**
 * Prints the text that will actually be delivered, so what a reviewer reads is
 * what gets sent. In `dry-send-results` that is the DM, header included.
 */
const slackSection = (payload: Payload): string[] => {
  switch (payload.slack.deliverTo) {
    case "channel":
      return [
        `--- SLACK: channel ${payload.slack.channel}`,
        "",
        payload.slack.text,
      ];
    case "authed-user-dm":
      return [
        "--- SLACK: DM to the Slack MCP's authenticated user (resolve the id at run time;",
        `--- never post to channel ${payload.slack.channel} in this mode)`,
        "",
        payload.slack.dmText ?? payload.slack.text,
      ];
    default:
      return [
        `--- SLACK: suppressed. Would post to channel ${payload.slack.channel}`,
        "",
        payload.slack.text,
      ];
  }
};

/**
 * An unrecognised `--mode` is fatal rather than treated as dry. Failing closed
 * would be safe but silent: the operator asked for a specific mode, and a typo
 * that quietly downgrades the run looks like the automation simply not working.
 *
 * `dry-slack` is accepted as the former name of `dry-send-results`, for that
 * same reason — an automation still configured with the old token would
 * otherwise drop to a plain dry run and merely appear to have stopped working.
 */
const resolveMode = (mode: string | undefined): RunMode => {
  if (mode === undefined) {
    return "dry";
  }
  if (mode === "dry" || mode === "dry-send-results" || mode === "live") {
    return mode;
  }
  if (mode === "dry-slack") {
    return "dry-send-results";
  }
  throw new Error(
    `unknown --mode "${mode}"; expected one of dry, dry-send-results, live`,
  );
};

process.exit(main());
