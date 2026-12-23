import assert from "node:assert/strict";
import { test } from "node:test";
import {
  addUsage,
  emptyUsage,
  turnsFromEvents,
  runCost,
  usageFromEvents,
  usageFromStdout,
} from "./cost.ts";

const reply = (usage: Record<string, unknown>) => ({
  type: "message_end",
  message: { role: "assistant", usage },
});

test("only assistant message_end events count, so turn_end does not double them", () => {
  const usage = usageFromEvents([
    reply({
      input: 3,
      output: 4,
      cacheRead: 5,
      cacheWrite: 6,
      cost: { total: 0.5 },
    }),
    { type: "turn_end", message: { role: "assistant", usage: { input: 3 } } },
    { type: "message_end", message: { role: "user" } },
    reply({ input: 1, output: 1, cacheWrite1h: 2, cost: { total: 0.25 } }),
  ]);
  assert.deepEqual(usage, {
    input: 4,
    cache_read: 5,
    cache_write: 6,
    cache_write_1h: 2,
    output: 5,
    usd: 0.75,
  });
});

test("a usage count that is not a number fails loudly", () => {
  assert.throws(
    () => usageFromEvents([reply({ cacheWrite: "lots" })]),
    /cacheWrite is not a count/,
  );
});

test("usage survives a truncated last line from a killed pi", () => {
  const line = JSON.stringify(reply({ cacheWrite: 7 }));
  assert.equal(usageFromStdout(`${line}\n{"type":"message_e`).cache_write, 7);
});

test("the run total adds every step and names the ones with no price", () => {
  const total = runCost([
    {
      step: "a",
      usage: { ...emptyUsage(), input: 1, cache_write: 10, usd: 0.5 },
    },
    {
      step: "b",
      usage: { ...emptyUsage(), cache_read: 4, output: 2, usd: 0.25 },
    },
    { step: "pick", usage: { ...emptyUsage(null), input: 100 } },
  ]);
  assert.deepEqual(total, {
    input: 101,
    cache_read: 4,
    cache_write: 10,
    cache_write_1h: 0,
    output: 2,
    usd: 0.75,
    unpriced_steps: ["pick"],
  });
});

test("replies with no cost leave the step unpriced, so the run names it", () => {
  const usage = usageFromEvents([reply({ input: 3, output: 4 })]);
  assert.equal(usage.usd, null);
  assert.deepEqual(runCost([{ step: "lens:a", usage }]).unpriced_steps, [
    "lens:a",
  ]);
});

test("turnsFromEvents keeps each assistant reply's tokens in order", () => {
  const reply = (input: number, cacheRead: number) => ({
    type: "message_end",
    message: {
      role: "assistant",
      usage: { input, cacheRead, cacheWrite: 1, output: 2 },
    },
  });
  assert.deepEqual(
    turnsFromEvents([reply(10, 0), { type: "turn_end" }, reply(3, 10)]),
    [
      { input: 10, cache_read: 0, cache_write: 1, output: 2 },
      { input: 3, cache_read: 10, cache_write: 1, output: 2 },
    ],
  );
});

test("addUsage sums two steps' usage, and stays unpriced if either is", () => {
  const a = { ...emptyUsage(0.5), input: 10, output: 2 };
  const b = { ...emptyUsage(0.25), input: 5, cache_read: 7 };
  assert.deepEqual(addUsage(a, b), {
    ...emptyUsage(0.75),
    input: 15,
    cache_read: 7,
    output: 2,
  });
  assert.equal(addUsage(a, emptyUsage(null)).usd, null);
});
