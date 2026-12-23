import { type Posted, type Today, todayKey } from "./compare.ts";
import type { FetchFn } from "./buildkite.ts";

const BOT_LOGIN = "faire-review[bot]";

type Raw = Record<string, unknown>;

const shortRepo = (repo: string) => repo.split("/").pop() as string;

function toTodays(
  rows: { repo: string; pr: string; sha: string; posted: Posted }[],
): Map<string, Today> {
  const out = new Map<string, Today>();
  for (const r of rows) {
    const key = todayKey(shortRepo(r.repo), r.pr, r.sha);
    const entry = out.get(key) ?? { findings: [], approved: null };
    entry.findings.push(r.posted);
    out.set(key, entry);
  }
  return out;
}

export function parseCsv(text: string): Raw[] {
  const rows: string[][] = [];
  let row: string[] = [];
  let field = "";
  let quoted = false;
  for (let i = 0; i < text.length; i++) {
    const c = text[i] as string;
    if (quoted) {
      if (c === '"' && text[i + 1] === '"') {
        field += '"';
        i++;
      } else if (c === '"') quoted = false;
      else field += c;
    } else if (c === '"') quoted = true;
    else if (c === ",") {
      row.push(field);
      field = "";
    } else if (c === "\n" || c === "\r") {
      if (c === "\r" && text[i + 1] === "\n") i++;
      row.push(field);
      field = "";
      rows.push(row);
      row = [];
    } else field += c;
  }
  if (field !== "" || row.length > 0) {
    row.push(field);
    rows.push(row);
  }
  const [header, ...body] = rows.filter((r) => r.some((f) => f !== ""));
  if (header === undefined) return [];
  const names = header.map((h) => h.trim().toLowerCase());
  return body.map((r) => Object.fromEntries(names.map((n, i) => [n, r[i]])));
}

// Rows from the Snowflake export: repo, pr_number, sha, path, start_line, end_line.
// A NULL cell is "" in the CSV export; Number("") would make it line 0.
function toLine(value: unknown): number {
  return value === undefined || value === null || value === ""
    ? Number.NaN
    : Number(value);
}

export function todaysFromExport(
  text: string,
  isJson: boolean,
): Map<string, Today> {
  const raw: Raw[] = isJson
    ? (JSON.parse(text) as Raw[]).map((r) =>
        Object.fromEntries(
          Object.entries(r).map(([k, v]) => [k.toLowerCase(), v]),
        ),
      )
    : parseCsv(text);
  return toTodays(
    raw.map((r, i) => {
      const start = toLine(r.start_line);
      const end = Number.isNaN(toLine(r.end_line)) ? start : toLine(r.end_line);
      if (
        !r.repo ||
        !r.pr_number ||
        !r.sha ||
        !r.path ||
        !Number.isInteger(start)
      ) {
        throw new Error(
          `todays export row ${i + 1} is missing a required column`,
        );
      }
      return {
        repo: String(r.repo),
        pr: String(r.pr_number),
        sha: String(r.sha),
        posted: {
          file: String(r.path),
          start_line: start,
          end_line: Number.isInteger(end) ? end : start,
        },
      };
    }),
  );
}

export type GithubOptions = {
  token: string;
  owner: string;
  fetch?: FetchFn;
  baseUrl?: string;
};

export class GithubTodays {
  readonly #o: GithubOptions;

  constructor(options: GithubOptions) {
    this.#o = options;
  }

  async #all(path: string): Promise<Raw[]> {
    const doFetch = this.#o.fetch ?? fetch;
    const items: Raw[] = [];
    let url: string | undefined =
      `${this.#o.baseUrl ?? "https://api.github.com"}${path}?per_page=100`;
    while (url !== undefined) {
      const response: Response = await doFetch(url, {
        headers: {
          Authorization: `Bearer ${this.#o.token}`,
          Accept: "application/vnd.github+json",
          "X-GitHub-Api-Version": "2022-11-28",
        },
      });
      if (!response.ok) {
        throw new Error(`GitHub GET ${url} failed: ${response.status}`);
      }
      items.push(...((await response.json()) as Raw[]));
      url = /<([^>]+)>;\s*rel="next"/.exec(
        response.headers.get("link") ?? "",
      )?.[1];
    }
    return items;
  }

  // Today's review of one PR at one head sha: the bot's inline comments and its
  // latest review there. approved is true only for an APPROVED review; a bot
  // review with another state counts as not approved, and no bot review is null.
  async forPr(repo: string, pr: string, sha: string): Promise<Today> {
    const base = `/repos/${this.#o.owner}/${repo}/pulls/${pr}`;
    const bot = (r: Raw) => (r.user as Raw | null)?.login === BOT_LOGIN;
    const comments = (await this.#all(`${base}/comments`)).filter(
      (c) => bot(c) && (c.commit_id === sha || c.original_commit_id === sha),
    );
    const reviews = (await this.#all(`${base}/reviews`)).filter(
      (r) => bot(r) && r.commit_id === sha,
    );
    const findings = comments.flatMap((c): Posted[] => {
      const end = Number(c.line ?? c.original_line);
      const start = Number(c.start_line ?? c.original_start_line ?? end);
      if (typeof c.path !== "string" || !Number.isInteger(end)) return [];
      return [{ file: c.path, start_line: start, end_line: end }];
    });
    const last = reviews.at(-1);
    return {
      findings,
      approved: last === undefined ? null : last.state === "APPROVED",
    };
  }
}
