export type StepUsage = {
  input: number;
  cache_read: number;
  cache_write: number;
  cache_write_1h: number;
  output: number;
  usd: number | null;
};

export type RunCost = Omit<StepUsage, "usd"> & {
  usd: number;
  unpriced_steps: string[];
};

type PiUsage = {
  input?: number;
  output?: number;
  cacheRead?: number;
  cacheWrite?: number;
  cacheWrite1h?: number;
  cost?: { total?: number };
};

export function emptyUsage(usd: number | null = 0): StepUsage {
  return {
    input: 0,
    cache_read: 0,
    cache_write: 0,
    cache_write_1h: 0,
    output: 0,
    usd,
  };
}

function count(value: unknown, what: string): number {
  if (value === undefined) return 0;
  if (typeof value !== "number" || !Number.isFinite(value) || value < 0) {
    throw new Error(`pi usage ${what} is not a count: ${String(value)}`);
  }
  return value;
}

// Each assistant reply ends with one message_end carrying that call's usage;
// turn_end repeats it, so only message_end is counted.
export function usageFromEvents(events: Record<string, unknown>[]): StepUsage {
  const total = emptyUsage();
  let replies = 0;
  let priced = 0;
  for (const event of events) {
    const message = event.message as
      | { role?: string; usage?: PiUsage }
      | undefined;
    if (event.type !== "message_end" || message?.role !== "assistant") continue;
    const usage = message.usage;
    if (usage === undefined) continue;
    replies++;
    total.input += count(usage.input, "input");
    total.output += count(usage.output, "output");
    total.cache_read += count(usage.cacheRead, "cacheRead");
    total.cache_write += count(usage.cacheWrite, "cacheWrite");
    total.cache_write_1h += count(usage.cacheWrite1h, "cacheWrite1h");
    if (usage.cost?.total !== undefined) {
      priced++;
      total.usd = (total.usd ?? 0) + count(usage.cost.total, "cost.total");
    }
  }
  if (replies > 0 && priced === 0) total.usd = null;
  return total;
}

// One model call's tokens, in order, so a run shows where a step's uncached
// input came from: new tool output, or a prefix the cache missed.
export type TurnUsage = {
  input: number;
  cache_read: number;
  cache_write: number;
  output: number;
};

export function turnsFromEvents(
  events: Record<string, unknown>[],
): TurnUsage[] {
  const turns: TurnUsage[] = [];
  for (const event of events) {
    const message = event.message as
      | { role?: string; usage?: PiUsage }
      | undefined;
    if (event.type !== "message_end" || message?.role !== "assistant") continue;
    const usage = message.usage;
    if (usage === undefined) continue;
    turns.push({
      input: count(usage.input, "input"),
      cache_read: count(usage.cacheRead, "cacheRead"),
      cache_write: count(usage.cacheWrite, "cacheWrite"),
      output: count(usage.output, "output"),
    });
  }
  return turns;
}

export function usageFromStdout(stdout: string): StepUsage {
  const events: Record<string, unknown>[] = [];
  for (const line of stdout.split("\n")) {
    let event: unknown;
    try {
      event = JSON.parse(line);
    } catch {
      continue;
    }
    if (typeof event === "object" && event !== null)
      events.push(event as Record<string, unknown>);
  }
  return usageFromEvents(events);
}

export function addUsage(a: StepUsage, b: StepUsage): StepUsage {
  return {
    input: a.input + b.input,
    cache_read: a.cache_read + b.cache_read,
    cache_write: a.cache_write + b.cache_write,
    cache_write_1h: a.cache_write_1h + b.cache_write_1h,
    output: a.output + b.output,
    usd: a.usd === null || b.usd === null ? null : a.usd + b.usd,
  };
}

export function runCost(steps: { step: string; usage: StepUsage }[]): RunCost {
  const total: RunCost = { ...emptyUsage(), usd: 0, unpriced_steps: [] };
  for (const { step, usage } of steps) {
    total.input += usage.input;
    total.cache_read += usage.cache_read;
    total.cache_write += usage.cache_write;
    total.cache_write_1h += usage.cache_write_1h;
    total.output += usage.output;
    if (usage.usd === null) total.unpriced_steps.push(step);
    else total.usd += usage.usd;
  }
  return total;
}
