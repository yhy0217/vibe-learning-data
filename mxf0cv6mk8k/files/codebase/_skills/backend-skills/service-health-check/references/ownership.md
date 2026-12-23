# Owner resolution

Apply the rules in order and stop at the first match. Record the rule and its evidence in the ticket's
"Why this owner" section.

1. **Metric owner tag.** If the finding comes from a metric that carries `faire.pod` (or, for AWS
   integration metrics, the resource's Terraform `pod` tag), use the dominant pod (> 80% of the
   volume). Cache, recommender, and endpoint metrics carry it from the declared `ProductArea`. If the
   volume is split, or the product area is marked deprecated or "no longer supported" in
   `product_area.proto`, fall through to rule 2 and use the code's recent commit authors and their
   Linear team or project as evidence.
2. **Code product area.** Find the code (logger class, `callingMethod`, profiler frame, `*Queries.kt`
   caller) and read its `@TagProductArea` (method, then class, then `@file:`) or the `productArea =`
   argument at the declaration. For a query, use the caller's product area. The request-scoped
   `@faire.product_area` on the triggering logs or spans is supporting evidence. When F1 attributes an
   error to the PR that introduced it, apply this rule to the code that PR changed and mention the PR
   and its author in the ticket.
3. **Shared library.** When the signal comes from shared library code (a logger, frame, or cache class in
   `core-*`, Misk, or another team's module), count the distinct callers that trigger it (stack traces,
   `callingMethod`, request `@faire.product_area`, or code references):
   - **Defect verified inside the library** (you read the library code and the bug is there, not in how
     it is called): assign the library's owner, whatever the number of callers.
   - **One caller** (or one caller > 80% of the volume): assign the caller's team, using rule 2 on the
     calling code.
   - **Many callers:** assign the library's owner from its own `@TagProductArea` or logger product area.
     If that owner is a platform pod (`core-cache`, `core-dataprovider`, `core-jobs`,
     `core-persistence`, `core-producers`, `core-executors`, Misk, logging), assign the service's
     `default_owner`, which routes it on. The ticket names the library.
4. **Service-wide configuration** (log index exclusions, JVM flags and heap sizing, datastore capacity,
   executor sizing): the service's `default_owner`.
5. **Fallback:** the service's `default_owner` team.

**Low-confidence owner.** When no rule gives an owner you can stand behind (the caller is not traced, the
product area is split or stale, or the evidence points to several teams), do not hold the ticket back and
do not guess. File it in the `default_owner` team, which owns the service and routes it on, and add a
"Candidate teams" list to "Why this owner": each team with the evidence for it and what would confirm it.

When a library-level root cause shows up through one pod's cache or dataset, use rule 1 for the pod that
owns the dataset and mention the library-level fix in the ticket.

## Product area to Linear team

- `protos/src/main/proto/faire/logging/core/product_area.proto`: each value declares
  `(pod) = FAIRE_POD_*`.
- `protos/src/main/proto/faire/logging/core/pod.proto`: each pod declares
  `(linearTeamId)` and optionally `(linearNameOverride)`; the comment above the ID gives the team key.

Re-read the protos on every run rather than relying on a remembered mapping; mappings change.
