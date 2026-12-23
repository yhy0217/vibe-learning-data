import collections
import sys

SHARED_DIRS = {
    "core",
    "protos",
    "events",
    "misk-core",
    "bazel",
    "build-logic",
    "build-logic-commons",
    "scripts",
    "docker",
    "detekt-rules",
    "gradle",
    "jenkins",
    "tools",
    "frontend",
    "styleguide",
    "release-tool",
    "settings-boss",
    "infra-checker",
    "backfila",
    "delayer",
    "crdb-reverse",
    "crdb-reverse-syncer",
    "prerelease-data-wiper",
    "prerelease-k8s-scaler",
    "sandbox-settings-seeder",
    "test-distribution-scheduler",
    "test-distribution-worker",
    "test-distribution-test-executor",
    "internal-tools",
    "appdash",
    "ai-bridge",
    "switchboard",
    "onboarding-proj",
    "github-actions",
    "docs",
    "testing",
    "api-dumper",
    "agent-dojo",
    "samurai-sandman",
    "es-plugins",
    "ml-feature-dsl",
    "pre-push-validation",
    "codebase-cli",
    "yawn",
    "datascience",
    "worktrees",
    "tmp",
    "scratch",
    "misc",
    "thoughts",
    "trunk",
}
NON_MODULE_SEGMENTS = {"src", "config", "docs", "scripts", "build", "gradle"}
ORDERS_CREDITED_PREFIXES = ("backend/", "orders/orders-migrating/")


def module(path):
    segments = path.split("/")
    parts = [segments[0]]
    for segment in segments[1:3]:
        if segment in NON_MODULE_SEGMENTS or "." in segment:
            break
        parts.append(segment)
    return ":" + ":".join(parts)


def read_tsv(path):
    rows = collections.defaultdict(list)
    for line in open(path):
        sha, value = line.rstrip("\n").split("\t", 1)
        rows[sha].append(value)
    return rows


def classify(monolith_modules, paths, closure):
    backend = [
        m for m in monolith_modules if m == ":backend" or m.startswith(":backend:")
    ]
    if backend:
        return "backend-code", backend, ""
    in_closure = [p for p in paths if p in closure]
    orders = [p for p in in_closure if p.startswith(ORDERS_CREDITED_PREFIXES)]
    shipped = [p for p in in_closure if p not in orders]
    service = [p for p in shipped if p.split("/")[0] not in SHARED_DIRS]
    if service:
        return "loaded-service-module", sorted({module(p) for p in service}), service[0]
    if shipped:
        return (
            "shared-dependency-only",
            sorted({module(p) for p in shipped}),
            shipped[0],
        )
    if orders:
        return "orders-code-only", sorted({module(p) for p in orders}), orders[0]
    return "nothing-ships-today", monolith_modules, ""


def main(closure_path, commits_path, files_path):
    closure = set(open(closure_path).read().split())
    files = read_tsv(files_path)
    for sha, values in sorted(read_tsv(commits_path).items()):
        monolith_modules = [m.strip() for m in values[0].split(",") if m.strip()]
        kind, via, example = classify(monolith_modules, files.get(sha, []), closure)
        print(sha, kind, ", ".join(via), example, sep="\t")


if __name__ == "__main__":
    main(*sys.argv[1:4])
