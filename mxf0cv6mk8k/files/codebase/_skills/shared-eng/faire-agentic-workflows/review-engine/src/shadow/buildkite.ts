export type FetchFn = typeof fetch;

export type BuildkiteJob = {
  id: string;
  type?: string;
  name?: string | null;
  step_key?: string | null;
  state?: string;
  exit_status?: number | null;
  soft_failed?: boolean;
  retried?: boolean;
  started_at?: string | null;
  finished_at?: string | null;
};

export type BuildkiteBuild = {
  number: number;
  web_url: string;
  state: string;
  commit: string;
  created_at: string;
  message?: string | null;
  env?: Record<string, string | null | undefined> | null;
  pull_request?: { id?: string | number | null } | null;
  jobs?: BuildkiteJob[];
};

export type BuildkiteArtifact = {
  id: string;
  path: string;
  download_url: string;
  file_size?: number;
};

export type BuildkiteOptions = {
  token: string;
  fetch?: FetchFn;
  baseUrl?: string;
  sleep?: (ms: number) => Promise<void>;
};

const MAX_ATTEMPTS = 4;

export class BuildkiteClient {
  readonly #token: string;
  readonly #fetch: FetchFn;
  readonly #baseUrl: string;
  readonly #sleep: (ms: number) => Promise<void>;

  constructor(options: BuildkiteOptions) {
    this.#token = options.token;
    this.#fetch = options.fetch ?? fetch;
    this.#baseUrl = options.baseUrl ?? "https://api.buildkite.com/v2";
    this.#sleep =
      options.sleep ?? ((ms) => new Promise((done) => setTimeout(done, ms)));
  }

  async #get(url: string, redirect: RequestRedirect = "follow") {
    for (let attempt = 1; ; attempt++) {
      const response = await this.#fetch(url, {
        headers: { Authorization: `Bearer ${this.#token}` },
        redirect,
      });
      const retryable = response.status === 429 || response.status >= 500;
      if (!retryable || attempt === MAX_ATTEMPTS) return response;
      const wait = Number(response.headers.get("retry-after"));
      await this.#sleep(
        Number.isFinite(wait) && wait > 0 ? wait * 1000 : 1000 * attempt,
      );
    }
  }

  async #page<T>(url: string): Promise<{ items: T[]; next?: string }> {
    const response = await this.#get(url);
    if (!response.ok) {
      throw new Error(`Buildkite GET ${url} failed: ${response.status}`);
    }
    const link = response.headers.get("link") ?? "";
    const next = /<([^>]+)>;\s*rel="next"/.exec(link)?.[1];
    return { items: (await response.json()) as T[], next };
  }

  async #all<T>(path: string): Promise<T[]> {
    const items: T[] = [];
    let url: string | undefined = `${this.#baseUrl}${path}`;
    while (url !== undefined) {
      const page: { items: T[]; next?: string } = await this.#page<T>(url);
      items.push(...page.items);
      url = page.next;
    }
    return items;
  }

  async orgSlug(requested?: string): Promise<string> {
    const orgs = await this.#all<{ slug: string }>("/organizations");
    if (requested !== undefined) {
      if (!orgs.some((o) => o.slug === requested)) {
        throw new Error(`the token cannot see organization ${requested}`);
      }
      return requested;
    }
    if (orgs.length !== 1) {
      throw new Error(
        `the token sees ${orgs.length} organizations (${orgs.map((o) => o.slug).join(", ")}); pass --org`,
      );
    }
    return (orgs[0] as { slug: string }).slug;
  }

  async pipelineSlugs(org: string): Promise<string[]> {
    const pipelines = await this.#all<{ slug: string }>(
      `/organizations/${org}/pipelines?per_page=100`,
    );
    return pipelines.map((p) => p.slug);
  }

  builds(org: string, pipeline: string, createdFrom: Date) {
    const query = new URLSearchParams({
      created_from: createdFrom.toISOString(),
      per_page: "100",
      exclude_pipeline: "true",
    });
    return this.#all<BuildkiteBuild>(
      `/organizations/${org}/pipelines/${pipeline}/builds?${query}`,
    );
  }

  jobArtifacts(org: string, pipeline: string, build: number, job: string) {
    return this.#all<BuildkiteArtifact>(
      `/organizations/${org}/pipelines/${pipeline}/builds/${build}/jobs/${job}/artifacts?per_page=100`,
    );
  }

  // Buildkite answers with a redirect to storage. The API token must not
  // travel there, so the second hop is unauthenticated.
  async download(artifact: BuildkiteArtifact): Promise<string> {
    const first = await this.#get(artifact.download_url, "manual");
    const target = first.headers.get("location");
    if (first.status < 300 || first.status >= 400 || target === null) {
      throw new Error(
        `Buildkite artifact ${artifact.path} download answered ${first.status} without a redirect`,
      );
    }
    const stored = await this.#fetch(target);
    if (!stored.ok) {
      throw new Error(
        `artifact ${artifact.path} fetch from storage failed: ${stored.status}`,
      );
    }
    return stored.text();
  }
}
