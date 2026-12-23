import { spawn, spawnSync } from "node:child_process";
import {
  type Dirent,
  existsSync,
  lstatSync,
  mkdtempSync,
  readdirSync,
  readlinkSync,
  realpathSync,
  rmdirSync,
  statSync,
} from "node:fs";
import { tmpdir } from "node:os";
import { isAbsolute, join } from "node:path";

// The Bash tool runs each command in fresh user, mount, pid, net, ipc and uts
// namespaces. The root is an empty tmpfs holding read-only binds of the system
// directories, a few /etc files and the checkout; /proc is an empty tmpfs, the
// old root is detached, and bash runs without capabilities, under resource
// limits, in a fresh session keyring. Nothing runs if any of that fails.
//
// The setup shell stays the pid namespace's init, so the command cannot clear
// the death signal that ties the namespace to unshare, and unshare dies with
// this process. Memory is bounded only per process (RLIMIT_DATA): without a
// cgroup, up to BASH_LIMITS.nproc processes can each use that much.

export const BASH_TIMEOUT_MS = 120_000;
export const BASH_MAX_OUTPUT_BYTES = 30_000;
const EXIT_GRACE_MS = 1000;
export const SANDBOX_PATH =
  "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin";
export const SANDBOX_HOME = "/home/sandbox";

export const BASH_DESCRIPTION =
  "Runs a bash command in a sandbox with the repository as its working directory. The repository is read-only, there is no network, and only the system's tools are installed. Output is capped and a command stops after 120 seconds.";

// prlimit options; nproc counts only the sandbox's own user namespace.
export const BASH_LIMITS = {
  nproc: 64,
  data: 1024 ** 3,
  fsize: 64 * 1024 ** 2,
  cpu: BASH_TIMEOUT_MS / 1000,
  core: 0,
};

const KEYCTL_SYSCALL: Partial<Record<NodeJS.Architecture, number>> = {
  x64: 250,
  arm64: 219,
};
const KEYCTL_JOIN_SESSION_KEYRING = 1;

const UNSHARE_FLAGS = [
  "--user",
  "--map-root-user",
  "--net",
  "--pid",
  "--ipc",
  "--uts",
  "--mount",
  "--propagation",
  "private",
  "--fork",
  "--kill-child",
];

const SYSTEM_DIRS = ["/usr", "/bin", "/sbin", "/lib", "/lib32", "/lib64"];
const ETC_FILES = [
  "passwd",
  "group",
  "nsswitch.conf",
  "ld.so.cache",
  "ld.so.conf",
  "ld.so.conf.d",
  "alternatives",
  "localtime",
];
const DEVICES = ["null", "zero", "full", "random", "urandom"];

// Kept from the checkout's git config files; everything else (remotes, http
// extra headers, credential helpers, url rewrites, includes) is dropped.
const GIT_CORE_KEYS = new Set([
  "repositoryformatversion",
  "filemode",
  "bare",
  "logallrefupdates",
  "ignorecase",
  "precomposeunicode",
  "symlinks",
  "autocrlf",
  "eol",
  "commitgraph",
  "multipackindex",
  "sparsecheckout",
  "sparsecheckoutcone",
  "abbrev",
  "quotepath",
]);
const MAX_GIT_CONFIGS = 64;

// [op, source, destination]. Destinations are absolute paths in the sandbox.
// dir: an empty directory; tmp: a world-writable one; link: a symlink to
// source; write: a file whose content is source; dev: a device node bound
// from the host; ro: a host file or directory bound read-only; over: a file
// already in the sandbox bound read-only over destination.
export type Step = [
  op: "dir" | "tmp" | "link" | "write" | "dev" | "ro" | "over",
  source: string,
  destination: string,
];

export class SandboxUnavailable extends Error {
  constructor(reason: string) {
    super(`Bash is unavailable: ${reason}. The command did not run.`);
    this.name = "SandboxUnavailable";
  }
}

const PRLIMIT_ARGS = Object.entries(BASH_LIMITS)
  .map(([name, value]) => `--${name}=${value}:${value}`)
  .join(" ");

// Joins an anonymous session keyring, tells the parent the sandbox is ready,
// and execs its arguments.
const JOIN_KEYRING = [
  `syscall(${KEYCTL_SYSCALL[process.arch] ?? -1}, ${KEYCTL_JOIN_SESSION_KEYRING}, 0) >= 0 or die "could not join a new session keyring: $!\\n";`,
  `open(READY, ">&=", 3) and syswrite(READY, "ready") and close(READY) or die "could not signal readiness: $!\\n";`,
  `exec { $ARGV[0] } @ARGV or die "could not run $ARGV[0]: $!\\n";`,
].join(" ");

export const SETUP_SCRIPT = `set -eu
root=$1 cwd=$2 cmd=$3
shift 3
mount -t tmpfs -o size=64m,mode=0755,nosuid,nodev faire-sandbox "$root"
while [ $# -ge 3 ]; do
  op=$1 src=$2 dst=$root$3
  shift 3
  mkdir -p "\${dst%/*}"
  case $op in
    dir) mkdir -p "$dst" ;;
    tmp) mkdir -p "$dst"; chmod 1777 "$dst" ;;
    link) ln -s "$src" "$dst" ;;
    write) printf '%s' "$src" > "$dst" ;;
    dev) : > "$dst"; mount --bind "$src" "$dst" ;;
    ro|over)
      if [ "$op" = over ]; then src=$root$src; fi
      if [ -d "$src" ]; then mkdir -p "$dst"; elif [ ! -e "$dst" ]; then : > "$dst"; fi
      mount --bind "$src" "$dst"
      mount -o remount,bind,ro,nosuid,nodev "$dst" ;;
    *) echo "unknown sandbox step $op" >&2; exit 1 ;;
  esac
done
mkdir -p "$root/.old" "$root/proc"
# After pivot_root, umount finds /proc/self/mountinfo only through the old root.
ln -s /.old/proc/self "$root/proc/self"
cd "$root"
pivot_root . .old
umount -l /.old
rmdir /.old
mount -t tmpfs -o ro,size=4k,nosuid,nodev,noexec faire-proc /proc
for tool in prlimit perl setpriv bash; do command -v "$tool" >/dev/null; done
cd "$cwd"
status=0
prlimit ${PRLIMIT_ARGS} -- perl -e '${JOIN_KEYRING}' -- setpriv --no-new-privs --bounding-set=-all --inh-caps=-all --ambient-caps=-all -- bash -c "$cmd" || status=$?
exit "$status"
`;

export function sandboxEnv(): Record<string, string> {
  return {
    PATH: SANDBOX_PATH,
    HOME: SANDBOX_HOME,
    LANG: "C.UTF-8",
    TERM: "dumb",
  };
}

function quoteGitValue(value: string): string {
  return `"${value.replaceAll("\\", "\\\\").replaceAll('"', '\\"')}"`;
}

// `listing` is `git config --list -z` output: key, newline, value, NUL.
export function sanitizeGitConfig(listing: string): string {
  const sections: Record<"core" | "extensions", string[]> = {
    core: [],
    extensions: [],
  };
  for (const entry of listing.split("\0")) {
    const at = entry.indexOf("\n");
    const key = at === -1 ? entry : entry.slice(0, at);
    const value = at === -1 ? "true" : entry.slice(at + 1);
    const [section, ...rest] = key.split(".");
    const name = rest.join(".");
    if (value.includes("\n") || !/^[a-z0-9-]+$/i.test(name)) continue;
    if (section === "core" && GIT_CORE_KEYS.has(name.toLowerCase()))
      sections.core.push(`\t${name} = ${quoteGitValue(value)}`);
    else if (section === "extensions")
      sections.extensions.push(`\t${name} = ${quoteGitValue(value)}`);
  }
  return Object.entries(sections)
    .filter(([, lines]) => lines.length > 0)
    .map(([name, lines]) => `[${name}]\n${lines.join("\n")}\n`)
    .join("");
}

function readGitConfig(path: string): string {
  const run = spawnSync("git", ["config", "--file", path, "--list", "-z"], {
    cwd: "/",
    env: { PATH: SANDBOX_PATH },
    encoding: "utf8",
    timeout: 10_000,
  });
  if (run.error !== undefined)
    throw new SandboxUnavailable(
      `could not read ${path} with git: ${run.error.message}`,
    );
  if (run.status !== 0)
    throw new SandboxUnavailable(
      `git could not parse ${path}: ${run.stderr.trim()}`,
    );
  return run.stdout;
}

// Skipped only directly under .git: a submodule or worktree may share a name.
const GIT_SKIP_DIRS = new Set(["objects", "refs", "logs", "hooks", "lfs"]);
const GIT_CONFIG_NAMES = new Set(["config", "config.worktree"]);

// Every git config file under the checkout's .git directory, submodules and
// worktrees included. A .git that is a file or symlink, or a symlinked config
// or directory inside it, could lead to a config this cannot sanitize.
export function gitConfigFiles(checkout: string): string[] {
  const gitDir = join(checkout, ".git");
  const stat = lstatSync(gitDir, { throwIfNoEntry: false });
  if (stat === undefined) return [];
  if (!stat.isDirectory())
    throw new SandboxUnavailable(
      `${gitDir} is not a directory, so its git config cannot be sanitized`,
    );
  const found: string[] = [];
  const walk = (dir: string) => {
    let entries: Dirent[];
    try {
      entries = readdirSync(dir, { withFileTypes: true });
    } catch {
      return;
    }
    for (const entry of entries) {
      // Inside any git dir (one with a HEAD), not only the top-level one.
      if (GIT_SKIP_DIRS.has(entry.name) && existsSync(join(dir, "HEAD")))
        continue;
      const path = join(dir, entry.name);
      if (
        entry.isSymbolicLink() &&
        (GIT_CONFIG_NAMES.has(entry.name) ||
          statSync(path, { throwIfNoEntry: false })?.isDirectory())
      )
        throw new SandboxUnavailable(
          `${path} is a symlink, so the git config it leads to cannot be sanitized`,
        );
      if (entry.isDirectory()) walk(path);
      else if (entry.isFile() && GIT_CONFIG_NAMES.has(entry.name))
        found.push(path);
    }
  };
  walk(gitDir);
  if (found.length > MAX_GIT_CONFIGS)
    throw new SandboxUnavailable(
      `the checkout has more than ${MAX_GIT_CONFIGS} git config files`,
    );
  return found.sort();
}

function systemSteps(): Step[] {
  const steps: Step[] = [];
  for (const dir of SYSTEM_DIRS) {
    const stat = lstatSync(dir, { throwIfNoEntry: false });
    if (stat?.isSymbolicLink()) steps.push(["link", readlinkSync(dir), dir]);
    else if (stat?.isDirectory()) steps.push(["ro", dir, dir]);
  }
  for (const name of ETC_FILES) {
    const path = `/etc/${name}`;
    if (existsSync(path)) steps.push(["ro", path, path]);
  }
  for (const name of DEVICES) {
    const path = `/dev/${name}`;
    if (existsSync(path)) steps.push(["dev", path, path]);
  }
  return steps;
}

// The sandbox's filesystem, in the order the setup script builds it.
export function sandboxSteps(
  checkout: string,
  gitConfigs: { path: string; content: string }[],
  system: Step[] = systemSteps(),
): Step[] {
  return [
    ...system,
    ["dir", "-", "/proc"],
    ["tmp", "-", "/tmp"],
    ["dir", "-", SANDBOX_HOME],
    ["write", "[safe]\n\tdirectory = *\n", `${SANDBOX_HOME}/.gitconfig`],
    ["ro", checkout, checkout],
    ...gitConfigs.flatMap(({ path, content }, i): Step[] => {
      const copy = `/.sandbox/git-config-${i}`;
      return [
        ["write", content, copy],
        ["over", copy, path],
      ];
    }),
  ];
}

export function unshareArgs(
  root: string,
  cwd: string,
  command: string,
  steps: Step[],
): string[] {
  return [
    ...UNSHARE_FLAGS,
    "--",
    "/bin/sh",
    "-c",
    SETUP_SCRIPT,
    "faire-sandbox",
    root,
    cwd,
    command,
    ...steps.flat(),
  ];
}

export type BashOptions = {
  checkout: string;
  timeoutMs?: number;
  maxBytes?: number;
  unshareBin?: string;
  steps?: Step[];
};

function resolveCheckout(checkout: string): string {
  let real: string;
  try {
    real = realpathSync.native(checkout);
  } catch {
    throw new SandboxUnavailable(`the checkout ${checkout} does not exist`);
  }
  if (!isAbsolute(real) || real === "/")
    throw new SandboxUnavailable(`refusing the checkout ${real}`);
  return real;
}

export async function runBash(
  command: string,
  options: BashOptions,
): Promise<string> {
  if (command.includes("\0"))
    throw new SandboxUnavailable("the command contains a NUL byte");
  const checkout = resolveCheckout(options.checkout);
  const steps =
    options.steps ??
    sandboxSteps(
      checkout,
      gitConfigFiles(checkout).map((path) => ({
        path,
        content: sanitizeGitConfig(readGitConfig(path)),
      })),
    );
  const timeoutMs = options.timeoutMs ?? BASH_TIMEOUT_MS;
  const maxBytes = options.maxBytes ?? BASH_MAX_OUTPUT_BYTES;
  const root = mkdtempSync(join(tmpdir(), "faire-sandbox-"));
  try {
    return await spawnSandboxed(
      options.unshareBin ?? "unshare",
      unshareArgs(root, checkout, command, steps),
      timeoutMs,
      maxBytes,
    );
  } finally {
    rmdirSync(root);
  }
}

function spawnSandboxed(
  unshare: string,
  args: string[],
  timeoutMs: number,
  maxBytes: number,
): Promise<string> {
  return new Promise((resolvePromise, reject) => {
    const child = spawn("setpriv", ["--pdeathsig", "KILL", unshare, ...args], {
      cwd: "/",
      env: sandboxEnv(),
      stdio: ["ignore", "pipe", "pipe", "pipe"],
      detached: true,
    });
    const chunks: Buffer[] = [];
    let bytes = 0;
    let signal = "";
    let truncated = false;
    let timedOut = false;
    const kill = () => {
      try {
        process.kill(-(child.pid as number), "SIGKILL");
      } catch {
        child.kill("SIGKILL");
      }
    };
    const collect = (chunk: Buffer) => {
      if (truncated) return;
      chunks.push(chunk);
      bytes += chunk.length;
      if (bytes > maxBytes) {
        truncated = true;
        kill();
      }
    };
    child.stdout?.on("data", collect);
    child.stderr?.on("data", collect);
    (child.stdio[3] as NodeJS.ReadableStream).on(
      "data",
      (chunk: Buffer) => (signal += chunk.toString()),
    );
    const timer = setTimeout(() => {
      timedOut = true;
      kill();
    }, timeoutMs);
    child.on("error", (error: NodeJS.ErrnoException) => {
      clearTimeout(timer);
      reject(
        new SandboxUnavailable(
          error.code === "ENOENT"
            ? "setpriv (util-linux) is not installed"
            : error.message,
        ),
      );
    });
    let settled = false;
    let grace: NodeJS.Timeout | undefined;
    const settle = (code: number | null) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      clearTimeout(grace);
      for (const stream of child.stdio) stream?.destroy();
      const output = Buffer.concat(chunks).subarray(0, maxBytes).toString();
      if (signal !== "ready") {
        reject(
          new SandboxUnavailable(
            timedOut
              ? "the sandbox did not start in time"
              : `the sandbox could not be set up (exit ${code}): ${output.trim().slice(-2000)}`,
          ),
        );
        return;
      }
      const shown = output === "" ? "(no output)" : output.replace(/\n$/, "");
      if (truncated) {
        resolvePromise(
          `${shown}\n(output truncated at ${maxBytes} bytes; the command was stopped)`,
        );
      } else if (timedOut) {
        reject(
          new Error(
            `${shown}\n(timed out after ${timeoutMs / 1000} s; the command was stopped)`,
          ),
        );
      } else if (code !== 0) {
        reject(new Error(`${shown}\n(exit code ${code})`));
      } else resolvePromise(shown);
    };
    // Output still in flight drains before close; a process that kept a pipe
    // open past unshare's exit cannot hold the call open.
    child.on("exit", (code) => {
      grace = setTimeout(() => settle(code), EXIT_GRACE_MS);
      child.on("close", () => settle(code));
    });
  });
}
