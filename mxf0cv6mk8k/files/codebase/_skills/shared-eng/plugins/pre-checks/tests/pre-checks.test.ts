import { expect, mock, test } from "claude-code/testing";

const RULES = JSON.stringify({
  version: 1,
  rules: [
    {
      id: "migrations",
      paths: ["**/migrations/*.sql"],
      remind: { skill: "writing-migrations", text: "Backfills need a plan." },
      run: { argv: ["trunk", "check", "{file}"] },
    },
  ],
});
const FILE = "/repo/svc/migrations/V1.sql";

test("first touch reminds the model once; a failing check reaches it next", async ($, on) => {
  mock.store(on);
  on("clock.now", () => ({ value: 0 }));
  on("command.register", () => ({ value: { command: "pre-checks" } }));
  on("ui.open", () => ({ value: { isPlaced: true } }));
  on("ui.status", () => ({ value: undefined }));
  on("ui.toast", () => ({ value: undefined }));
  on("ui.log", (_, e) => {
    return { value: undefined };
  });
  on("session.start", (_, e) => ({ cwd: e.cwd }));
  on("fs.read", () => ({ value: RULES }));
  on("process.run", (_, e) => {
    const argv = (e as { argv: string[] }).argv;
    if (argv[0] === "git" && argv[1] === "rev-parse") {
      return { value: { exitCode: 0, stdout: "/repo\n", stderr: "" } };
    }
    if (argv[0] === "git")
      return { value: { exitCode: 0, stdout: "abc123\n", stderr: "" } };
    return { value: { exitCode: 1, stdout: "", stderr: "bad sql" } };
  });
  on("tool.call", () => ({ result: {} }));

  await $.session.start({
    cwd: "/repo",
    surface: "terminal",
    isInteractive: true,
  });

  const first = await $.tool.call({
    tool: "Edit",
    file_path: FILE,
    old_string: "a",
    new_string: "b",
  });
  expect(JSON.stringify(first.context)).toContain("writing-migrations");

  // The same rule on a second touch does not remind again.
  const second = await $.tool.call({
    tool: "Edit",
    file_path: FILE,
    old_string: "b",
    new_string: "c",
  });
  expect(JSON.stringify(second.context ?? [])).not.toContain(
    "writing-migrations",
  );

  // The background check has failed by now: the model reads it on its next call.
  let seen = JSON.stringify(second.context ?? []);
  for (let i = 0; i < 20 && !seen.includes("bad sql"); i++) {
    const next = await $.tool.call({ tool: "Bash", command: "true" });
    seen += JSON.stringify(next.context ?? []);
  }
  expect(seen).toContain("bad sql");
});

test("a repo with no rules file gets nothing", async ($, on) => {
  mock.store(on);
  on("clock.now", () => ({ value: 0 }));
  on("fs.read", () => {
    throw new Error("ENOENT");
  });
  on("process.run", () => ({
    value: { exitCode: 0, stdout: "/repo\n", stderr: "" },
  }));
  on("tool.call", () => ({ result: {} }));

  const ran = await $.tool.call({
    tool: "Edit",
    file_path: FILE,
    old_string: "a",
    new_string: "b",
  });
  expect(ran.context).toBeUndefined();
});

test("a denied Bash call does not swallow a pending failure note", async ($, on) => {
  mock.store(on);
  on("clock.now", () => ({ value: 0 }));
  on("ui.open", () => ({ value: { isPlaced: true } }));
  on("ui.status", () => ({ value: undefined }));
  on("ui.toast", () => ({ value: undefined }));
  on("ui.log", () => ({ value: undefined }));
  on("fs.read", () => ({ value: RULES }));
  on("process.run", (_, e) => {
    const argv = (e as { argv: string[] }).argv;
    if (argv[0] === "git" && argv[1] === "rev-parse") {
      return { value: { exitCode: 0, stdout: "/repo\n", stderr: "" } };
    }
    if (argv[0] === "git")
      return { value: { exitCode: 0, stdout: "abc\n", stderr: "" } };
    return { value: { exitCode: 1, stdout: "", stderr: "bad sql" } };
  });
  on("tool.call", (_, e) =>
    e.tool === "Bash" && e.command.startsWith("git push")
      ? { deny: "gate" }
      : { result: {} },
  );

  await $.tool.call({
    tool: "Edit",
    file_path: FILE,
    old_string: "a",
    new_string: "b",
  });
  // Let the background check finish on harmless calls that carry no note yet.
  let seen = "";
  for (let i = 0; i < 20 && !seen.includes("bad sql"); i++) {
    await $.tool.call({ tool: "Bash", command: "git push origin HEAD" });
    const ok = await $.tool.call({ tool: "Bash", command: "true" });
    seen += JSON.stringify(ok.context ?? []);
  }
  expect(seen).toContain("bad sql");
});

test("a file that fails and then passes counts as fixed before push", async ($, on) => {
  const held = new Map<string, unknown>();
  on("store.get", (_, e) => ({
    value: held.get((e as { key: string }).key),
  }));
  on("store.set", (_, e) => {
    const { key, value } = e as { key: string; value: unknown };
    held.set(key, value);
    return { value: undefined };
  });
  on("clock.now", () => ({ value: 0 }));
  on("ui.open", () => ({ value: { isPlaced: true } }));
  on("ui.status", () => ({ value: undefined }));
  on("ui.toast", () => ({ value: undefined }));
  on("ui.log", () => ({ value: undefined }));
  on("fs.read", () => ({ value: RULES }));
  let edits = 0;
  on("process.run", (_, e) => {
    const argv = (e as { argv: string[] }).argv;
    if (argv[0] === "git" && argv[1] === "rev-parse") {
      return { value: { exitCode: 0, stdout: "/repo\n", stderr: "" } };
    }
    if (argv[0] === "git") {
      return { value: { exitCode: 0, stdout: `h${edits}\n`, stderr: "" } };
    }
    return {
      value: { exitCode: edits === 1 ? 1 : 0, stdout: "", stderr: "bad" },
    };
  });
  on("tool.call", () => ({ result: {} }));

  const settle = async () => {
    for (let i = 0; i < 20; i++) {
      await $.tool.call({ tool: "Bash", command: "true" });
    }
  };
  edits = 1;
  await $.tool.call({
    tool: "Edit",
    file_path: FILE,
    old_string: "a",
    new_string: "b",
  });
  await settle();
  edits = 2;
  await $.tool.call({
    tool: "Edit",
    file_path: FILE,
    old_string: "b",
    new_string: "c",
  });
  await settle();

  const stats = held.get("stats") as Record<string, number>;
  expect(stats.checks_failed).toBe(1);
  expect(stats.fixed_before_push).toBe(1);
});
