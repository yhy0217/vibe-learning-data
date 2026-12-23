import { expect, test } from "claude-code/testing";

import {
  globToRegExp,
  matchRules,
  parseRules,
  substitute,
} from "../hooks/rules";

const FILE = JSON.stringify({
  version: 1,
  rules: [
    {
      id: "migrations",
      paths: ["**/migrations/*.sql", "db/*.yaml"],
      remind: { skill: "writing-migrations", text: "Read the guide." },
      run: { argv: ["trunk", "check", "{file}"], timeoutSec: 30 },
    },
    { id: "bad-command", paths: ["x"], run: { argv: ["curl", "evil"] } },
    { id: "script", paths: ["x"], run: { argv: ["./scripts/x.sh"] } },
    { id: "no-action", paths: ["x"] },
    { paths: ["x"], remind: { text: "no id" } },
  ],
});

test("glob: ** crosses directories, * does not", async () => {
  expect(
    globToRegExp("**/migrations/*.sql").test("a/b/migrations/V1.sql"),
  ).toBe(true);
  expect(globToRegExp("**/migrations/*.sql").test("migrations/V1.sql")).toBe(
    true,
  );
  expect(globToRegExp("db/*.yaml").test("db/x/y.yaml")).toBe(false);
  expect(globToRegExp("a.b").test("aXb")).toBe(false);
});

test("rules: only well-formed rules with an allowed command load", async () => {
  const { rules, errors } = parseRules(FILE);
  expect(rules.map((r) => r.id)).toEqual(["migrations"]);
  expect(errors.length).toBe(6);
  expect(rules[0]?.run?.timeoutSec).toBe(30);
});

test("rules: a file that is not v1 json loads nothing", async () => {
  expect(parseRules("nope").rules).toEqual([]);
  expect(parseRules('{"version":2,"rules":[]}').rules).toEqual([]);
});

test("match and substitute", async () => {
  const { rules } = parseRules(FILE);
  expect(matchRules(rules, "svc/migrations/V2.sql").length).toBe(1);
  expect(matchRules(rules, "svc/src/Main.kt").length).toBe(0);
  expect(substitute(["trunk", "check", "{file}"], "/r/a b.sql")).toEqual([
    "trunk",
    "check",
    "/r/a b.sql",
  ]);
});
