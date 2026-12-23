---
name: prod-issue-bisect
description: >
  Identify the most likely offending commits causing a production issue from a git SHA range.
  Use this skill whenever the user provides a git commit range (SHA..SHA) along with a production
  problem description and wants to find which commit(s) likely caused it. Also trigger when the
  user mentions "which commit broke prod", "find the bad commit", "bisect this deploy",
  "what caused this regression", or any variant of narrowing down a prod issue to specific commits.
  Even if the user doesn't say "bisect" explicitly — if they have a commit range and a prod symptom,
  this skill applies.
disable-model-invocation: true
metadata:
  id: cefd14a1-9811-46fa-8abc-bb3f8f748bf6
  version: 2
  product_area: INFRA
---

# Prod Issue Bisect

Given a git SHA range and a description of a production problem, identify the commits most likely
responsible, ranked by likelihood with clear explanations.

## Inputs

1. **SHA range** — e.g., `abc123..def456`
2. **Problem description** — what's happening in prod (errors, latency spikes, data corruption, etc.)

## Assumptions

The root cause exists somewhere in the provided commit range. Your job is to find it and rank
the candidates — don't conclude "it's probably not in this range" unless the evidence is
overwhelming. The user has already narrowed down the deploy window; trust that.

That said, if the range contains fewer than 5 commits, flag this to the user as a sanity check:
"This range only has N commits — are you sure this is the full deploy range?" Then proceed with
the analysis anyway.

## Strategy: Two-Pass Triage

The commit range can contain hundreds of commits. Reading every diff in full would be slow and
wasteful. Instead, use a two-pass approach that mirrors how a senior engineer would investigate:
start broad, then go deep on the suspects.

### Pass 1: Commit Message Scan

Get all commits in the range with their messages and changed file paths:

```bash
git log --oneline --name-only <range>
```

Score each commit by how likely it is to be related to the problem based on:

- **Commit message relevance** — does it mention the affected system, feature, or symptom?
- **Files changed** — do the file paths touch areas related to the problem?
- **High-risk file patterns** — see the risk signals section below

From this pass, select the top ~10-15 candidates for deep analysis. If the range has fewer than
15 commits total, just analyze them all.

### Pass 2: Deep Diff Analysis

For each candidate from Pass 1, read the full diff:

```bash
git show <sha> --stat
git show <sha> -- <relevant-files>
```

Focus the diff reading on files relevant to the problem. For a candidate that changed 30 files,
you don't need to read the test file changes — focus on the production code paths that relate to
the symptom.

Analyze each candidate for:

- **Direct causation** — does this change directly affect the failing code path?
- **Behavioral changes** — does it change control flow, error handling, retry logic, timeouts?
- **Data shape changes** — does it modify protos, DB schemas, serialization, cache keys?
- **Performance impact** — does it add N+1 queries, remove caching, increase payload sizes?
- **Backwards compatibility** — could old/new code running simultaneously cause the issue?

## Risk Signals

These patterns are especially worth flagging because they frequently cause production issues
in ways that aren't obvious from tests alone:

### Backwards Compatibility Risks

- **Proto changes** (`.proto` files) — field removals, type changes, renamed fields. During
  rolling deploys, old and new code coexist. A proto field that was renamed rather than
  deprecated means old readers silently get null/default values.
- **DB migrations** (`.sqm` files, migration scripts) — column additions that aren't nullable,
  column type changes, index changes. The migration runs before all pods are on the new code.
- **Cache key/shape changes** — if the cache key format or serialized shape changed (including
  data class field additions/removals/renames), old pods may read garbage from new pods' writes
  and vice versa.
- **Event/job payload changes** — publishers and consumers may be on different versions during deploy.
- **API contract changes** — request/response shape changes between services that deploy independently.

### Latency Regression Risks

- **New database queries** especially inside loops (N+1 pattern)
- **Removed or bypassed caching** (cache reads removed, TTLs shortened, cache invalidation added)
- **New external service calls** (HTTP, gRPC, Redis, DynamoDB) in hot paths
- **Increased payload sizes** (new fields added to frequently-serialized objects)
- **Changed query patterns** (new JOINs, removed indexes, changed WHERE clauses)
- **Lock contention** (new synchronized blocks, changed transaction boundaries)

### Subtle Failure Modes

- **Feature flag / setting changes** — the code might be fine, but a setting value change
  in the same deploy could enable a broken code path
- **Dependency version bumps** — transitive behavior changes
- **Error handling changes** — swallowing exceptions that previously propagated, or throwing
  where code previously returned null
- **Concurrency changes** — thread pool size changes, new async paths, changed execution order

## Output Format

Present results as a ranked list, most likely offender first:

```md
## Most Likely Offending Commits

### 1. abc123f — "Migrate user cache to new key format"

**Likelihood: High**
**Why:** This commit changes the Redis cache key format for user sessions from
`user:{id}` to `session:v2:{id}`. During rolling deploy, old pods write to the
old key format while new pods read from the new one, causing cache misses that
fall through to the database — consistent with the latency spike pattern you're
seeing.
**Relevant changes:** `UserSessionCache.kt` lines 45-67

### 2. def456a — "Add brand validation to checkout flow"

**Likelihood: Medium**
...
```

For each commit include:

- The SHA and commit message
- A likelihood rating (High / Medium / Low)
- A clear explanation of _why_ this commit could cause the observed problem, connecting
  the code change to the production symptom
- The specific files/lines that are relevant

### When Multiple Commits Interact

Sometimes the issue isn't a single commit but a combination. If you notice that commit A
changed a producer and commit B changed its consumer in incompatible ways, call this out
explicitly — the bug lives in the interaction, not in either commit alone.

## What To Do When the Range is Huge

For ranges with 100+ commits:

1. In Pass 1, be aggressive about filtering. Most commits won't be related.
2. Group commits by author/area to spot patterns (e.g., "5 commits all touching the payments module").
3. Prioritize commits that touch shared infrastructure over feature-specific changes.
4. If the problem description is specific enough (e.g., "latency on /api/checkout"), use file
   path filtering to narrow the git log: `git log --oneline <range> -- '**/checkout/**' '**/cart/**'`
5. Map service names to folder paths when filtering. Service names use hyphens while folder
   paths drop the suffix (e.g., `search-web` → `search/`, `inference-worker` → `inference/`).
   Check the top-level directories to confirm the mapping before filtering.

## Important Caveats

- Make clear when you're uncertain. If a commit _could_ be the cause but you're not confident,
  say so and explain what additional investigation would confirm or rule it out.
- Don't ignore the "boring" commits. Version bumps, config changes, and migration files are
  often the actual culprits precisely because they're easy to overlook in review.
- Consider the deploy timeline. If the problem started at a specific time, commits merged
  just before that window are more suspect than ones merged days earlier in the range.

## Interactive Follow-Up

After presenting the ranked list, ask the user which commit they believe is the most likely
culprit. Once they confirm a suspect:

1. **Offer to write a reproducing test** — propose a test that validates the behavior change
   introduced by that commit. This is especially valuable when the user provided a stacktrace
   alongside the git range, since the stacktrace reveals the exact code path to target.
2. Frame the test as: "If this commit is the cause, then this test should fail on the new code
   and pass on the old code (or vice versa)."
3. Place the test in the appropriate test source set for the affected module and follow existing
   test conventions in that project.
