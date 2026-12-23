# Faire Dockerfile Conventions

**Precedence:** At Faire, these rules override anything in `best-practices.md` when they
conflict. General Docker guidance still applies for non-conflicting topics (layer ordering,
multi-stage builds, `COPY` vs `ADD`, `.dockerignore`, etc.).

## Base images — WizOS on Production ECR

Always use a **WizOS-based** image from **Production ECR**. Choose in this order:

1. **Faire golden image** — Node, Eclipse Temurin (Java), and Python use
   `main/platform-configs/*-faire` ([Faire golden images](#faire-golden-images-node-java-and-python);
   [stability vs `wiz/*`](#golden-images-vs-wiz--tag-stability-and-ci)).
2. **`wiz/<runtime>`** — other language or OS bases (e.g. `wiz/go`, `wiz/wizos-base`).
3. **[No matching `wiz/` image](#no-matching-wiz-image)** — stop and let the user choose.
   Do **not** default to `wiz/wizos-base` or a public registry without explicit approval.

- **Pin the tag** — for **golden** `*-faire` images, use the full tag from ECR per
  [Golden image tags](#golden-image-tags) (`<language-version>-<YYYYMMDD>[-<revision>]`), declared
  as a Dockerfile `ARG` default. For **`wiz/*`** and other non-golden images, use explicit
  **`MAJOR.MINOR.PATCH`** when available; else `MAJOR.MINOR`. Avoid `latest` unless the user
  explicitly approves it. The exception is `wiz/wizos-base`, which only has `latest`.
- **Avoid Wiz `wiz/*` `-hardened` and `-r` tags** — do not use `wiz/` tags containing `-hardened` or
  revision suffixes matching `-r` (e.g. `-r1`, `-r2`). Golden `*-faire` tags may end in
  `-<YYYYMMDD>` and optional `-<revision>` (e.g. `25-20261022-2`); that trailing `-<n>` is not a
  Wiz `-r` variant.

### Golden images vs `wiz/*` — tag stability and CI

Production ECR paths under `wiz/` are **mirrored from the Wiz secured image catalog** via
regsync. When Wiz publishes an update, a tag can be **briefly missing or unrunnable**
(manifest errors, pull failures) until the mirror catches up. High-churn builds — typical
**backend and frontend** CI and local dev loops — hit these short outages more often.

**Faire golden images** (`main/platform-configs/*-faire`) are still WizOS (apk + glibc) but use
**Faire-maintained pins** that platform-configs keeps available for production builds. Prefer
golden over the matching `wiz/node`, `wiz/python` (pip-only), or `wiz/eclipse-temurin` when the
runtime fits — not only for convention, but for **pull reliability**.

**Missing golden image or tag:** Stop and ask how to proceed as the golden images should always exist.
Default guidance: reach out in Slack **`#prod-infra-security-help`** (prod-infra security), as Security setup
the golden image process and rebuild cadence.

### Faire golden images (Node, Java, and Python)

For **Node**, **Eclipse Temurin**, and **Python**, use Faire golden images under
`main/platform-configs/`. Do **not** use `wiz/node` or `wiz/eclipse-temurin` when a
golden image fits. `python-faire` does **not** include uv and has **no** `-uv` tag —
for uv, use [`wiz/python`](#python-images-wizpython).

| Runtime                  | ECR repository                                |
| ------------------------ | --------------------------------------------- |
| Node                     | `main/platform-configs/node-faire`            |
| Java / `eclipse-temurin` | `main/platform-configs/eclipse-temurin-faire` |
| Python                   | `main/platform-configs/python-faire`          |

#### Golden image tags

All Faire golden images share one tag shape: **`<language-version>-<YYYYMMDD>[-<revision>]`**.

- **`language-version`** — runtime major (Node, Eclipse Temurin) or `MAJOR.MINOR.PATCH` (Python).
- **`<YYYYMMDD>`** — rebuild date from platform-configs **weekly automation** that republishes
  golden images to pick up upstream patches.
- **`[-<revision>]`** — optional same-day rebuild counter when ECR publishes more than one tag for
  the same language version and date.

Pin the **full tag** from ECR. Declare it as a Dockerfile **`ARG`** with that tag as the default
so platform-configs (or repo) automation can bump the ARG in PRs without rewriting `FROM` paths.

| Golden repo             | `language-version` (examples) | Full tag examples              |
| ----------------------- | ----------------------------- | ------------------------------ |
| `node-faire`            | `24`                          | `24-20261102`, `24-20261102-2` |
| `python-faire`          | `3.13.12`                     | `3.13.12-20261102`             |
| `eclipse-temurin-faire` | `25`                          | `25-20261022-2`                |

```dockerfile
ARG NODE_FAIRE_TAG=24-20261102
FROM 632898149584.dkr.ecr.us-east-1.amazonaws.com/main/platform-configs/node-faire:${NODE_FAIRE_TAG}
```

```dockerfile
ARG TEMURIN_FAIRE_TAG=25-20261022-2
FROM 632898149584.dkr.ecr.us-east-1.amazonaws.com/main/platform-configs/eclipse-temurin-faire:${TEMURIN_FAIRE_TAG}
```

```dockerfile
ARG PYTHON_FAIRE_TAG=3.13.12-20261102
FROM 632898149584.dkr.ecr.us-east-1.amazonaws.com/main/platform-configs/python-faire:${PYTHON_FAIRE_TAG}
```

Golden images are still WizOS (apk + glibc). Follow [apk installs](#apk-installs--wizos-secrets-required)
when the Dockerfile runs `apk`. Discover tags from ECR (do not invent tags). Skip `-hardened` and
Wiz `wiz/*` `-r` revision tags (`-r1`, `-r2`, etc.):

```bash
aws ecr describe-images --region us-east-1 \
  --repository-name main/platform-configs/node-faire \
  --query 'imageDetails[*].imageTags[]' --output text | tr '\t' '\n' | sort -V

aws ecr describe-images --region us-east-1 \
  --repository-name main/platform-configs/eclipse-temurin-faire \
  --query 'imageDetails[*].imageTags[]' --output text | tr '\t' '\n' | sort -V

aws ecr describe-images --region us-east-1 \
  --repository-name main/platform-configs/python-faire \
  --query 'imageDetails[*].imageTags[]' --output text | tr '\t' '\n' | sort -V
```

Use `--profile datascience` on auth failure, same as [Discovering `wiz/` images](#discovering-wiz-images-aws-cli).

### Other WizOS images (`wiz/`)

For runtimes **other than** Node, Eclipse Temurin, and default (non-uv) Python, use a `wiz/`
repository path:

```dockerfile
FROM 632898149584.dkr.ecr.us-east-1.amazonaws.com/wiz/<repo>:<tag>
```

### Python images (`wiz/python`)

This is the Wiz-published Python image, **separate from** the Faire golden image
`python-faire` (no uv, no `-uv` tag). Use `python-faire` when uv is not required. Use
`wiz/python` when you need uv.

Standard `wiz/python` images **do not include uv**. Pick the tag variant that matches the
project's package manager:

| Package manager                 | Tag pattern                  | Example     |
| ------------------------------- | ---------------------------- | ----------- |
| **uv** (preferred for new work) | `<major>.<minor>.<patch>-uv` | `3.13.2-uv` |
| **pip**                         | `<major>.<minor>.<patch>`    | `3.13.2`    |

**Choosing uv vs pip:**

- Prefer **`wiz/python:<version>-uv`** when authoring a new Dockerfile or the project uses
  uv (`pyproject.toml`, `uv.lock`, or sibling Dockerfiles on `-uv` tags). Do **not** use
  `python-faire` for uv — it has no uv and no `-uv` variant.
- Use **`python-faire:<version>`** for Faire default / pip-only Python (golden image). Use
  plain **`wiz/python:<version>`** only when the user explicitly wants the Wiz image rather
  than `python-faire`.

Do not `COPY --from=ghcr.io/astral-sh/uv` when a matching `wiz/python:<version>-uv` tag
exists. `uv pip install --system` works on `-uv` images.

```dockerfile
# Good — uv-based project
FROM 632898149584.dkr.ecr.us-east-1.amazonaws.com/wiz/python:3.13.2-uv

# Good — pip-only Python (golden image; full tag includes rebuild date)
ARG PYTHON_FAIRE_TAG=3.13.12-20261102
FROM 632898149584.dkr.ecr.us-east-1.amazonaws.com/main/platform-configs/python-faire:${PYTHON_FAIRE_TAG}

# Only if the user explicitly asks for the Wiz image — pip Python otherwise uses python-faire
FROM 632898149584.dkr.ecr.us-east-1.amazonaws.com/wiz/python:3.13.2

# Bad — uv project on plain python tag (uv not in image)
FROM 632898149584.dkr.ecr.us-east-1.amazonaws.com/wiz/python:3.13.2

# Bad — python-faire -uv variant does not exist
FROM 632898149584.dkr.ecr.us-east-1.amazonaws.com/main/platform-configs/python-faire:3.13.2-uv

# Bad — hardened or revision variants
FROM 632898149584.dkr.ecr.us-east-1.amazonaws.com/wiz/python:3.13.2-hardened
FROM 632898149584.dkr.ecr.us-east-1.amazonaws.com/wiz/python:3.13.2-r2
```

When listing `wiz/python` tags via AWS CLI, filter by suffix as needed:

```bash
# uv variants
aws ecr describe-images --region us-east-1 --repository-name wiz/python \
  --query 'imageDetails[*].imageTags[]' --output text \
  | tr '\t' '\n' | grep -Ev '(-hardened|-r[0-9]+$)' | grep -E '^[0-9]+\.[0-9]+\.[0-9]+-uv$' | sort -V

# pip / plain python variants
aws ecr describe-images --region us-east-1 --repository-name wiz/python \
  --query 'imageDetails[*].imageTags[]' --output text \
  | tr '\t' '\n' | grep -Ev '(-hardened|-r[0-9]+$|-uv$)' | grep -E '^[0-9]+\.[0-9]+\.[0-9]+$' | sort -V
```

### Discovering `wiz/` images (AWS CLI)

When sibling Dockerfiles or the user do not name a base image, look up available WizOS repos
and tags in Production ECR. Requires active permission to the Production AWS account.

**Registry:** `632898149584.dkr.ecr.us-east-1.amazonaws.com` (region `us-east-1`).

**Profile fallback:** Many datascience engineers default to a non-Production AWS profile. If a
command fails with auth or access errors (`Unable to locate credentials`, `AccessDenied`,
`UnauthorizedOperation`, `InvalidClientTokenId`), retry the same command with
`--profile datascience`.

```bash
# 1. List Wiz ECR repositories (try default profile first)
aws ecr describe-repositories --region us-east-1 \
  --query 'repositories[?starts_with(repositoryName, `wiz/`)].repositoryName' \
  --output text | tr '\t' '\n' | sort

# On auth failure, retry with:
aws ecr describe-repositories --region us-east-1 --profile datascience \
  --query 'repositories[?starts_with(repositoryName, `wiz/`)].repositoryName' \
  --output text | tr '\t' '\n' | sort
```

List tags for a chosen repo (prefer `MAJOR.MINOR.PATCH`; skip `-hardened` and `-r` revision
tags; `wizos-base` is the exception that only has `latest`):

```bash
aws ecr describe-images --region us-east-1 \
  --repository-name wiz/<repo> \
  --query 'imageDetails[*].imageTags[]' --output text | tr '\t' '\n' | sort -V
```

Use the same `--profile datascience` retry on auth failure.

**Discovery order:** sibling Dockerfiles in the repo → [Faire golden image](#faire-golden-images-node-java-and-python)
when the runtime is Node, Eclipse Temurin, or Python **without uv** → [`wiz/python` `-uv`](#python-images-wizpython)
when the project needs uv → AWS CLI `wiz/` listing above → [no matching
`wiz/` image](#no-matching-wiz-image) flow if nothing fits.

### No matching `wiz/` image

When the runtime is **not** Node, Eclipse Temurin, or Python and discovery finds **no**
`wiz/<runtime>` repo that is a good fit (e.g. Ruby/Rails with no `wiz/ruby`), **do not draft
a `FROM` line yet**. Tell the user there is no suitable WizOS runtime image and present these
three options. Wait for an explicit choice before writing the Dockerfile (unless the user
already named one of these in the request).

Do **not** use this fallback for Node, Java, or Python — those use
[Faire golden images](#faire-golden-images-node-java-and-python) (`python-faire`, no uv) or
[`wiz/python` `-uv`](#python-images-wizpython) when uv is required.

| Option                                    | Base                                                                           | Tradeoffs                                                                                                                                                                                                                                                                                                 |
| ----------------------------------------- | ------------------------------------------------------------------------------ | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **1. `wiz/wizos-base`**                   | `632898149584.dkr.ecr.us-east-1.amazonaws.com/wiz/wizos-base:latest`           | Stays on minimal and hardened WizOS (apk + glibc, build secrets for `apk`). Requires installing the full runtime and system deps via `apk` — larger Dockerfile, more layers, more maintenance. Only tag is `latest`.                                                                                      |
| **2. Production ECR `dockerhub/` mirror** | `632898149584.dkr.ecr.us-east-1.amazonaws.com/dockerhub/<upstream-path>:<tag>` | Upstream image mirrored into Faire Production ECR. Often the best fit when a runtime-specific image exists in the mirror (e.g. `dockerhub/library/ruby`). Still Production ECR; not WizOS-hardened. Use the upstream image's native package manager (`apt-get`, etc.) — **not** WizOS `apk` / `apk-auth`. |
| **3. Docker Hub or public ECR**           | e.g. `ruby:3.3.6-slim`, `public.ecr.aws/...`                                   | Pulls directly from a public registry. User must explicitly approve. Note supply-chain, scanning, and registry-availability implications. Use the image's native package manager.                                                                                                                         |

**Helping the user decide:** After listing the options, run AWS CLI discovery for option 2
when helpful — list `dockerhub/` repos and tags that match the runtime (same registry and
profile fallback as `wiz/` discovery):

```bash
# List dockerhub/ mirrors (filter or grep for the runtime name)
aws ecr describe-repositories --region us-east-1 \
  --query 'repositories[?starts_with(repositoryName, `dockerhub/`)].repositoryName' \
  --output text | tr '\t' '\n' | sort

# Tags for a chosen mirror
aws ecr describe-images --region us-east-1 \
  --repository-name dockerhub/<upstream-path> \
  --query 'imageDetails[*].imageTags[]' --output text | tr '\t' '\n' | sort -V
```

Pin tags to **`MAJOR.MINOR.PATCH`** when available. Summarize what you found (e.g. “no
`wiz/ruby`; `dockerhub/library/ruby` has tag `3.3.6-slim`”) so the user can pick confidently.

**After the user chooses:**

- **Option 1** — follow [WizOS is apk + glibc](#wizos-is-apk--glibc-not-alpine) and
  [apk installs](#apk-installs--wizos-secrets-required) below.
- **Options 2 or 3** — follow the chosen image's conventions (often Debian/Ubuntu `apt-get`
  per `best-practices.md`). Do **not** use WizOS `apk-auth` unless the base is WizOS.

## WizOS is apk + glibc (not Alpine)

WizOS uses **`apk`** as the package manager, but images are **glibc-based**, not musl like
Alpine Linux.

Implications:

- Use `apk add --no-cache` for system packages — never `apt-get`.
- Do **not** assume Alpine/musl compatibility: prebuilt binaries tagged `alpine` or
  `musl` may fail. Prefer glibc-compatible artifacts or packages from WizOS/apk.
- Do **not** copy Alpine-specific patterns (e.g. `apk add` without WizOS auth on install
  lines, musl workarounds) from generic Dockerfile guides without adapting them for WizOS.

## apk installs — WizOS secrets required

WizOS builds require `WIZOS_CLIENT_ID` and `WIZOS_CLIENT_SECRET` secrets.

Mount secrets and run `apk-auth` **only** on `RUN` lines that:

- run `apk add` (or other `apk` package installs), or
- set up the runtime user (`adduser`, `shadow`, home dirs, `chown` that depends on apk
  packages)

Do **not** mount apk-auth on `RUN` lines that only download binaries (`curl`/`wget`),
run verification commands, or `COPY` artifacts — those do not need `apk-auth`.

```dockerfile
RUN --mount=type=secret,id=WIZOS_CLIENT_ID \
    --mount=type=secret,id=WIZOS_CLIENT_SECRET \
    export $(WIZOS_SECRET_PATH=/run/secrets apk-auth) \
    && apk add --no-cache \
        curl \
        git
```

**Rules:**

- Every `RUN` that runs **`apk add`** (or user setup via apk packages) needs this pattern.
- Keep apk-auth `RUN` lines **small** — chain `apk-auth` with `apk add` and user setup
  that depends on those packages; put vendor downloads and smoke checks in separate `RUN`s.
- Combine packages in a single `apk add` when they install together; sort package names
  alphabetically for reviewability.
- Use `--no-cache` so apk leaves no package index cache in the layer.
- Chain `apk-auth` and `apk add` in the **same** `RUN` with `&&` after the `export`.
- Prepend `set -o pipefail &&` when the `RUN` also uses pipes (in addition to the auth
  prefix above).
- Secrets are **build-time only** — never `COPY` credentials into the image and never
  commit `WIZOS_CLIENT_ID` / `WIZOS_CLIENT_SECRET` values.

Multiple install steps each need their own authenticated `RUN` (or merge into one `RUN` when
logically one layer):

```dockerfile
# Good — apk install with auth
RUN --mount=type=secret,id=WIZOS_CLIENT_ID \
    --mount=type=secret,id=WIZOS_CLIENT_SECRET \
    export $(WIZOS_SECRET_PATH=/run/secrets apk-auth) \
    && apk add --no-cache \
        ca-certificates \
        curl

# Good — download without auth (no apk)
RUN curl -fsSL https://example.com/tool.tar.gz | tar xz -C /usr/local/bin

# Good — separate apk layer when cache lifetime differs
RUN --mount=type=secret,id=WIZOS_CLIENT_ID \
    --mount=type=secret,id=WIZOS_CLIENT_SECRET \
    export $(WIZOS_SECRET_PATH=/run/secrets apk-auth) \
    && apk add --no-cache build-base

COPY . /app
```

```dockerfile
# Bad — apk add without WizOS auth
RUN apk add --no-cache curl

# Bad — apk-auth on a download-only RUN (unnecessary)
RUN --mount=type=secret,id=WIZOS_CLIENT_ID \
    --mount=type=secret,id=WIZOS_CLIENT_SECRET \
    export $(WIZOS_SECRET_PATH=/run/secrets apk-auth) \
    && curl -fsSL https://example.com/install.sh | sh

# Bad — apt on WizOS
RUN apt-get update && apt-get install -y curl
```

## Build invocation

Local and CI builds that run `apk` must supply the WizOS secrets to BuildKit, for example:

```bash
docker build \
  --secret id=WIZOS_CLIENT_ID,env=WIZOS_CLIENT_ID \
  --secret id=WIZOS_CLIENT_SECRET,env=WIZOS_CLIENT_SECRET \
  .
```

If the user is authoring a Dockerfile only, mention that builds require these secrets when
summarizing deliverables. Follow the repo's existing CI/build config when present.

## Self-review checklist

Before presenting output, verify Faire requirements:

- [ ] Base image choice is explicit — Node/Java use Faire golden images
      (`node-faire`, `eclipse-temurin-faire`); Python without uv uses `python-faire`;
      Python with uv uses `wiz/python:<version>-uv`; other runtimes use matching
      `wiz/<runtime>` when available; otherwise the user chose among `wizos-base` /
      `dockerhub/` / public registry per [No matching `wiz/` image](#no-matching-wiz-image)
- [ ] Golden tag is full ECR shape `<language-version>-<YYYYMMDD>[-<revision>]` with matching `ARG`
      default ([Golden image tags](#golden-image-tags)); `wizos-base:latest` is the only allowed
      `latest` without user approval
- [ ] Tag is not a Wiz `wiz/*` `-hardened` or `-r` revision variant (golden optional `-<revision>`
      after the date is OK)
- [ ] **Python:** `python-faire` when uv is not needed (no uv in the image; no `-uv` tag);
      `wiz/python:<version>-uv` when using uv
- [ ] If using `wiz/*` image then use most specific `MAJOR.MINOR.PATCH` when possible (`wizos-base:latest`
      is the only allowed `latest` without user approval)
- [ ] **WizOS bases only:** `apk add` with apk-auth on install/user-setup `RUN`s; apk-auth
      **not** on download-only or verify-only `RUN`s; no `apt-get` / `yum` / `dnf`
- [ ] **Non-WizOS bases:** use the image's native package manager; no WizOS `apk-auth`
- [ ] Binary/arch choices match the base (WizOS: **glibc**, not musl)

Then verify general Docker practices from the quick-reference table in
`best-practices.md` (layer order, multi-stage, `pipefail`, `.dockerignore`, non-root
`USER`, etc.).
