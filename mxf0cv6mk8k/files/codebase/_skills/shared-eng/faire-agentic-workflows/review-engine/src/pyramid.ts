import type { SkillEntry } from "./plan.ts";

// A pyramid lens prompt puts what every lens shares first, so the provider
// caches it once per review: the base system prompt, the per-skill rules
// rendered for a stand-in skill, then the PR's own files. The user message
// holds only what differs for one skill.

export const SKILL_PATH = "SKILL_PATH";
export const SKILL_ID = "SKILL_ID";
export const TRIGGERED_BY = "TRIGGERED_BY";

export const STAND_IN_SKILL: SkillEntry = {
  id: SKILL_ID,
  path: SKILL_PATH,
  triggered_by: [TRIGGERED_BY],
  review_set: null,
  scope_filter: null,
  include_summary: false,
  hidden: false,
};

// Jinja's tojson writes lists with ", " between items.
function jinjaJson(value: unknown): string {
  return JSON.stringify(value).replaceAll('","', '", "');
}

type Hunk = { heading: string; own: string[]; dropped: string[] };

// Line hunks where `own` differs from `shared`, by longest common subsequence.
export function lineHunks(shared: string, own: string): Hunk[] {
  const a = shared.split("\n");
  const b = own.split("\n");
  const lcs = Array.from(
    { length: a.length + 1 },
    () => new Uint32Array(b.length + 1),
  );
  for (let i = a.length - 1; i >= 0; i--)
    for (let j = b.length - 1; j >= 0; j--)
      lcs[i][j] =
        a[i] === b[j]
          ? lcs[i + 1][j + 1] + 1
          : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
  const hunks: Hunk[] = [];
  let heading = "";
  let open: Hunk | undefined;
  let i = 0;
  let j = 0;
  const hunk = () => {
    open ??= { heading, own: [], dropped: [] };
    return open;
  };
  while (i < a.length || j < b.length) {
    if (i < a.length && j < b.length && a[i] === b[j]) {
      if (open !== undefined) hunks.push(open);
      open = undefined;
      if (b[j].startsWith("#")) heading = b[j];
      i++;
      j++;
    } else if (
      j < b.length &&
      (i >= a.length || lcs[i][j + 1] >= lcs[i + 1][j])
    ) {
      hunk().own.push(b[j]);
      if (b[j].startsWith("#")) heading = b[j];
      j++;
    } else {
      hunk().dropped.push(a[i]);
      i++;
    }
  }
  if (open !== undefined) hunks.push(open);
  return hunks.filter(
    (h) =>
      h.own.some((l) => l.trim() !== "") ||
      h.dropped.some((l) => l.trim() !== ""),
  );
}

function quoted(lines: string[]): string {
  return lines.map((l) => (l === "" ? ">" : `> ${l}`)).join("\n");
}

// The user message for one skill: its values for the stand-in names, then
// every part of today's per-skill prompt that reads differently for it.
export function skillBrief(
  skill: SkillEntry,
  sharedRules: string,
  ownPrompt: string,
  hunks = true,
): string {
  const expected = sharedRules
    .replaceAll(`["${TRIGGERED_BY}"]`, jinjaJson(skill.triggered_by))
    .replaceAll(SKILL_PATH, skill.path)
    .replaceAll(SKILL_ID, skill.id);
  const lines = [
    "## This review",
    "",
    `The review rules in the system prompt are written for any skill. In them, ${SKILL_PATH}, ${SKILL_ID} and ${TRIGGERED_BY} stand for this review's values:`,
    "",
    `- ${SKILL_PATH}: \`${skill.path}\``,
    `- ${SKILL_ID}: \`${skill.id}\``,
    `- ${TRIGGERED_BY}: \`${jinjaJson(skill.triggered_by)}\``,
  ];
  const differ = hunks ? lineHunks(expected, ownPrompt) : [];
  if (differ.length > 0) {
    lines.push(
      "",
      "For this review, these parts of the rules read differently. Where they differ, the version here wins.",
    );
    for (const h of differ) {
      const where =
        h.heading === "" ? "At the start" : `Under \`${h.heading}\``;
      const own = h.own.some((l) => l.trim() !== "");
      const dropped = h.dropped.some((l) => l.trim() !== "");
      if (own && dropped)
        lines.push(
          "",
          `${where}, this review's rules say:`,
          "",
          quoted(h.own),
          "",
          "instead of:",
          "",
          quoted(h.dropped),
        );
      else if (own)
        lines.push("", `${where}, this review's rules add:`, "", quoted(h.own));
      else
        lines.push(
          "",
          `${where}, this text does not apply to this review:`,
          "",
          quoted(h.dropped),
        );
    }
  }
  lines.push("", `Begin by reading the skill at \`${skill.path}\`.`, "");
  return lines.join("\n");
}

export type ContextFile = { name: string; text: string };

// About 60K tokens of PR files; past that, the largest files stay on disk.
export const MAX_INLINE_CHARS = 240_000;

function fence(text: string): string {
  const longest = Math.max(
    2,
    ...[...text.matchAll(/`+/g)].map((m) => m[0].length),
  );
  return "`".repeat(longest + 1);
}

// The PR's staged files, inlined so every lens reads them from the cached
// prefix instead of appending its own copy after its skill text.
export function prContext(
  dir: string,
  files: ContextFile[],
  maxChars = MAX_INLINE_CHARS,
): string {
  const inline = [...files];
  const left: string[] = [];
  const size = () => inline.reduce((n, f) => n + f.text.length, 0);
  while (size() > maxChars && inline.length > 0) {
    const biggest = inline.reduce((a, b) =>
      b.text.length > a.text.length ? b : a,
    );
    inline.splice(inline.indexOf(biggest), 1);
    left.unshift(biggest.name);
  }
  const lines = [
    "# This pull request",
    "",
    `These are files the review rules name under \`${dir}\`, in full. You already have them, so do not Read them again; Read other files as the rules say.`,
  ];
  if (left.length > 0)
    lines.push(
      "",
      `Too large to include here, so Read them when the rules say to: ${left.map((n) => `\`${n}\``).join(", ")}.`,
    );
  for (const f of inline) {
    const mark = fence(f.text);
    lines.push("", `## ${f.name}`, "", mark, f.text.replace(/\n$/, ""), mark);
  }
  return `${lines.join("\n")}\n`;
}

export function lensSystemPrompt(
  base: string,
  sharedRules: string,
  context: string | undefined,
): string {
  const parts = [base.trimEnd(), `# Review rules\n\n${sharedRules.trim()}`];
  if (context !== undefined) parts.push(context);
  return parts.join("\n\n");
}
