---
name: convert-dockerfile-wizos
description: >-
  Convert a container Dockerfile from an off-the-shelf base (Ubuntu, Debian,
  Docker Hub, Alpine) to WizOS. Produces a conversion plan for human confirmation
  before editing. Covers base image selection, Production ECR wiz/ paths, apk-auth
  secrets, apt-to-apk, TARGETARCH for multi-platform downloads, GPG keyring migration,
  USER migration when present, UID/GID preservation for runtime users,
  ENTRYPOINT/CMD preservation, shell availability
  (bash vs sh), runtime log comparison between source and converted images,
  optional health-endpoint probes, build profiles for repo-specific docker-context
  prep, tag.txt bumps, and mandatory detailed local validation output with exact
  commands and PR-ready runtime logs. Use when migrating a Dockerfile to WizOS
  or wizos-base, including local build verification.
metadata:
  product_area: SECURITY
  id: bb48b60c-92d1-4008-96f6-ac3283de2165
  version: 11
---

# Convert Dockerfile to WizOS Base

Use this skill when migrating a Dockerfile from an off-the-shelf
base image to WizOS.

WizOS is **Alpine-like** (uses **apk**, not apt) but **not Alpine** (uses
**glibc**, not musl) — closer to Ubuntu than vanilla `alpine:latest`. Prefer
glibc-compatible vendor binaries when both are available. Statically-linked
musl binaries (e.g. some Rust CLIs) can run on WizOS when a vendor publishes
no glibc build; document why when keeping one. Dynamically-linked musl binaries
generally will not work.

For **Node**, **Eclipse Temurin**, and **pip Python**, prefer Faire golden images
(`main/platform-configs/*-faire`) over `wiz/node`, `wiz/eclipse-temurin`, or plain
`wiz/python` — golden tags are more stable during Wiz catalog regsync (see
[conversion-rules.md](references/conversion-rules.md#1-conversion-archetypes)). Use
`wiz/python:*-uv` for uv-based Python.

**Go images:** Docker Hub `golang` maps to WizOS **`wiz/go`** (not `wiz/golang`).
Discover tags via `aws ecr describe-images --repository-name wiz/go` — see
[conversion-rules.md](references/conversion-rules.md#language-runtime).

When downloading prebuilt binaries, wire up `TARGETARCH`
([conversion rules](references/conversion-rules.md#8-build-arguments-and-architecture))
— do not hardcode `amd64` URLs if the image builds for multiple platforms.

## Scope

This skill covers **Dockerfile changes** and a **`tag.txt` bump** when the
repo uses that convention. CI WizOS secret wiring, ECR mirror sync, and Terraform
image pins are **out of scope** — assume those are already in place before this
skill is used. You may briefly note prerequisites (e.g. CI must pass WizOS
secrets) but do not plan or implement them.

## 0. Workflow: plan before coding

**Do not edit files until the human confirms the conversion plan.**

### Phase 0 — AWS authentication (hard stop)

Verify [section 0.1](#01-aws-authentication) before anything else. On failure,
**stop** — tell the human the error and that they must complete SSO login (see
0.1), then wait. Do not plan, edit, or guess tags while auth is broken.

### Phase 1 — Analyze (read-only)

Requires successful AWS authentication (Phase 0).

1. Resolve the [build profile](references/local-build-verification.md#90-build-profiles-and-prep) **first** — read profile references in
   `references/profiles/`, match the preamble to the consuming repo and Dockerfile
   path. Follow the profile for prep commands and build paths.
2. Read the target `Dockerfile` (source tree path from the selected profile;
   sibling files: `platforms.txt`, `tag.txt`, `build.properties`, `README.md`).
3. Identify the [conversion archetype](references/conversion-rules.md#1-conversion-archetypes).
4. When the source Dockerfile sets `USER`, resolve runtime [UID/GID](references/conversion-rules.md#43-runtime-identity-uidgid)
   from a built source image or by replaying user-creation on the source base.
5. Audit [shell availability](references/conversion-rules.md#42-shell-availability) in the source image and Dockerfile.
6. Audit [runtime command](references/conversion-rules.md#41-runtime-command-entrypoint-and-cmd)
   (`ENTRYPOINT` / `CMD`) — compare source and Wiz base defaults with `docker inspect`.
7. Discover a **verified** base image tag from ECR or the Wiz catalog
   ([base image](references/conversion-rules.md#2-base-image)).

### Phase 2 — Present the plan and wait

Post a conversion plan for human review. Use this structure:

```markdown
## WizOS conversion plan: <container-name>

### AWS authentication

- Status: <ok | blocked — see section 0.1>

### Archetype

<e.g. Generic OS base — alpine:latest runtime>

### Proposed base image

- Image: `<golden main/platform-configs/*-faire when Node/Temurin/pip-Python; else wiz/<name>>`
- Example: `632898149584.dkr.ecr.us-east-1.amazonaws.com/main/platform-configs/node-faire:24-20261102`
- Golden vs `wiz/*`: <prefer golden for pull stability during regsync — or N/A for wiz/go, wizos-base>
- Tag source: <ECR describe-images | Wiz catalog | human-provided>

### Dockerfile changes

- <bullet list of concrete changes, e.g. replace FROM, add apk-auth, …>

### Unchanged

- <explicit list of what stays as-is, e.g. COPY layers, runtime user (root vs
  `USER`), existing in-build checks like `aws --version`, pinned tool versions>
- <`ENTRYPOINT` / `CMD` per conversion rules section 4.1 — verbatim copy, or `ENTRYPOINT []`
  when source had no entrypoint but Wiz base injects one>
- <Shells per conversion rules section 4.2 — which shells are preserved (`apk add bash`, …) and why>

### Shell availability

- Source image shells: <e.g. `/bin/sh`, `/bin/bash`>
- Used in Dockerfile: <yes/no per shell — cite `RUN`, shebangs, shell-form directives>
- Downstream dependency (if any): <human-confirmed or N/A>
- Converted image: <shells to install or inherit from Wiz base>

### Runtime identity (UID/GID)

- Source `USER`: <username or numeric id, or "none">
- Discovered UID/GID: <uid>:<gid> (from `id` / `/etc/passwd` on source image — section 4.3)
- Build args: `ARG RUNTIME_UID=<uid>` and `ARG RUNTIME_GID=<gid>` (defaults = discovered values)
- WizOS `adduser`: `addgroup -S -g ${RUNTIME_GID} …` + `adduser -S -u ${RUNTIME_UID} -G …`
- Mismatch risk if unpinned: <e.g. Debian `useradd -r` → 999, unpinned Alpine `adduser -S` → 100>

### build.properties

- <current → proposed, or "remove file">
- Drop build args that no longer apply after conversion (e.g. `UBUNTU_VERSION` when
  switching to `wizos-base`); keep or add args still referenced in the Dockerfile

### tag.txt

- <current → proposed, or "no change">

### Platform / binary strategy

- `platforms.txt`: <contents>
- `TARGETARCH`: <needed mappings or single-arch limitation>

### Runtime command (`ENTRYPOINT` / `CMD`)

- Source Dockerfile directives: <explicit `ENTRYPOINT` / `CMD` lines, or "none">
- Source base effective config: <from `docker inspect` on pre-conversion base>
- Wiz base effective config: <from `docker inspect` on proposed Wiz base>
- Planned overrides: <e.g. `ENTRYPOINT []`, or "no Dockerfile changes — inherit Wiz base">
- Anti-patterns avoided: <e.g. "will not add `docker-entrypoint.sh` from node base">

### Build context preparation

- Profile: <e.g. `frontend-nextjs` — link to `references/profiles/<name>.md`>
- Applies because: <match against profile preamble>
- Resolved args: <from profile — e.g. `project`, `project_root`>
- Prep commands: <literal list from the profile reference>
- Docker context / `-f` / image tags: <from profile path table, with values filled in>

### Local verification

- Will build for: laptop native platform (profile reference); `platforms.txt` only for CI parity notes
- Prep: commands listed above
- Tier A (build sanity): `/bin/sh` exit-0 smoke test
- Tier A+ (UID parity): `id <user>` on source vs converted when `USER` is set (section 9.4)
- Tier B (runtime sanity): compare startup logs source vs converted with default entrypoint; health probe if path is known
- Report to human: exact commands run with real image tags/paths
```

**Stop and ask the human** when:

- The base image tag cannot be verified — request an explicit tag from the
  [Wiz secured image catalog](https://app.wiz.io/inventory/secured-image-catalog)
  (requires [Wiz Global Reader](https://app.opal.dev/groups/21287eaf-5f8e-4bda-9011-57f88187e6c7)).
  **Never guess a tag.**
- A **`*-faire`** golden repo or matching tag is missing — do **not** substitute `wiz/node`,
  `wiz/eclipse-temurin`, or pip `wiz/python`. Ask the human; default them to
  **`#prod-infra-security-help`**.
- AWS authentication fails (section 0.1) — hard stop; do not continue.
- The archetype is ambiguous and multiple WizOS images could apply.
- No profile preamble matches — ask the human which prep workflow applies or if a new profile is needed.
- The source image includes shells **not** invoked in the Dockerfile — ask whether downstream consumers need them (e.g. `docker run … bash`,
  Kubernetes `command: ["/bin/bash", …]`, shebangs on mounted scripts).

Do not proceed to Phase 3 until the human confirms the plan (or supplies a
missing tag).

### Phase 3 — Implement

After confirmation:

1. Apply the conversion plan (Dockerfile, `tag.txt`, etc.).
2. Run local build verification per
   [local-build-verification.md](references/local-build-verification.md).
3. **Before delivering results**, read
   [local-validation-output-template.md](references/local-validation-output-template.md)
   and output the full **Local validation** and **PR local testing proof** sections
   with exact commands — never substitute a compact pass/fail table (see
   [reporting rules](#local-validation-reporting-mandatory)).
4. Run the [conversion checklist](#conversion-checklist) and [Finish](#finish) steps.

## 0.1 AWS authentication

Production ECR and SSM live in account `632898149584`. **All AWS commands in this
skill** use the caller's default profile first; on auth or access errors, retry with
`--profile datascience` (many datascience engineers default to a non-Production profile).

Verify before Phase 1 (expect account `632898149584`):

```bash
aws sts get-caller-identity --query Account --output text
```

On failure (`Unable to locate credentials`, `AccessDenied`, `UnauthorizedOperation`,
`InvalidClientTokenId`):

```bash
aws sts get-caller-identity --profile datascience --query Account --output text
```

**Hard stop** if both attempts fail: stop work; tell the human the exact error and that
they must complete AWS SSO login for their Production-capable profile (e.g.
`aws sso login --profile datascience`), then wait for confirmation and retry once.
Do not guess tags, skip local verification, or proceed to Phase 3 while auth is
broken (manual tag overrides do not unblock SSM or ECR).

When retrying any `aws` command after auth failure, append `--profile datascience` to
that command (ECR, SSM, `get-login-password`, etc.).

## Conversion checklist

```text
Phase 0 — Auth
- [ ] AWS auth verified (section 0.1) — hard stop if not

Phase 1 — Analyze and plan (read-only until human confirms)
- [ ] Select build profile first — read references/profiles/ and follow profile prep resolution
- [ ] Identify conversion archetype (conversion-rules section 1)
- [ ] Compare source vs Wiz base Entrypoint/Cmd with docker inspect (conversion-rules section 4.1)
- [ ] Resolve runtime USER uid/gid from source image (conversion-rules section 4.3)
- [ ] Audit shell availability — confirm with human when source shells are unused in Dockerfile (conversion-rules section 4.2)
- [ ] Check platforms.txt when using platform-configs-container profile — affects TARGETARCH strategy
- [ ] Prefer Faire golden `*-faire` for Node, Temurin, pip Python — not `wiz/*` unless uv or explicit human choice; no fallback when golden missing (conversion-rules sections 1–2)
- [ ] Pin base image tag via ECR or Wiz catalog — never guess (conversion-rules section 2)
- [ ] Get human confirmation on the conversion plan (section 0) — include selected build profile

Phase 3 — Implement Dockerfile changes (after plan approval)
- [ ] Pin base and stage image tags via ARG; golden full tag `<language-version>-<YYYYMMDD>[-<revision>]`; avoid floating :latest (except wizos-base); no wiz/* -hardened or -r tags
- [ ] Place ARGs per Docker scoping rules (conversion-rules section 8.1); drop obsolete args from build.properties
- [ ] FROM uses Production ECR — golden `main/platform-configs/*-faire` or `wiz/…` path per conversion-rules
- [ ] Mount apk-auth only on apk add / user-setup RUN lines (not downloads)
- [ ] Convert apt-get to apk add; drop apt-only packages and cleanup
- [ ] Migrate deb GPG keyrings to apk repos (or remove for vendors with no apk)
- [ ] Preserve runtime USER per conversion-rules section 4 — do not add non-root unless source had USER or human requested
- [ ] Pin runtime uid/gid via `RUNTIME_UID` / `RUNTIME_GID` build args with discovered defaults (conversion-rules section 4.3)
- [ ] Preserve ENTRYPOINT / CMD per conversion-rules section 4.1
- [ ] Preserve required shells per conversion-rules section 4.2
- [ ] Replace hardcoded arch URLs with TARGETARCH (conversion-rules section 8)
- [ ] Bump containers/<name>/tag.txt if present

Phase 3 — Local verification (local-build-verification reference)
- [ ] Run prep commands from the selected profile before docker build
- [ ] Build the Dockerfile locally on laptop native platform
- [ ] Tier A: build sanity — image runs via --entrypoint /bin/sh
- [ ] Tier A+: verify `id <user>` matches source image uid/gid when USER is set
- [ ] Static entrypoint path check on converted image
- [ ] Tier B: runtime log comparison via scripts/capture-runtime-logs.sh
- [ ] Optional health-endpoint probe when path is documented
- [ ] Escalate to human on runtime regression or ambiguous results
- [ ] Report local validation using [local-validation-output-template.md](references/local-validation-output-template.md) — full Local validation + PR local testing proof; never a summary table alone
- [ ] Run ./trunk fmt and ./trunk check on the Dockerfile (when trunk is available)
```

## Cross-repo lookups

This skill is shared across multiple repos. Some references (docker mirror config,
ECR repo definitions) live in **platform-configs**, not the repo being converted.

When you need a platform-configs file, try in order:

1. **Local clone** — if `~/faire/platform-configs` exists on disk:

   ```bash
   rg 'wiz_repos_to_mirror' -A10 \
     ~/faire/platform-configs/infra/terraform/platform/docker-repos/docker_mirror.tf
   ```

2. **GitHub MCP** — fetch the file from `Faire/platform-configs` (e.g.
   `infra/terraform/platform/docker-repos/docker_mirror.tf`).

3. **Ask the human** — if neither path is available.

Use the same pattern for any `~/faire/platform-configs/…` path in this skill.
Paths relative to the **consuming repo** (e.g. `containers/<name>/Dockerfile`,
`build.properties`, `platforms.txt`) are relative to that repo's root.

**Skill scripts and profiles** ship with this skill — **relative to the directory
containing this `SKILL.md`**:

| Path                                             | Purpose                                            |
| ------------------------------------------------ | -------------------------------------------------- |
| `references/profiles/<name>.md`                  | Docker build profile — prep and local build paths  |
| `references/conversion-rules.md`                 | Archetypes, base image, apk-auth, USER, ENTRYPOINT |
| `references/local-build-verification.md`         | Phase 3 — docker build, Tier A/B validation        |
| `references/local-validation-output-template.md` | **Phase 3 — MUST read before reporting results**   |
| `scripts/capture-runtime-logs.sh`                | Tier B runtime log capture                         |

**Build profiles** live under `references/profiles/`. Read the preamble to select
one; run its prep commands directly. See [references/profiles/README.md](references/profiles/README.md).

Resolve `SKILL_ROOT` from the path you used to load this skill (the parent
directory of `SKILL.md`), then:

```bash
SKILL_ROOT="<directory-containing-SKILL.md>"
CAPTURE_RUNTIME_LOGS="${SKILL_ROOT}/scripts/capture-runtime-logs.sh"
```

**Always invoke `capture-runtime-logs.sh` for Tier B** — do not reimplement it
inline. For prep, follow the selected profile reference; do not wrap profiles in
extra scripts.

## Local validation reporting (mandatory)

After local builds, **read**
[references/local-validation-output-template.md](references/local-validation-output-template.md)
and fill in both required sections in your final message:

1. **`### Local validation`** — context, image sizes (both tags), prep, build paths,
   build commands (source + converted), Tier A (both images), Tier A+ UID parity when
   `USER` is set, static entrypoint check,
   Tier B capture commands + raw `docker run` lines + comparison verdict + log excerpts
2. **`### PR local testing proof`** — paste-ready block with full runtime log file contents

**Do not** deliver only a compact table like `Tier A | PASS`, `Tier B | PASS`, `Image size | 2.67GB`.
That format is insufficient for PR review and cannot be reproduced without the exact commands.

Every subsection in the template is required. Use `not run — <reason>` when a step was skipped.

## References

Read bundled reference files as needed during analysis and builds. **Exception:** you
**must** read `local-validation-output-template.md` before reporting conversion results.

| File                                                                                                   | When to read                                                                                                                  |
| ------------------------------------------------------------------------------------------------------ | ----------------------------------------------------------------------------------------------------------------------------- |
| [references/conversion-rules.md](references/conversion-rules.md)                                       | Phase 1 analysis — archetypes, base image, apk-auth, USER, UID/GID, ENTRYPOINT, shells, apt→apk, GPG, multi-stage, TARGETARCH |
| [references/local-build-verification.md](references/local-build-verification.md)                       | Phase 3 — profile prep, docker build, Tier A/B validation                                                                     |
| [references/local-validation-output-template.md](references/local-validation-output-template.md)       | **Phase 3 — mandatory output format before reporting results**                                                                |
| [references/profiles/README.md](references/profiles/README.md)                                         | Phase 1 step 1 — select build profile                                                                                         |
| [references/profiles/frontend-nextjs.md](references/profiles/frontend-nextjs.md)                       | Faire frontend monorepo Next.js apps                                                                                          |
| [references/profiles/it-eng-golang-service.md](references/profiles/it-eng-golang-service.md)           | it-eng-golang `services/<name>/` where `go.mod` depends on `github.com/Faire/`                                                |
| [references/profiles/it-eng-python-project.md](references/profiles/it-eng-python-project.md)           | it-eng-python `projects/<name>/` where `requirements.txt` uses `git+https` to `it-eng-python`                                 |
| [references/profiles/platform-configs-container.md](references/profiles/platform-configs-container.md) | platform-configs `containers/<name>/` images                                                                                  |

## Finish

1. Grep the Dockerfile for leftover apt/`usermod.*ubuntu` artifacts,
   unintended floating `:latest` tags (except `wizos-base`), and `-hardened` / `-r`
   revision base tags.
2. Confirm the chosen base image tag exists in ECR (when auth is available).
3. Complete [local build verification](references/local-build-verification.md) — Tier A,
   Tier A+ UID parity when `USER` is set, static entrypoint check, Tier B log comparison,
   and health probe when documented.
4. Report validation using
   [local-validation-output-template.md](references/local-validation-output-template.md)
   — output the full **Local validation** and **PR local testing proof** sections with
   exact commands and log contents. **Never** substitute a compact pass/fail table.
5. `./trunk fmt` and `./trunk check` on the Dockerfile when the repo has trunk.
6. In the conversion summary, call out any packages that appear unused in the
   Dockerfile (e.g. `build-essential` with no compile step) and could be
   removed in a follow-up — but **still convert them as-is** unless the human
   asks to drop them during planning.
