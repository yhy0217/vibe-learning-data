// Pure rule logic: parse a repo's `.agents/pre-checks.json`, match paths.
// No engine calls here, so it is tested on its own.

export type Run = { argv: string[]; timeoutSec: number };
export type Remind = { skill?: string; text?: string };
export type Rule = {
  id: string;
  paths: string[];
  remind?: Remind;
  run?: Run;
};

export const RULES_FILE = ".agents/pre-checks.json";
const DEFAULT_TIMEOUT_SEC = 60;
const MAX_TIMEOUT_SEC = 120;

const isObject = (v: unknown): v is Record<string, unknown> =>
  typeof v === "object" && v !== null && !Array.isArray(v);

/**
 * The only command a rule may run is `trunk`. Rules come from the repo being
 * edited, so a rules file must not be able to start an arbitrary script the
 * first time an agent touches a matching file; `trunk` runs the linters the
 * repo already configures, as `./trunk check` does for anyone who edits there.
 */
export const isAllowedCommand = (argv0: string): boolean => argv0 === "trunk";

export function parseRules(text: string): { rules: Rule[]; errors: string[] } {
  const errors: string[] = [];
  let data: unknown;
  try {
    data = JSON.parse(text);
  } catch {
    return { rules: [], errors: [`${RULES_FILE} is not valid JSON`] };
  }
  if (!isObject(data) || data.version !== 1 || !Array.isArray(data.rules)) {
    return {
      rules: [],
      errors: [`${RULES_FILE} must be {"version": 1, "rules": [...]}`],
    };
  }
  const rules: Rule[] = [];
  for (const raw of data.rules) {
    if (!isObject(raw) || typeof raw.id !== "string" || raw.id === "") {
      errors.push('a rule needs a string "id"');
      continue;
    }
    const paths = Array.isArray(raw.paths)
      ? raw.paths.filter((p): p is string => typeof p === "string")
      : [];
    if (paths.length === 0) {
      errors.push(`rule "${raw.id}" has no "paths"`);
      continue;
    }
    const rule: Rule = { id: raw.id, paths };
    if (isObject(raw.remind)) {
      const { skill, text: t } = raw.remind;
      if (typeof skill === "string" || typeof t === "string") {
        rule.remind = {
          skill: typeof skill === "string" ? skill : undefined,
          text: typeof t === "string" ? t : undefined,
        };
      }
    }
    if (isObject(raw.run)) {
      const argv = raw.run.argv;
      if (
        Array.isArray(argv) &&
        argv.length > 0 &&
        argv.every((a) => typeof a === "string") &&
        isAllowedCommand(String(argv[0]))
      ) {
        const t = Number(raw.run.timeoutSec);
        rule.run = {
          argv,
          timeoutSec:
            Number.isFinite(t) && t > 0
              ? Math.min(t, MAX_TIMEOUT_SEC)
              : DEFAULT_TIMEOUT_SEC,
        };
      } else {
        errors.push(`rule "${raw.id}": "run.argv" must start with "trunk"`);
      }
    }
    if (!rule.remind && !rule.run) {
      errors.push(`rule "${raw.id}" has neither "remind" nor "run"`);
      continue;
    }
    rules.push(rule);
  }
  return { rules, errors };
}

const escapeRe = (c: string): string => c.replace(/[.+^${}()|[\]\\]/g, "\\$&");

/** `**` crosses directories, `*` and `?` stay inside one. */
export function globToRegExp(glob: string): RegExp {
  let out = "";
  for (let i = 0; i < glob.length; i++) {
    const c = glob[i] ?? "";
    if (c === "*") {
      if (glob[i + 1] === "*") {
        i++;
        if (glob[i + 1] === "/") {
          i++;
          out += "(?:.*/)?";
        } else {
          out += ".*";
        }
      } else {
        out += "[^/]*";
      }
    } else if (c === "?") {
      out += "[^/]";
    } else {
      out += escapeRe(c);
    }
  }
  return new RegExp(`^${out}$`);
}

export function matchRules(rules: readonly Rule[], relPath: string): Rule[] {
  return rules.filter((r) =>
    r.paths.some((p) => globToRegExp(p).test(relPath)),
  );
}

export const substitute = (argv: readonly string[], file: string): string[] =>
  argv.map((a) => a.split("{file}").join(file));

export function reminderText(rule: Rule, relPath: string): string {
  const parts = [`pre-checks: you touched ${relPath} (rule "${rule.id}").`];
  if (rule.remind?.text) parts.push(rule.remind.text);
  if (rule.remind?.skill) {
    parts.push(`Use the ${rule.remind.skill} skill before going further.`);
  }
  return parts.join(" ");
}

export function failureText(
  rule: Rule,
  relPath: string,
  exitCode: number,
  tail: string,
): string {
  return [
    `pre-checks: rule "${rule.id}" failed on ${relPath} (exit ${exitCode}).`,
    tail,
    "Fix it now; the push gate (faire agent pre-push-validation) runs the full set later.",
  ].join("\n");
}

export const lastLines = (text: string, max = 1500): string =>
  text.length > max ? `…${text.slice(-max)}` : text;
