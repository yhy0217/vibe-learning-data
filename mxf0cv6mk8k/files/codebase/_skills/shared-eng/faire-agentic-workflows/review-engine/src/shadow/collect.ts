import { BuildkiteClient, type BuildkiteBuild } from "./buildkite.ts";
import {
  type ShadowRow,
  buildRow,
  findArtifact,
  repoOfPipeline,
  shadowJobs,
} from "./rows.ts";

export function parseSince(value: string, now: Date): Date {
  const m = /^(\d+)([mhd])$/.exec(value);
  if (m !== null) {
    const unit = { m: 60_000, h: 3_600_000, d: 86_400_000 }[
      m[2] as "m" | "h" | "d"
    ];
    return new Date(now.getTime() - Number(m[1]) * unit);
  }
  const at = new Date(value);
  if (Number.isNaN(at.getTime())) {
    throw new Error(
      `--since must look like 24h, 90m, 7d or an ISO time: ${value}`,
    );
  }
  return at;
}

async function mapLimit<T, R>(
  items: T[],
  limit: number,
  fn: (item: T) => Promise<R>,
): Promise<R[]> {
  const out: R[] = new Array(items.length);
  let next = 0;
  const worker = async () => {
    while (next < items.length) {
      const i = next++;
      out[i] = await fn(items[i] as T);
    }
  };
  await Promise.all(
    Array.from({ length: Math.min(limit, items.length) }, worker),
  );
  return out;
}

export type CollectOptions = {
  client: BuildkiteClient;
  org?: string;
  since: Date;
  concurrency?: number;
  log?: (message: string) => void;
};

export async function collectRows(
  options: CollectOptions,
): Promise<ShadowRow[]> {
  const { client, since } = options;
  const log = options.log ?? (() => {});
  const concurrency = options.concurrency ?? 8;
  const org = await client.orgSlug(options.org);
  const pipelines = (await client.pipelineSlugs(org)).filter(
    (slug) => repoOfPipeline(slug) !== null,
  );
  log(`${pipelines.length} faire-review-pi-shadow pipelines in ${org}`);

  const found = await mapLimit(pipelines, concurrency, async (pipeline) => {
    const builds = await client.builds(org, pipeline, since);
    return builds.flatMap((build: BuildkiteBuild) =>
      shadowJobs(build).map((job) => ({ pipeline, build, job })),
    );
  });
  const jobs = found.flat();
  log(`${jobs.length} shadow jobs`);

  return mapLimit(jobs, concurrency, async ({ pipeline, build, job }) => {
    const artifacts = await client.jobArtifacts(
      org,
      pipeline,
      build.number,
      job.id,
    );
    const text = async (suffix: string) => {
      const artifact = findArtifact(artifacts, suffix);
      return artifact === undefined ? undefined : client.download(artifact);
    };
    const files = {
      runJson: await text("engine/run.json"),
      surviving: await text("conflict/surviving_findings.json"),
      filtered: await text("conflict/filtered_findings.json"),
    };
    try {
      return buildRow(pipeline, build, job, files);
    } catch (error) {
      throw new Error(
        `${build.web_url} job ${job.id}: ${(error as Error).message}`,
      );
    }
  });
}
