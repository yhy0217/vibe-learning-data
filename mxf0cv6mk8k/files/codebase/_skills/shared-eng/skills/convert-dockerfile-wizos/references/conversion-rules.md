## 1. Conversion archetypes

Identify which pattern the source Dockerfile follows before picking a base
image. Most specific WizOS image wins — do not default to `wizos-base` when a
language or flavor-specific image fits.

### Generic OS base

`ubuntu`, `debian`, `alpine`, or similar as the **runtime** stage.

→ `wiz/wizos-base:latest`

Add tooling with `apk add` behind `apk-auth`. Use an intermediate Ubuntu stage
only when a tool has no apk package.

When the source is **already Alpine/apk** (not apt), conversion is lighter: swap
the base image, add `apk-auth`, migrate `USER`/`adduser` only when the source sets
`USER` (`adduser -D` not Debian flags), and verify glibc compatibility for any
downloaded binaries — skip apt/GPG work.

### Language runtime

`python`, `eclipse-temurin`, `node`, `golang`, etc. as the runtime or **build** base.

→ matching `wiz/<runtime>:<pinned-tag>` (e.g. `wiz/go`), except **Python**, **Node**, and
**Eclipse Temurin**, which use Faire golden images under `main/platform-configs/`
(`python-faire`, `node-faire`, `eclipse-temurin-faire`) instead of `wiz/python`,
`wiz/node`, or `wiz/eclipse-temurin`.

**Prefer golden over `wiz/*` when both fit.** `wiz/` repos are regsynced from the Wiz secured
catalog; tags can have **short pull outages** during mirror updates. Golden `*-faire` images use
Faire-maintained pins that stay available for high-churn **backend and frontend** builds. Use
`wiz/python:*-uv` for uv Python. Do **not** substitute `wiz/node`, `wiz/eclipse-temurin`, or pip
`wiz/python` when a golden image is expected but missing — stop and ask the human; default them to
Slack **`#prod-infra-security-help`**. Substitute `wiz/*` over golden only when the human
explicitly chooses the Wiz mirror path.

**Go naming:** the WizOS ECR repo is **`wiz/go`**, not `wiz/golang`. Docker Hub /
`docker.io/library/golang` maps to `632898149584.dkr.ecr.us-east-1.amazonaws.com/wiz/go:<tag>`.
Some repos also reference `registry.os.wiz.io/go:<tag>` — prefer the Production ECR
`wiz/go` path when converting Dockerfiles. Discover tags with
`aws ecr describe-images --repository-name wiz/go` (section 2).

| Source                              | WizOS image                          |
| ----------------------------------- | ------------------------------------ |
| `golang:<MAJOR.MINOR>` / `golang:*` | `wiz/go:<MAJOR.MINOR.PATCH>`         |
| `registry.os.wiz.io/go:<tag>`       | `wiz/go:<tag>` (Production ECR path) |

`python-faire` is the Faire golden Python image. It **does not include uv** and has **no**
`-uv` tag. Convert generic / pip Python to `python-faire`. Convert uv-based images to
`wiz/python` with a `-uv` suffix — not to `python-faire`.

Standard `wiz/python` images **do not include uv** on the plain tag. Check for **flavor
suffixes** on WizOS Python tags:

| Source                         | Prefer WizOS tag                                                             |
| ------------------------------ | ---------------------------------------------------------------------------- |
| `ghcr.io/astral-sh/uv:python*` | `wiz/python:<MAJOR.MINOR.PATCH>-uv`                                          |
| Generic Python / pip           | `main/platform-configs/python-faire:<MAJOR.MINOR.PATCH-YYYYMMDD[-revision]>` |

Do not `COPY --from=ghcr.io/astral-sh/uv` when a matching `wiz/python:*-uv` tag exists.
`uv pip install --system` continues to work on `-uv` images. There is no `python-faire:*-uv`
image.

Expect the **language minor version may bump** when WizOS only mirrors newer
releases (e.g. Python 3.13 → 3.14).

### Composite / tooling base

A third-party image that bundles a language runtime with preinstalled tooling
(e.g. `ghcr.io/astral-sh/uv:python3.13-trixie-slim`).

→ the most specific WizOS equivalent (usually `wiz/python:<MAJOR.MINOR.PATCH>-uv` when uv
is bundled), not `python-faire` (no uv), not `wizos-base` plus manual tool installs.

### Multi-stage download

Ubuntu/Debian (or other) stages used **only** to download or compile artifacts;
a separate stage is the runtime.

→ keep off-the-shelf intermediate stages; convert **only** the runtime `FROM` to
WizOS. Copy artifacts in with `COPY --from=…`. Run `apk-auth` on WizOS stages
that install packages or set up `USER` when the source Dockerfile does (section 4).

## 2. Base image

### Discover available WizOS images

When the archetype points at a WizOS image family, discover candidates before
asking the human.

**Snowflake** — list Wiz-provided hardened images (use the Snowflake MCP or
`datacli` when available):

```sql
SELECT name, repository_url, replaceable_instances_count
FROM ANALYTICS.SECURITY.WIZ_SECURED_CONTAINER_IMAGES;
```

- `name` — image name for matching the conversion archetype (e.g. `python`, `go`,
  `eclipse-temurin`, `wizos-base`)
- `repository_url` — upstream Wiz registry path for the image
- `replaceable_instances_count` — how many running instances could use this
  image; useful for confirming common choices

Filter results to the archetype's image family, then pick a specific tag from
ECR (below) or the catalog links.

**ECR** — which tags are available to pull today (requires section 0.1 auth):

```bash
# repo name = wiz/<image>, e.g. wiz/go
aws ecr describe-images --repository-name wiz/go \
  --registry-id 632898149584 --region us-east-1 \
  --query 'sort_by(imageDetails,& imagePushedAt)[-15:].imageTags' --output json
# On auth failure, retry the same command with --profile datascience

# Faire golden images (prefer over wiz/* for Node / Temurin / pip Python — python-faire has no -uv tag)
aws ecr describe-images --repository-name main/platform-configs/python-faire \
  --registry-id 632898149584 --region us-east-1 \
  --query 'sort_by(imageDetails,& imagePushedAt)[-15:].imageTags' --output json

aws ecr describe-images --repository-name main/platform-configs/node-faire \
  --registry-id 632898149584 --region us-east-1 \
  --query 'sort_by(imageDetails,& imagePushedAt)[-15:].imageTags' --output json

aws ecr describe-images --repository-name main/platform-configs/eclipse-temurin-faire \
  --registry-id 632898149584 --region us-east-1 \
  --query 'sort_by(imageDetails,& imagePushedAt)[-15:].imageTags' --output json

# uv Python — wiz/python -uv tags, not python-faire
aws ecr describe-images --repository-name wiz/python \
  --registry-id 632898149584 --region us-east-1 \
  --query 'sort_by(imageDetails,& imagePushedAt)[-15:].imageTags' --output json
```

Pick an explicit tag from the ECR output (or from the catalog links below).

**Golden `*-faire` tags** use **`<language-version>-<YYYYMMDD>[-<revision>]`** (weekly
platform-configs rebuilds; pin the full string from ECR):

| Repo                    | `language-version`  | Examples                       |
| ----------------------- | ------------------- | ------------------------------ |
| `node-faire`            | Node major          | `24-20261102`, `24-20261102-2` |
| `python-faire`          | `MAJOR.MINOR.PATCH` | `3.13.12-20261102`             |
| `eclipse-temurin-faire` | JDK major           | `25-20261022-2`                |

**Do not** use Wiz `wiz/*` tags containing `-hardened` or revision suffixes `-r` (e.g. `-r1`,
`-r2`). Golden optional `-<revision>` after the date is allowed. If auth fails, **hard stop**
(section 0.1) — do not guess a tag.

### Ask the human when needed

**Stop and ask the human for an explicit tag** when:

- ECR returns no tags for the chosen image repo (image not mirrored yet).
- A required **`*-faire`** repo has no tag that matches the workload — do **not** fall back to
  `wiz/node`, `wiz/eclipse-temurin`, or pip `wiz/python`. Ask how to proceed; default them to
  Slack **`#prod-infra-security-help`**.
- Snowflake / ECR / catalog discovery all fail or are unavailable.
- Multiple equally-valid flavor tags exist and no clear winner.

Do **not** invent or assume a tag. Include the proposed `FROM` line in the plan only
after the tag is confirmed. Skip `-hardened` and `-r` revision tags when filtering ECR
results.

Ask the human to choose when discovery fails, the archetype is ambiguous, or
multiple flavor tags could apply:

- [Wiz secured image catalog](https://app.wiz.io/inventory/secured-image-catalog) — Requires [Wiz Global Reader](https://app.opal.dev/groups/21287eaf-5f8e-4bda-9011-57f88187e6c7)

**Rule of thumb** (most specific wins):

1. **Application-specific image** — e.g. `mysql` or `datadog-agent`
2. **Faire golden image** — for **Node**, **Eclipse Temurin**, and **pip Python**
   (`main/platform-configs/*-faire`); for **uv Python**, `wiz/python:<version>-uv` (no golden `-uv`)
3. **Other `wiz/<runtime>`** — when no `*-faire` golden image exists (e.g. `wiz/go`) or the human
   explicitly chose a `wiz/*` mirror over golden
4. **`wizos-base`** — generic fallback

Reference the catalog entry name when proposing a `FROM` line.

**Pin specific versions** — choose an explicit tag from the catalog or ECR; never guess.

- **Golden `*-faire`** — full tag **`<language-version>-<YYYYMMDD>[-<revision>]`** (see table
  above). Declare a top-level `ARG` default (e.g. `ARG NODE_FAIRE_TAG=24-20261102`) so automation
  and `build.properties` / `--build-arg` can bump weekly rebuilds in one line.
- **Other Wiz images** — prefer **`MAJOR.MINOR.PATCH`** when available; otherwise `MAJOR.MINOR`.
  Skip `-hardened` and `-r` revision tags on `wiz/*`.

Do not use `:latest` or other floating tags (except `wizos-base` — section 2). Apply the same
`ARG` pattern to **every** runtime `FROM` you convert.

#### wizos-base only: `latest`

`wiz/wizos-base` publishes no versioned tags — ECR has only `latest`. Do not
invent tags or ask the human to pick a version.

```dockerfile
FROM 632898149584.dkr.ecr.us-east-1.amazonaws.com/wiz/wizos-base:latest
```

For all other Wiz images, continue pinning an explicit tag from ECR or the catalog.

```dockerfile
# Tag from ECR on main/platform-configs/eclipse-temurin-faire (MAJOR-YYYYMMDD[-revision])
ARG TEMURIN_FAIRE_TAG=25-20261022-2

# Before
FROM eclipse-temurin:25-jdk-noble

# After — prefer eclipse-temurin-faire over wiz/eclipse-temurin
FROM 632898149584.dkr.ecr.us-east-1.amazonaws.com/main/platform-configs/eclipse-temurin-faire:${TEMURIN_FAIRE_TAG}
```

Apply the same pattern to **every** `FROM` in the Dockerfile — WizOS runtime
base, intermediate download stages (`ubuntu`, `gradle`, `node`, …), and copied
tool versions in curl URLs (`ARG YQ_VERSION=4.44.3`).

### Production ECR path

Pull from Production ECR (account `632898149584`):

- **Faire golden images** (Python, Node, Eclipse Temurin) — **default** when converting
  these runtimes; more stable than `wiz/*` during catalog regsync:
  `632898149584.dkr.ecr.us-east-1.amazonaws.com/main/platform-configs/<name>-faire:<tag>`
- **Other WizOS images:**
  `632898149584.dkr.ecr.us-east-1.amazonaws.com/wiz/<image>:<tag>`

## 3. WizOS build secrets and apk-auth

WizOS builds require `WIZOS_CLIENT_ID` and `WIZOS_CLIENT_SECRET` BuildKit
secrets (SSM: `/external/WIZOS_CLIENT_ID`, `/external/WIZOS_CLIENT_SECRET` in the
production AWS account).

### Load secrets for local builds

After section 0.1 auth, export for the build session:

```bash
export WIZOS_CLIENT_ID="$(
  aws ssm get-parameter --name /external/WIZOS_CLIENT_ID --with-decryption \
    --query Parameter.Value --output text
)"
export WIZOS_CLIENT_SECRET="$(
  aws ssm get-parameter --name /external/WIZOS_CLIENT_SECRET --with-decryption \
    --query Parameter.Value --output text
)"
```

Do not commit or log these values. CI pipelines source them from their own
secret stores — only document the local SSM flow for developer verification.

Mount apk-auth secrets **only** on `RUN` lines that run `apk add` or set up the
runtime user (`adduser`, `shadow`, home dirs, `chown`). Do **not** mount secrets
on `RUN` lines that only download binaries, run verification commands, or
`COPY` artifacts — those do not need `apk-auth`.

The apk-auth `RUN` should stay **small**: chain `apk-auth` with `apk add` and
user setup that depends on packages from that same step (e.g. `apk add shadow`
then `adduser`). **Do not** fold unrelated work into that layer — vendor
downloads (`curl`/`wget`), separate tool installs, and in-build checks
(`aws --version`) belong in their own `RUN` unless the source Dockerfile already
combined them in one step.

When the source Dockerfile already uses multiple `RUN` steps, preserve that
structure on WizOS where each step still makes sense (e.g. keep `kubectl` in
its own `RUN`).

```dockerfile
# hadolint ignore=SC2046
# When the source sets USER — install shadow and adduser in the apk-auth RUN
RUN --mount=type=secret,id=WIZOS_CLIENT_ID \
    --mount=type=secret,id=WIZOS_CLIENT_SECRET \
    export $(WIZOS_SECRET_PATH=/run/secrets apk-auth) && apk add --no-cache shadow \
    && adduser -D -u 1000 myapp
```

Pass secrets at build time (after exporting from SSM — see above):

```bash
DOCKER_BUILDKIT=1 docker build \
  --secret id=WIZOS_CLIENT_ID,env=WIZOS_CLIENT_ID \
  --secret id=WIZOS_CLIENT_SECRET,env=WIZOS_CLIENT_SECRET \
  …
```

Remove the redundant manual `export WIZOS_CLIENT_ID=…` lines when SSM export
above is already in the session.

`env=…` tells Docker to read each value from a **shell environment variable** by
that name; `id=…` is the secret id exposed inside the build (must match the
Dockerfile `--mount=type=secret,id=…`).

## 4. Runtime user (`USER`)

**Convert as-is** — preserve the source image's effective runtime user; see
[section 4.1](#41-runtime-command-entrypoint-and-cmd) for `ENTRYPOINT` / `CMD`:

| Source Dockerfile                | Converted WizOS image                             |
| -------------------------------- | ------------------------------------------------- |
| No `USER` (runs as root)         | **No `USER`** — do not add `adduser` or `USER`    |
| `USER` set to a named user       | Create that user on WizOS and set the same `USER` |
| Debian `usermod`/`ubuntu` rename | `adduser -D` equivalent (see below)               |

Do **not** add a non-root `USER` during conversion because it is a security best
practice. Tooling and sidecar images are often root-only by design; the
orchestrator (Buildkite, Kubernetes `securityContext`, etc.) may set identity
separately. Adding `USER` when the source had none is a **breaking change** —
only do so when the human explicitly requests it and call it out in the
conversion plan.

When the source **does** set `USER`, create the user on WizOS with `adduser`/`addgroup`
behind `apk-auth`. Mount `apk-auth` on the `RUN` that installs `shadow` and runs
`adduser` (section 3).

**Always pin UID/GID** to match the source image — see [section 4.3](#43-runtime-identity-uidgid).
Declare `ARG RUNTIME_UID` and `ARG RUNTIME_GID` with discovered defaults; reference
them in `addgroup`/`adduser`. Do not rely on Alpine/WizOS auto-assignment
(`adduser -S` without `-u`/`-g` often assigns a different uid than Debian `useradd -r`).

| Source pattern               | UID discovery                                                         | WizOS conversion                                                                                                |
| ---------------------------- | --------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------- |
| `useradd -r` / `groupadd -r` | Run on source base or built source image; typically **999** on Debian | `ARG RUNTIME_UID` / `ARG RUNTIME_GID` + `addgroup -S -g ${RUNTIME_GID} …` + `adduser -S -u ${RUNTIME_UID} -G …` |
| `useradd -u 1000` (explicit) | Use literal `-u`/`-g` from Dockerfile                                 | Same values as `RUNTIME_UID` / `RUNTIME_GID` defaults                                                           |
| `USER 1000` (numeric)        | Use that number                                                       | `RUNTIME_UID=1000` / `RUNTIME_GID=1000` defaults                                                                |
| `usermod`/`ubuntu` rename    | `id <final-user>` on source image                                     | `RUNTIME_UID` / `RUNTIME_GID` + `adduser -D -u ${RUNTIME_UID} -G …`                                             |

Do **not** carry the Ubuntu `usermod`/`ubuntu` rename pattern — WizOS has no
pre-created user to reuse:

```dockerfile
# Before
RUN usermod -l myapp ubuntu \
  && usermod -d /home/myapp -m myapp \
  && groupmod -n myapp ubuntu
USER myapp

# After — uid/gid from section 4.3 discovery (example: 1000)
ARG RUNTIME_UID=1000
ARG RUNTIME_GID=1000
RUN addgroup -S -g ${RUNTIME_GID} myapp \
  && adduser -S -u ${RUNTIME_UID} -G myapp myapp
USER myapp
```

**web-goose lesson:** Debian `useradd -r faire` → UID **999**. Unpinned Alpine
`adduser -S faire` → UID **100**. Kubernetes `runAsUser: 999` caused `kubectl exec`
to run as an unmapped UID and `whoami` to fail. Fix: `ARG RUNTIME_UID=999`,
`ARG RUNTIME_GID=999`, then `addgroup -S -g ${RUNTIME_GID} faire` +
`adduser -S -u ${RUNTIME_UID} -G faire …`.

When the human explicitly asks to **add** non-root `USER` to a root-only source
image, document the breaking change in the plan and proceed only after
confirmation.

## 4.1 Runtime command (`ENTRYPOINT` and `CMD`)

**Preserve effective runtime behavior** — the converted container must start the
same way the **source image** did before conversion, not the same way the source
**base image** defaults behave in isolation.

### Explicit vs inherited directives

| Where `ENTRYPOINT` / `CMD` is defined                                     | Conversion rule                                                                                                                                                                                                                                                                           |
| ------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Explicit line in the source Dockerfile**                                | Copy that line **verbatim** (same instruction form, same arguments).                                                                                                                                                                                                                      |
| **Only inherited from the source base image** (no line in the Dockerfile) | **Do not** add an `ENTRYPOINT` / `CMD` line copied from `docker inspect` of the old base. Let the Wiz base defaults apply, or add the minimum override (`ENTRYPOINT []`, explicit `CMD`) so the **built image's** effective config matches the **source built image's** effective config. |
| **Wiz base injects a default the source image did not have**              | Add `ENTRYPOINT []` (or the smallest override) so converted behavior matches the source built image.                                                                                                                                                                                      |

During Phase 1, inspect **both** bases and the **source built image** when
available:

```bash
# Base images (pre-conversion FROM arg resolved)
docker inspect --format 'Entrypoint={{json .Config.Entrypoint}} Cmd={{json .Config.Cmd}}' \
  "<source-base-image>:<tag>"
docker inspect --format 'Entrypoint={{json .Config.Entrypoint}} Cmd={{json .Config.Cmd}}' \
  "632898149584.dkr.ecr.us-east-1.amazonaws.com/wiz/<wiz-image>:<tag>"

# Best: built source image before conversion (same build-args as CI)
docker inspect --format 'Entrypoint={{json .Config.Entrypoint}} Cmd={{json .Config.Cmd}}' \
  "<name>:source-test"
```

Record all three in the conversion plan (**Runtime command**). Call out any
override (`ENTRYPOINT []`, explicit `CMD`) before implementing.

### Wiz base overrides

WizOS base images often ship their own `ENTRYPOINT` / `CMD` (e.g. `python-faire`
sets `ENTRYPOINT ["python"]` while `python:*-slim` does not). When the source
Dockerfile omits a directive that the **new** Wiz base would inject, add an
explicit override so the converted image matches the **source built image**:

| Source Dockerfile                       | Wiz base default differs?                 | Converted Dockerfile                          |
| --------------------------------------- | ----------------------------------------- | --------------------------------------------- |
| No `ENTRYPOINT` (inherits base default) | Wiz base sets one                         | Add `ENTRYPOINT []` to clear the base default |
| No `ENTRYPOINT` (inherits base default) | Wiz base has none                         | **No `ENTRYPOINT` line** — do not add one     |
| `ENTRYPOINT ["foo"]` (or shell form)    | —                                         | Same `ENTRYPOINT` line as source              |
| No `CMD`                                | Wiz base `CMD` matches source built image | No change                                     |
| No `CMD`                                | Wiz base `CMD` differs                    | Add the source built image's effective `CMD`  |
| `CMD …` present                         | —                                         | Same `CMD` line as source                     |

```dockerfile
# Before — python:3.13-slim has no ENTRYPOINT; only CMD
FROM python:3.13-slim
CMD ["python", "app.py"]

# After — python-faire sets ENTRYPOINT ["python"]; clear it to match slim behavior
ARG PYTHON_FAIRE_TAG=3.13.12-20261102
FROM 632898149584.dkr.ecr.us-east-1.amazonaws.com/main/platform-configs/python-faire:${PYTHON_FAIRE_TAG}
ENTRYPOINT []
CMD ["python", "app.py"]
```

```dockerfile
# Before — explicit entrypoint and command (script is COPY'd or installed in image)
FROM ubuntu:24.04
COPY docker-entrypoint.sh /docker-entrypoint.sh
ENTRYPOINT ["/docker-entrypoint.sh"]
CMD ["nginx", "-g", "daemon off;"]

# After — copy both lines unchanged (only base image changes)
FROM 632898149584.dkr.ecr.us-east-1.amazonaws.com/wiz/wizos-base:latest
COPY docker-entrypoint.sh /docker-entrypoint.sh
ENTRYPOINT ["/docker-entrypoint.sh"]
CMD ["nginx", "-g", "daemon off;"]
```

### Node base images (`dockerhub/node` → `node-faire`)

Convert runtime stages to the Faire Node golden image
(`main/platform-configs/node-faire`), not `wiz/node`, unless the human explicitly chooses
the Wiz mirror. If `node-faire` tags are missing, stop and ask — default **`#prod-infra-security-help`**.

Official Node images set `ENTRYPOINT ["docker-entrypoint.sh"]` on the base. **`node-faire` has no
`docker-entrypoint.sh`** (per **platform-configs** container image definition; confirm with
`docker inspect` on the pinned tag). Do not copy Hub entrypoint behavior onto golden Node.

| Source Dockerfile                                         | Wrong (causes crash loop)                                                                          | Correct                                                                                                                              |
| --------------------------------------------------------- | -------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------ |
| Only `CMD ["node", "./server.js"]` (no `ENTRYPOINT` line) | Adding `ENTRYPOINT ["docker-entrypoint.sh"]` because `docker inspect` on `dockerhub/node` shows it | **No `ENTRYPOINT` line** — keep only the existing `CMD`. If the WizOS Node base injects an unwanted entrypoint, add `ENTRYPOINT []`. |

**Example problem caused by blindly copying ENTRYPOINT (web-goose):** converting to `node-faire` (or `wiz/node`) and adding
`ENTRYPOINT ["docker-entrypoint.sh"]` when the source Dockerfile had only `CMD`
caused immediate crash-loop backoff (`docker-entrypoint.sh: not found`). The fix
was to remove the added `ENTRYPOINT` and keep `CMD ["node", "./server.js"]`.

### Rules

Do **not** drop, rewrite, or "simplify" **explicit** `ENTRYPOINT` / `CMD` lines
from the source Dockerfile.

Do **not** add `ENTRYPOINT` / `CMD` lines taken from `docker inspect` of the
source **base** when the source Dockerfile does not declare them.

Do **not** rely on inheriting Wiz base defaults when the source built image did
not.

For exec-form `ENTRYPOINT` that references a path, confirm that path exists in
the converted image filesystem ([section 9.5](local-build-verification.md#95-tier-b--runtime-sanity-default-entrypoint)) — either `COPY`/`RUN` in the
Dockerfile or a file provided by the Wiz base.

If unsure what the source **built image** or WizOS base effective config is,
**stop and ask** the human for explicit instructions.

## 4.2 Shell availability

WizOS defaults to **`/bin/sh`**. Many off-the-shelf bases (Ubuntu,
Debian, `python:*-slim`, etc.) ship **`/bin/bash`** and use it as the default
login shell. The converted image must provide every shell that the conversion
depends on — do not assume bash is present on WizOS.

### Phase 1 audit

1. **List shells in the source base image** (when the image is pullable):

   ```bash
   docker run --rm --entrypoint /bin/sh <source-base> -c \
     'command -v sh bash dash zsh ksh 2>/dev/null; ls -1 /bin/*sh /usr/bin/*sh 2>/dev/null'
   ```

2. **Grep the Dockerfile and copied artifacts** for shell usage:
   - Explicit invocations: `/bin/bash`, `bash -c`, `#!/bin/bash`, `#!/usr/bin/env bash`
   - Shell-form directives: `RUN …`, `ENTRYPOINT …`, `CMD …` (Docker uses `/bin/sh -c`)
   - `SHELL` instruction or `ENV SHELL=…`
   - Scripts `COPY`/`ADD`ed into the image — read shebang lines

3. **Note WizOS base defaults** — language images may set `ENTRYPOINT` to the
   runtime binary, not a shell; generic `wizos-base` provides `/bin/sh` only
   unless you add more.

### Preservation rules

| Situation                                                          | Action                                                                                                                                                       |
| ------------------------------------------------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| Dockerfile (or copied scripts) **executes** a shell                | **Must** include that shell in the converted image — e.g. `apk add --no-cache bash` behind `apk-auth` when the source used bash                              |
| Source image has a shell **not** used in the Dockerfile            | **Ask the human** whether it is required for downstream use: `docker run … bash`, CI/Kubernetes `command`/`args`, shebangs on mounted configs, operator docs |
| Only shell-form `RUN` / default `sh -c` behavior                   | `/bin/sh` on WizOS is sufficient — no `bash` unless bash-specific syntax or features are used                                                                |
| Source defaulted to bash but Dockerfile only uses shell-form `RUN` | `/bin/sh` is usually enough; call out the bash → sh change in the plan if the source base shipped bash                                                       |

**When in doubt about bash:** most Ubuntu/Debian-derived images include bash;
WizOS does not unless installed. If the human confirms downstream consumers
invoke bash, add `bash` via `apk add` in the `apk-auth` `RUN` (section 3).

```dockerfile
# Source used bash explicitly — converted image must install bash
RUN --mount=type=secret,id=WIZOS_CLIENT_ID \
    --mount=type=secret,id=WIZOS_CLIENT_SECRET \
    export $(WIZOS_SECRET_PATH=/run/secrets apk-auth) && \
    apk add --no-cache bash \
    && /bin/bash -c 'set -euo pipefail; ./scripts/setup.sh'
```

```dockerfile
# Copied script with bash shebang — install bash before COPY or in same apk-auth RUN
RUN --mount=type=secret,id=WIZOS_CLIENT_ID \
    --mount=type=secret,id=WIZOS_CLIENT_SECRET \
    export $(WIZOS_SECRET_PATH=/run/secrets apk-auth) && apk add --no-cache bash
COPY scripts/entrypoint.sh /entrypoint.sh
ENTRYPOINT ["/entrypoint.sh"]   # shebang #!/bin/bash
```

Document shell decisions in the conversion plan (template: **Shell availability**).
Do not drop a shell the Dockerfile uses; do not add shells the human confirms
are unused.

## 4.3 Runtime identity (UID/GID)

When the source Dockerfile sets `USER <name>` (or `USER` with a group via
`COPY --chown`), the converted image must create that user with the **same**
numeric uid and gid as the source image. Kubernetes and other orchestrators often
pin `runAsUser` / `runAsGroup` to those values even when the Dockerfile does not
spell them out.

### Phase 1 discovery (mandatory when `USER` is set)

Resolve uid/gid **before** writing WizOS `adduser` lines. Prefer a built source
image when available:

```bash
# Best: built source image (same user-creation RUN as pre-conversion Dockerfile)
docker run --rm --entrypoint /bin/sh <name>:source-test \
  -c 'id <username>; grep "^<username>:" /etc/passwd; grep "^<username>:" /etc/group'
```

If no source image exists yet, replay user creation on the source base image:

```bash
docker run --rm --entrypoint /bin/sh <source-base-image>:<tag> -c \
  '<exact groupadd/useradd RUN from Dockerfile> && id <username>'
```

When the Dockerfile uses explicit `-u`/`-g` flags, record those literals. When it
uses Debian `-r` (system user) without `-u`, **still run discovery** — `-r` is not
explicit in the Dockerfile but assigns a stable distro-specific uid (often **999**
on Debian).

Record in the conversion plan (**Runtime identity (UID/GID)**):

- Username and discovered `uid:gid`
- Planned build args: `ARG RUNTIME_UID=<uid>` and `ARG RUNTIME_GID=<gid>` (declare
  **after** `FROM`, defaults = discovered values — section 8.1)
- Planned WizOS: `addgroup -S -g ${RUNTIME_GID} <group>` + `adduser -S -u ${RUNTIME_UID} -G <group> …`
- Mismatch risk when unpinned (call out Debian vs Alpine defaults)

### Phase 3 implementation

Declare `RUNTIME_UID` and `RUNTIME_GID` **after** the stage `FROM` line, with
defaults set to the discovered source values. Reference them in `addgroup` /
`adduser` — do not hardcode uid/gid literals in the `RUN` when the source image
had a named runtime user:

```dockerfile
# Example: source Debian useradd -r faire → uid 999
ARG RUNTIME_UID=999
ARG RUNTIME_GID=999

RUN --mount=type=secret,id=WIZOS_CLIENT_ID \
    --mount=type=secret,id=WIZOS_CLIENT_SECRET \
    export $(WIZOS_SECRET_PATH=/run/secrets apk-auth) && \
    apk add --no-cache shadow bash \
    && addgroup -S -g ${RUNTIME_GID} faire \
    && adduser -S -u ${RUNTIME_UID} -G faire -h /home/faire -s /bin/bash faire
USER faire
```

Use generic names `RUNTIME_UID` / `RUNTIME_GID` unless the image has multiple
runtime users (then use per-user arg names and document in the plan). CI and
local builds can override with `--build-arg RUNTIME_UID=…` when orchestrator
identity differs from the discovered default.

When `COPY --chown=<user>:<group>` references the runtime user, uid/gid parity is
**required** for file permissions — not only for `kubectl exec` identity.

### Phase 3 verification (Tier A+)

After both source and converted images are built:

```bash
docker run --rm --entrypoint /bin/sh <name>:source-test -c 'id <username>'
docker run --rm --entrypoint /bin/sh <name>:wizos-test -c 'id <username>'
```

**Pass** only when `uid=` and `gid=` match between outputs. A mismatch is a
**regression** — fix `RUNTIME_UID` / `RUNTIME_GID` defaults or `adduser`/`addgroup`
references before sign-off.

## 5. apt-get → apk

**Convert as-is** — map packages and install steps faithfully. Preserve any
in-build verification commands already in the source Dockerfile (e.g.
`aws --version`). **Do not add** new binary smoke tests during conversion.

“Convert as-is” applies to **packages, verification commands, runtime
directives** (`USER` — sections 4 and 4.3; `ENTRYPOINT` / `CMD` — section 4.1; shells —
section 4.2) — not to collapsing every source `RUN` into a single layer.
Prefer matching the source Dockerfile’s `RUN` boundaries.

```dockerfile
# Before
RUN apt-get update && apt-get install -y --no-install-recommends curl git \
  && apt-get clean && rm -rf /var/lib/apt/lists/*

# After
RUN apk add --no-cache curl git
```

Drop apt list cleanup (`apt-get clean`, `/var/lib/apt/lists`). Swap `# hadolint
ignore=DL3008` for `DL3018` where needed.

Audit every `curl`/`wget` install — many exist because Debian packages lag, not
because apk lacks the tool. Prefer `apk add` for common CLIs (`aws-cli`,
`github-cli`, `git`, `jq`, `curl`) before keeping a manual download.

| apt                          | apk          | Notes                                                                                     |
| ---------------------------- | ------------ | ----------------------------------------------------------------------------------------- |
| `software-properties-common` | —            | apt-only; remove                                                                          |
| `apt-transport-https`        | —            | apt-only; remove                                                                          |
| `python3-pip`                | `py3-pip`    |                                                                                           |
| `xz-utils`                   | `xz`         | CLI tools (`unxz`, etc.); use `xz-libs` only if you need the library without the binaries |
| `build-essential`            | `build-base` | gcc, make, libc dev headers                                                               |
| `pkg-config`                 | `pkgconf`    | Alpine package name; provides `pkg-config` binary                                         |
| `bash` (when required)       | `bash`       | WizOS has `/bin/sh` only by default; add when section 4.2 requires bash                   |

Debian `python3-<module>` packages (e.g. `python3-requests`, `python3-boto3`)
usually have **no apk equivalent**. Install `python3` and `py3-pip`, then use
pip. Some libraries are packaged as `py3-*` on Alpine; check the WizOS catalog
before defaulting to pip.

```dockerfile
# Before
RUN apt-get install -y python3-pip python3-requests python3-boto3

# After
RUN apk add --no-cache python3 py3-pip \
  && pip3 install --no-cache-dir requests boto3
```

## 6. GPG and repository keyrings

| Debian / apt                                 | Alpine / apk                                |
| -------------------------------------------- | ------------------------------------------- |
| `gpg --dearmor -o /etc/apt/keyrings/foo.gpg` | `curl … -o /etc/apk/keys/foo.rsa.pub`       |
| `deb [signed-by=…] …` in `sources.list.d/`   | `echo "https://…" >> /etc/apk/repositories` |

Do not `gpg --dearmor` for apk repos. Remove `gpg`/`gnupg` if only used for apt
keyrings.

```dockerfile
# Before — key + repo (Adoptium example)
curl -fsSL https://packages.adoptium.net/artifactory/api/gpg/key/public \
  | gpg --dearmor -o /etc/apt/keyrings/adoptium.gpg
echo "deb [signed-by=/etc/apt/keyrings/adoptium.gpg] \
  https://packages.adoptium.net/artifactory/deb $(. /etc/os-release && echo $VERSION_CODENAME) main" \
  | tee /etc/apt/sources.list.d/adoptium.list

# After — key + repo
curl -fsSL \
  https://packages.adoptium.net/artifactory/api/security/keypair/public/repositories/apk \
  -o /etc/apk/keys/adoptium.rsa.pub
echo "https://packages.adoptium.net/artifactory/apk/alpine/main" >> /etc/apk/repositories
```

**Vendors with no apk repo** — remove the apt keyring and sources list:

```dockerfile
# Before — GitHub CLI deb repo
curl -fsSL https://cli.github.com/packages/githubcli-archive-keyring.gpg \
  | tee /etc/apt/trusted.gpg.d/githubcli-archive-keyring.gpg > /dev/null
echo "deb [signed-by=…] https://cli.github.com/packages stable main" \
  | tee /etc/apt/sources.list.d/github-cli.list > /dev/null
RUN apt-get install -y gh

# After — WizOS apk package
RUN apk add --no-cache github-cli
```

For tools with no apk package, copy a binary from an intermediate stage:

```dockerfile
ARG TARGETARCH
ARG YQ_VERSION=4.44.3
ARG WIZOS_BASE_TAG=latest
FROM ubuntu:24.04 AS cli_tools
RUN curl -fL "https://github.com/mikefarah/yq/releases/download/v${YQ_VERSION}/yq_linux_${TARGETARCH}" \
  -o /out/yq && chmod +x /out/yq

FROM 632898149584.dkr.ecr.us-east-1.amazonaws.com/wiz/wizos-base:${WIZOS_BASE_TAG}
COPY --from=cli_tools /out/yq /usr/local/bin/yq
```

Never leave `/etc/apt/` entries in a WizOS image.

## 7. Multi-stage builds

Keep off-the-shelf intermediate stages when they simplify downloads; copy only
artifacts into the WizOS runtime stage. Mount apk-auth only on WizOS `RUN` lines
that run `apk add` or set up `USER` when the source Dockerfile does (section 4).

```dockerfile
# Before — single Ubuntu runtime stage
ARG UBUNTU_VERSION=24.04
ARG TARGETARCH
ARG YQ_VERSION=4.44.3
FROM ubuntu:${UBUNTU_VERSION}
RUN apt-get update && apt-get install -y curl \
  && curl -fL "https://github.com/mikefarah/yq/releases/download/v${YQ_VERSION}/yq_linux_${TARGETARCH}" \
    -o /usr/local/bin/yq

# After — download stage + WizOS runtime
ARG UBUNTU_VERSION=24.04
ARG TARGETARCH
ARG YQ_VERSION=4.44.3
ARG WIZOS_BASE_TAG=latest
FROM ubuntu:${UBUNTU_VERSION} AS cli_tools
RUN apt-get update && apt-get install -y curl \
  && curl -fL "https://github.com/mikefarah/yq/releases/download/v${YQ_VERSION}/yq_linux_${TARGETARCH}" \
    -o /out/yq && chmod +x /out/yq

FROM 632898149584.dkr.ecr.us-east-1.amazonaws.com/wiz/wizos-base:${WIZOS_BASE_TAG}
COPY --from=cli_tools /out/yq /usr/local/bin/yq

RUN yq --version
```

The example above has no `USER` in the source — the converted image stays
root. Add `adduser` and `USER` only when the source Dockerfile sets `USER`.

## 8. Build arguments and architecture

### 8.1 `ARG` scoping

Follow normal Docker `ARG` rules:

- **Referenced in `FROM`** (e.g. `FROM ubuntu:${UBUNTU_VERSION}`) — declare
  **before** that `FROM` line.
- **Referenced in `RUN`, `COPY`, `ENV`, or other instructions** — declare
  **after** the `FROM` line in that build stage (within the stage's context).

`ARG` values do not carry across `FROM` lines. Re-declare in each stage that
uses them. Example: `ARG KUBECTL_VERSION=1.30.0` before `FROM` does **not**
expand in a later `RUN` — declare it again after `FROM` if `RUN` references it.

When converting, drop `ARG`s that no longer apply (e.g. `UBUNTU_VERSION` after
switching to `wizos-base`) and update `build.properties` to match.

When the source sets `USER`, add `RUNTIME_UID` and `RUNTIME_GID` **after** `FROM`
with defaults from [section 4.3](#43-runtime-identity-uidgid) discovery. Reference
`${RUNTIME_UID}` / `${RUNTIME_GID}` in the `adduser` `RUN` — do not hardcode
discovered literals. Override at build time with `--build-arg` when needed.

### 8.2 Architecture (`TARGETARCH`)

Multi-platform builds (`linux/amd64`, `linux/arm64`) set `TARGETARCH` to
`amd64` or `arm64`. Replace hardcoded download URLs (`linux_amd64`,
`x86_64-linux-gnu`, etc.) with `TARGETARCH` or a per-vendor arch mapping.

Re-declare `ARG TARGETARCH` in **each build stage** that uses it (section 8.1).

```dockerfile
ARG TARGETARCH
ARG YQ_VERSION=4.44.3

# Vendor uses Docker arch names directly
RUN curl -fL "https://github.com/mikefarah/yq/releases/download/v${YQ_VERSION}/yq_linux_${TARGETARCH}" \
  -o /usr/local/bin/yq

# Vendor uses different names — map from TARGETARCH
RUN DATADOG_CI_ARCH=$([ "${TARGETARCH}" = "amd64" ] && echo "x64" || echo "arm64") \
  && curl -fL "…/datadog-ci_linux-${DATADOG_CI_ARCH}" -o /usr/local/bin/datadog-ci

# Vendor publishes musl-only Linux builds — map arch, document why musl is kept
ARG CODEX_VERSION=0.130.0
RUN CODEX_ARCH=$([ "${TARGETARCH}" = "amd64" ] && echo "x86_64" || echo "aarch64") \
  && curl -fsSL -o /tmp/codex.tar.gz \
    "https://github.com/openai/codex/releases/download/rust-v${CODEX_VERSION}/codex-${CODEX_ARCH}-unknown-linux-musl.tar.gz" \
  && tar -xzf /tmp/codex.tar.gz -C /tmp \
  && install -m 755 "/tmp/codex-${CODEX_ARCH}-unknown-linux-musl" /usr/local/bin/codex
```

Check each vendor's release page for arch naming — they are not standardized.
If a tool publishes only one architecture, restrict `platforms.txt` or document
the limitation rather than leaving a broken arm64 build.
