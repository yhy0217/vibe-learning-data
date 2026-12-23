import { readFileSync } from "node:fs";
import type { ExtensionAPI } from "@earendil-works/pi-coding-agent";
import { Type } from "typebox";
import { parseCutCards } from "../src/cards.ts";
import {
  buildFindingsFile,
  writeFindingsFile,
  writeRequestedFindings,
} from "../src/findings.ts";
import { loadRunConfig } from "../src/run-config.ts";
import { writeSelectionFile } from "../src/selection-file.ts";
import { BASH_DESCRIPTION, runBash } from "../src/bash.ts";
import { glob, grep, read } from "../src/tools.ts";
import { write } from "../src/write.ts";

const Finding = Type.Object({
  file_path: Type.String({ description: "Repo-relative path from the diff" }),
  line_range: Type.Array(Type.Integer({ minimum: 1 }), {
    minItems: 2,
    maxItems: 2,
    description: "[start, end], inclusive, post-image line numbers",
  }),
  problem_summary: Type.String(),
  problem_details: Type.Optional(Type.String()),
  action: Type.String(),
  confidence: Type.Number({ minimum: 0, maximum: 1 }),
  severity: Type.Number({ minimum: 0, maximum: 1 }),
  debug_reason: Type.Optional(Type.String()),
  source_skill: Type.Optional(
    Type.String({
      description:
        "Only when the skill names a skill index: the id of the indexed skill this finding rests on",
    }),
  ),
  rule_card: Type.Optional(
    Type.String({
      description:
        "Only when the skill lists rule cards: the id of the card this finding rests on",
    }),
  ),
});

function text(value: string) {
  return {
    content: [{ type: "text" as const, text: value }],
    details: undefined,
  };
}

export default function faireReview(pi: ExtensionAPI): void {
  const config = loadRunConfig(process.env.FAIRE_REVIEW_ENGINE_CONFIG);
  const confinement = {
    cwd: config.checkout,
    roots: config.roots,
    aliases: config.aliases,
  };

  pi.registerTool({
    name: "Read",
    label: "Read",
    description:
      "Reads a file. file_path is repo-relative or absolute. Returns lines numbered from 1. offset is the first line to return and limit the number of lines (default 2000).",
    parameters: Type.Object({
      file_path: Type.String(),
      offset: Type.Optional(Type.Integer({ minimum: 1 })),
      limit: Type.Optional(Type.Integer({ minimum: 1 })),
    }),
    async execute(_id, params) {
      return text(read(params, confinement));
    },
  });

  pi.registerTool({
    name: "Grep",
    label: "Grep",
    description:
      "Searches file contents for a ripgrep regular expression. Returns path:line:text for each match and skips files ignored by .gitignore. path narrows the search to a file or directory.",
    parameters: Type.Object({
      pattern: Type.String(),
      path: Type.Optional(Type.String()),
    }),
    async execute(_id, params) {
      return text(await grep(params, confinement));
    },
  });

  pi.registerTool({
    name: "Glob",
    label: "Glob",
    description:
      "Lists files matching a glob pattern such as **/*.ts, relative to path (default: the repository root), and skips files ignored by .gitignore.",
    parameters: Type.Object({
      pattern: Type.String(),
      path: Type.Optional(Type.String()),
    }),
    async execute(_id, params) {
      return text(await glob(params, confinement));
    },
  });

  if (config.bash === true)
    pi.registerTool({
      name: "Bash",
      label: "Bash",
      description: BASH_DESCRIPTION,
      parameters: Type.Object({ command: Type.String() }),
      async execute(_id, params) {
        return text(
          await runBash(params.command, { checkout: config.checkout }),
        );
      },
    });

  pi.registerTool({
    name: "submit_findings",
    label: "Submit findings",
    description:
      "Submits this review's result. Call it once, last. files_read lists every file you read in full; findings may be empty.",
    parameters: Type.Object({
      files_read: Type.Array(Type.String()),
      summary: Type.Optional(Type.String()),
      findings: Type.Array(Finding),
    }),
    async execute(_id, params) {
      const file = buildFindingsFile(params, config.lens, config.trace);
      const path = writeFindingsFile(config.artifactDir, file);
      return {
        content: [
          {
            type: "text" as const,
            text: `Recorded ${file.findings.length} findings.`,
          },
        ],
        details: { path },
        terminate: true,
      };
    },
  });

  const { output, writes } = config;
  pi.registerTool({
    name: "Write",
    label: "Write",
    description:
      writes !== undefined
        ? "Writes a JSON file. file_path must be one of the output files your instructions name; content is the whole JSON document."
        : output !== undefined
          ? "Writes the skill selection. file_path must be the selection path the instructions name; content is the JSON text."
          : "Writes this review's findings file. file_path must be the findings path the instructions name; content is the JSON text.",
    parameters: Type.Object({
      file_path: Type.String(),
      content: Type.String(),
    }),
    async execute(_id, params) {
      if (writes !== undefined) {
        if (config.cards !== undefined)
          parseCutCards(
            params.content,
            config.cards.skillPath,
            readFileSync(config.cards.skillFile, "utf8"),
          );
        const path = write(params, { confinement, paths: writes });
        return { ...text(`Wrote ${params.file_path}.`), details: { path } };
      }
      if (output !== undefined) {
        const path = writeSelectionFile(params, {
          confinement,
          output,
          trace: config.trace,
        });
        return {
          ...text("Wrote the skill selection."),
          details: { path },
          terminate: true,
        };
      }
      const path = writeRequestedFindings(params, {
        confinement,
        artifactDir: config.artifactDir,
        lens: config.lens,
        trace: config.trace,
      });
      return {
        ...text("Wrote the findings file."),
        details: { path },
        terminate: true,
      };
    },
  });

  pi.on("before_agent_start", async () => {
    pi.appendEntry("faire-review-system-prompt", { text: config.systemPrompt });
    return { systemPrompt: config.systemPrompt };
  });
}
