# Existing account selection and safe rerun

Use this reference before selecting or executing any catalog account.

## Compatibility matrix

A candidate is compatible only when every requested core trait is positively confirmed or the
request does not constrain that trait.

| Trait                    | Matching rule                                             |
| ------------------------ | --------------------------------------------------------- |
| Entity role              | Exact: brand cannot substitute for retailer or vice versa |
| Country / locale         | Exact when requested                                      |
| Brand shop currency      | Exact when products or orders depend on currency          |
| Insider state / bucket   | Exact; never mutate to match                              |
| Payment term             | Exact when requested; never grant/change terms to match   |
| Verification / lifecycle | Exact when requested                                      |
| Business / store type    | Exact when relevant to the test                           |
| Program eligibility      | Exact when requested                                      |
| POS link / POS type      | Exact when requested; reuse only, never create or enrich  |
| Existing child records   | Required for `reuse`; may be absent for `enrich`          |

Unknown is not a match for a requested core trait. Do not infer compatibility from a folder name
alone.

When a `data/common/` and a `data/prerelease/` candidate are equally good for `enrich`, pick the
`data/prerelease/` one. Confirm the prerelease token for a common candidate before using it.

## Create-versus-enrich gate

A POS-linked retailer skips this gate: a full reuse match is the only allowed outcome, and
anything else is a blocker, even when a candidate with the right POS type lacks only child
records. Run the gate as usual for the request's other accounts.

Work through these in order and take the first outcome that applies:

1. A catalog account is a full reuse match → `reuse`.
2. Temporary creation can produce the requested state — no several hundred products or orders,
   no human-held tokens or secrets the seeder cannot mint → `create`.
3. A candidate matches every requested core trait and the only gap is additive child records →
   `enrich`.
4. None of the above → stop and report the blocker to the caller.

Do not enrich a compatible account merely because it already has some of the requested child
data, if the remaining gap is small enough to create as temporary data. Never mutate an
incompatible account to force a match.

## Reuse gate

For normal reuse:

- Do not execute the candidate folder.
- Read only the selected account's checked-in login credentials.
- Resolve runtime tokens through existing documentation or read-only lookup.
- Confirm additive commands explicitly target the selected token.

Treat `forceNewEntity: true`, a missing force-new field, and dynamic template generation as
unsafe to rerun unless repository source proves otherwise.

## Exceptional safe-rerun gate

Rerunning an existing folder is allowed only on the enrich path, and only as a last resort when
a needed additive operation cannot be performed directly. It never applies to the reuse path.
Every condition below must pass:

1. Every base brand and retailer definition used by the folder explicitly has
   `forceNewEntity: false`.
2. Stable email or token aliases identify the same existing accounts.
3. The folder does not generate random account identities at runtime.
4. The script and all post-steps are idempotent for existing accounts.
5. No step changes a core trait, deletes records, resets history, or performs bulk cleanup.
6. The only allowed command is repo-root `./run_script [env] [this-folder] [url]`. Fail if any
   `.sh` loops over sibling folders or calls another runner.
7. The rerun is necessary to add requested child data, not merely to recover credentials/tokens.

If any condition is false or unproven, do not rerun. Do not fall back to a create run that was
already classified as too large or impossible; report the enrich blocker instead.

Before an allowed rerun, record the evidence for all seven conditions. Afterward, verify that the
same account token was reused and that its core traits remain unchanged.
