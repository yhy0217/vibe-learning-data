import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import {
  mkdirSync,
  readFileSync,
  renameSync,
  symlinkSync,
  writeFileSync,
} from "node:fs";
import { join } from "node:path";
import { test } from "node:test";
import {
  BASH_LIMITS,
  BASH_MAX_OUTPUT_BYTES,
  SANDBOX_HOME,
  SANDBOX_PATH,
  SETUP_SCRIPT,
  type Step,
  gitConfigFiles,
  runBash,
  sandboxEnv,
  sandboxSteps,
  sanitizeGitConfig,
  unshareArgs,
} from "./bash.ts";
import { tempDir } from "./testing/layout.ts";

const SECRET = "bash-unit-secret";

function git(cwd: string, ...args: string[]): string {
  return execFileSync("git", args, {
    cwd,
    encoding: "utf8",
    env: { PATH: process.env.PATH ?? "", HOME: cwd },
  }).trim();
}

function repo(): string {
  const checkout = join(tempDir(), "checkout");
  mkdirSync(join(checkout, "src"), { recursive: true });
  writeFileSync(join(checkout, "src", "app.ts"), "a\nb\nretries\n");
  git(checkout, "init", "--quiet", "--initial-branch=main");
  git(checkout, "add", "-A");
  git(
    checkout,
    "-c",
    "user.name=u",
    "-c",
    "user.email=u@example.com",
    "commit",
    "--quiet",
    "-m",
    "first commit",
  );
  git(
    checkout,
    "config",
    "http.https://github.com/.extraheader",
    `AUTHORIZATION: basic ${SECRET}`,
  );
  git(
    checkout,
    "remote",
    "add",
    "origin",
    `https://x-access-token:${SECRET}@github.com/o/r`,
  );
  return checkout;
}

test("the sandbox env is a fixed PATH, a scratch HOME and locale basics, nothing inherited", () => {
  process.env.BASH_UNIT_PARENT_SECRET = SECRET;
  try {
    assert.deepEqual(sandboxEnv(), {
      PATH: SANDBOX_PATH,
      HOME: SANDBOX_HOME,
      LANG: "C.UTF-8",
      TERM: "dumb",
    });
  } finally {
    delete process.env.BASH_UNIT_PARENT_SECRET;
  }
});

test("unshare gets new user, net, pid, ipc, uts and mount namespaces, and the command only as an argument", () => {
  const steps: Step[] = [["ro", "/usr", "/usr"]];
  const args = unshareArgs("/r", "/co", "echo $HOME; rm -rf /", steps);
  const at = args.indexOf("--");
  for (const flag of [
    "--user",
    "--map-root-user",
    "--net",
    "--pid",
    "--ipc",
    "--uts",
    "--mount",
    "--fork",
    "--kill-child",
  ])
    assert.ok(args.slice(0, at).includes(flag), flag);
  assert.deepEqual(args.slice(at), [
    "--",
    "/bin/sh",
    "-c",
    SETUP_SCRIPT,
    "faire-sandbox",
    "/r",
    "/co",
    "echo $HOME; rm -rf /",
    "ro",
    "/usr",
    "/usr",
  ]);
  assert.ok(!SETUP_SCRIPT.includes("rm "), "setup never removes files");
  assert.match(SETUP_SCRIPT, /pivot_root \. \.old\numount -l \/\.old/);
  assert.match(SETUP_SCRIPT, /--bounding-set=-all/);
  assert.ok(!/^exec .*setpriv/m.test(SETUP_SCRIPT), "setup stays pid 1");
});

test("the sandbox root holds the system dirs, an empty /proc, scratch /tmp and HOME, the checkout read-only, and clean git configs over the real ones", () => {
  const system: Step[] = [
    ["link", "usr/bin", "/bin"],
    ["ro", "/usr", "/usr"],
  ];
  const steps = sandboxSteps(
    "/work/co",
    [{ path: "/work/co/.git/config", content: "[core]\n" }],
    system,
  );
  assert.deepEqual(steps, [
    ...system,
    ["dir", "-", "/proc"],
    ["tmp", "-", "/tmp"],
    ["dir", "-", SANDBOX_HOME],
    ["write", "[safe]\n\tdirectory = *\n", `${SANDBOX_HOME}/.gitconfig`],
    ["ro", "/work/co", "/work/co"],
    ["write", "[core]\n", "/.sandbox/git-config-0"],
    ["over", "/.sandbox/git-config-0", "/work/co/.git/config"],
  ]);
  const real = sandboxSteps("/work/co", []);
  const sources = real.filter(([op]) => op === "ro").map(([, src]) => src);
  for (const src of sources)
    assert.ok(
      /^\/(usr|bin|sbin|lib|lib32|lib64)$/.test(src) ||
        src.startsWith("/etc/") ||
        src === "/work/co",
      `binds ${src}`,
    );
  for (const secret of ["/etc/gitconfig", "/etc/shadow", "/home", "/root"])
    assert.ok(!sources.includes(secret), `binds ${secret}`);
});

test("git configs keep core and extensions settings and drop remotes, headers, credentials and includes", () => {
  const listing = [
    "core.repositoryformatversion\n1",
    "core.bare\nfalse",
    "core.sshcommand\nssh -i /secret",
    "extensions.objectformat\nsha256",
    `remote.origin.url\nhttps://x-access-token:${SECRET}@github.com/o/r`,
    `http.https://github.com/.extraheader\nAUTHORIZATION: basic ${SECRET}`,
    "credential.helper\nstore",
    "include.path\n/runner/creds.config",
    `url.https://${SECRET}@github.com/.insteadof\nhttps://github.com/`,
    'core.abbrev\n12"\\',
    "",
  ].join("\0");
  assert.equal(
    sanitizeGitConfig(listing),
    '[core]\n\trepositoryformatversion = "1"\n\tbare = "false"\n\tabbrev = "12\\"\\\\"\n[extensions]\n\tobjectformat = "sha256"\n',
  );
});

test("every git config file under .git is found, submodules and worktrees named like skipped dirs included", () => {
  const checkout = repo();
  const gitDir = join(checkout, ".git");
  for (const dir of ["modules/sub", "modules/lfs", "worktrees/objects", "lfs"])
    mkdirSync(join(gitDir, dir), { recursive: true });
  writeFileSync(join(gitDir, "modules", "sub", "config"), "");
  writeFileSync(join(gitDir, "modules", "lfs", "config"), "");
  writeFileSync(join(gitDir, "worktrees", "objects", "config.worktree"), "");
  writeFileSync(join(gitDir, "lfs", "config"), "");
  // A submodule's own object store is skipped like the top-level one.
  writeFileSync(
    join(gitDir, "modules", "sub", "HEAD"),
    "ref: refs/heads/main\n",
  );
  mkdirSync(join(gitDir, "modules", "sub", "objects", "pack"), {
    recursive: true,
  });
  writeFileSync(
    join(gitDir, "modules", "sub", "objects", "pack", "config"),
    "",
  );
  assert.deepEqual(gitConfigFiles(checkout), [
    join(gitDir, "config"),
    join(gitDir, "modules", "lfs", "config"),
    join(gitDir, "modules", "sub", "config"),
    join(gitDir, "worktrees", "objects", "config.worktree"),
  ]);
  assert.deepEqual(gitConfigFiles(tempDir()), []);
});

test("a .git file or symlink, or a symlinked config or directory under .git, fails closed", () => {
  const unsanitizable = /Bash is unavailable: .* cannot be sanitized/;
  const elsewhere = repo();

  const linkedGit = tempDir();
  symlinkSync(join(elsewhere, ".git"), join(linkedGit, ".git"));
  assert.throws(() => gitConfigFiles(linkedGit), unsanitizable);

  const gitFile = tempDir();
  writeFileSync(join(gitFile, ".git"), `gitdir: ${join(elsewhere, ".git")}\n`);
  assert.throws(() => gitConfigFiles(gitFile), unsanitizable);

  const linkedConfig = repo();
  const config = join(linkedConfig, ".git", "config");
  renameSync(config, join(linkedConfig, "plain"));
  symlinkSync("../plain", config);
  assert.throws(() => gitConfigFiles(linkedConfig), unsanitizable);

  const linkedModule = repo();
  mkdirSync(join(linkedModule, ".git", "modules"));
  symlinkSync(
    join(elsewhere, ".git"),
    join(linkedModule, ".git", "modules", "sub"),
  );
  assert.throws(() => gitConfigFiles(linkedModule), unsanitizable);
});

test("a command sees the checkout read-only, git works, and no secret, network or process is reachable", async () => {
  const checkout = repo();
  mkdirSync(join(checkout, ".git", "modules", "lfs"), { recursive: true });
  writeFileSync(
    join(checkout, ".git", "modules", "lfs", "config"),
    `[http]\n\textraheader = AUTHORIZATION: basic ${SECRET}\n`,
  );
  process.env.BASH_UNIT_PARENT_SECRET = SECRET;
  try {
    const run = (command: string) =>
      runBash(command, { checkout }).then(
        (out) => ({ ok: true, out }),
        (error: Error) => ({ ok: false, out: error.message }),
      );
    const said = {
      log: await run("git log -1 --format=%s"),
      rg: await run("rg -n retries"),
      wc: await run("wc -l src/app.ts"),
      gitConfig: await run("cat .git/config; git config --list"),
      submodule: await run("cat .git/modules/lfs/config"),
      env: await run("env"),
      environ: await run("cat /proc/self/environ"),
      parent: await run("cat /proc/$PPID/environ; cat /proc/1/environ"),
      proc: await run("ls -A /proc"),
      root: await run("ls -A /"),
      write: await run("echo x > src/app.ts"),
      net: await run("exec 3<>/dev/tcp/1.1.1.1/443"),
      remount: await run("mount -o remount,rw $PWD"),
    };
    assert.deepEqual(said.log, { ok: true, out: "first commit" });
    assert.deepEqual(said.rg, { ok: true, out: "src/app.ts:3:retries" });
    assert.deepEqual(said.wc, { ok: true, out: "3 src/app.ts" });
    assert.equal(said.gitConfig.ok, true);
    assert.match(said.gitConfig.out, /repositoryformatversion/);
    assert.ok(!said.gitConfig.out.includes("github.com"));
    assert.equal(said.submodule.ok, true);
    assert.equal(said.proc.out, "(no output)");
    const allowed =
      /^(\.sandbox|bin|dev|etc|home|lib|lib32|lib64|proc|sbin|tmp|usr)$/;
    for (const entry of said.root.out.trim().split("\n"))
      assert.match(entry, allowed);
    for (const name of ["environ", "parent", "write", "net", "remount"])
      assert.equal(said[name as keyof typeof said].ok, false, name);
    assert.match(said.write.out, /Read-only file system/);
    assert.match(said.net.out, /Network is unreachable/);
    for (const [name, result] of Object.entries(said))
      assert.ok(!result.out.includes(SECRET), `${name} leaked the secret`);
    assert.equal(
      readFileSync(join(checkout, "src", "app.ts"), "utf8"),
      "a\nb\nretries\n",
    );
  } finally {
    delete process.env.BASH_UNIT_PARENT_SECRET;
  }
});

test("output past the cap is cut and the command stopped", async () => {
  const out = await runBash("yes", { checkout: tempDir(), maxBytes: 1000 });
  assert.match(
    out,
    /\(output truncated at 1000 bytes; the command was stopped\)$/,
  );
  assert.ok(out.length < 1100);
  assert.equal(BASH_MAX_OUTPUT_BYTES, 30_000);
});

// The kernel reaps the rest of the pid namespace just after its init dies.
async function assertNoSurvivor(program: string, needle: string) {
  const survivors = () =>
    execFileSync("ps", ["-eo", "stat=,args="], { encoding: "utf8" })
      .split("\n")
      .map((l) => l.trim().split(/\s+/))
      .filter(
        ([stat, ...args]) =>
          !stat?.startsWith("Z") &&
          args[0] === program &&
          args.join(" ").includes(needle),
      );
  for (let i = 0; i < 20 && survivors().length > 0; i++)
    await new Promise((done) => setTimeout(done, 100));
  assert.deepEqual(survivors(), [], "a sandboxed process survived");
}

test("a command past the timeout is killed with everything it started", async () => {
  const started = Date.now();
  await assert.rejects(
    runBash("(setsid sleep 61.4142 &); sleep 61.4142", {
      checkout: tempDir(),
      timeoutMs: 500,
    }),
    /timed out after 0.5 s/,
  );
  assert.ok(Date.now() - started < 10_000);
  await assertNoSurvivor("sleep", "61.4142");
});

test("a command that clears its death signal and leaves the session is still killed at the timeout", async () => {
  const started = Date.now();
  await assert.rejects(
    runBash(
      'python3 -c "import os,time,ctypes; ctypes.CDLL(None).prctl(1,0); os.setsid(); time.sleep(77.456)"',
      { checkout: tempDir(), timeoutMs: 1000 },
    ),
    /timed out after 1 s/,
  );
  assert.ok(Date.now() - started < 10_000);
  await assertNoSurvivor("python3", "77.456");
});

test("a command runs under process, memory, file size and CPU limits, and a fork bomb or a huge allocation fails fast", async () => {
  const checkout = tempDir();
  const limits = await runBash("for f in u d f t c; do ulimit -$f; done", {
    checkout,
  });
  assert.deepEqual(limits.split("\n"), [
    String(BASH_LIMITS.nproc),
    String(BASH_LIMITS.data / 1024),
    String(BASH_LIMITS.fsize / 1024),
    String(BASH_LIMITS.cpu),
    "0",
  ]);
  const started = Date.now();
  const forks = await runBash(
    "perl -e 'my $n = 0; while (defined(my $pid = fork)) { if (!$pid) { sleep 30; exit } $n++ } print \"$n\\n\"'",
    { checkout, timeoutMs: 20_000 },
  );
  assert.ok(Number(forks) < BASH_LIMITS.nproc, forks);
  await assert.rejects(
    runBash('perl -e \'$x = "a" x (8 * 1024 ** 3); print "allocated\\n"\'', {
      checkout,
      timeoutMs: 20_000,
    }),
    (error: Error) =>
      /Out of memory/.test(error.message) &&
      !error.message.includes("allocated"),
  );
  assert.ok(Date.now() - started < 10_000);
  assert.equal(
    execFileSync("echo", ["parent ok"], { encoding: "utf8" }),
    "parent ok\n",
  );
});

test(
  "a command gets its own session keyring",
  { skip: process.arch !== "x64" },
  async () => {
    const sessionKeyring = "perl -e 'print syscall(250, 0, -3, 0)'";
    const outside = execFileSync("/bin/sh", ["-c", sessionKeyring], {
      encoding: "utf8",
    });
    const inside = await runBash(sessionKeyring, { checkout: tempDir() });
    assert.match(inside, /^[1-9][0-9]*$/);
    assert.notEqual(inside, outside);
  },
);

test("a non-zero exit is an error that carries the output", async () => {
  await assert.rejects(
    runBash("echo nope; exit 3", { checkout: tempDir() }),
    /: nope\n\(exit code 3\)$/,
  );
});

test("fails closed: without unshare, or when a mount fails, nothing runs", async () => {
  const marker = "command-ran-5e0c";
  const command = `echo ${marker}`;
  const didNotRun = (pattern: RegExp) => (error: Error) =>
    pattern.test(error.message) && !error.message.includes(marker);
  await assert.rejects(
    runBash(command, {
      checkout: tempDir(),
      unshareBin: "/nonexistent/unshare",
    }),
    didNotRun(
      /Bash is unavailable: .*\/nonexistent\/unshare.*The command did not run\./s,
    ),
  );
  await assert.rejects(
    runBash(command, {
      checkout: tempDir(),
      steps: [["ro", "/nonexistent-source", "/x"]],
    }),
    didNotRun(/Bash is unavailable: the sandbox could not be set up/),
  );
  await assert.rejects(
    runBash(command, { checkout: join(tempDir(), "missing") }),
    didNotRun(/Bash is unavailable/),
  );
});
