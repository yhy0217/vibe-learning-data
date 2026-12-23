## 9. Local build verification

After converting, build the image locally to confirm `apk-auth`, package installs,
and any `TARGETARCH` downloads work. Run from the **consuming repo's root**.

When reporting results, follow
[local-validation-output-template.md](local-validation-output-template.md) — do not
use a compact pass/fail table.

### 9.0 Build profiles and prep

Many repos cannot `docker build` from the Dockerfile directory alone. **Profiles**
are reference docs in `references/profiles/<name>.md` that document when they apply,
which prep commands to run, and where docker build paths land after prep. Generic
WizOS conversion rules live in [conversion-rules.md](conversion-rules.md); local
docker prep lives in profile references.

**Select the profile first in Phase 1** so the Phase 2 plan includes the chosen
profile, concrete prep commands, and docker context paths before Dockerfile
analysis completes. Confirm the profile choice with the human in the plan alongside
the rest of the conversion.

#### Discovery (Phase 1, step 1)

1. List profile references in [references/profiles/README.md](references/profiles/README.md).
2. Read each profile's **When this applies** preamble.
3. Match against the consuming repo and **source** Dockerfile path.
4. Follow the profile's resolution steps (e.g. **Resolve profile args**) to infer
   prep commands, `project`, `project_root`, `container_dir`, etc.
5. If no preamble matches, ask the human.

| Signal                                                                                                                                | Profile reference                                                                                      |
| ------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------ |
| Faire frontend monorepo; Dockerfile at `.agents/runner/Dockerfile`, built directly from `.agents/runner` with `build.properties` args | [references/profiles/frontend-agent-runner.md](references/profiles/frontend-agent-runner.md)           |
| Faire frontend monorepo; `project.json` has `build-docker-context` with executor `@faire/docker-context-nextjs:build`                 | [references/profiles/frontend-nextjs.md](references/profiles/frontend-nextjs.md)                       |
| it-eng-golang repo; Dockerfile at `services/<name>/Dockerfile` where `go.mod` depends on `github.com/Faire/`                          | [references/profiles/it-eng-golang-service.md](references/profiles/it-eng-golang-service.md)           |
| it-eng-python repo; Dockerfile at `projects/<name>/Dockerfile` where `requirements.txt` uses `git+https` to `it-eng-python`           | [references/profiles/it-eng-python-project.md](references/profiles/it-eng-python-project.md)           |
| platform-configs repo; Dockerfile at `containers/<name>/Dockerfile`                                                                   | [references/profiles/platform-configs-container.md](references/profiles/platform-configs-container.md) |

If multiple profiles could match, prefer the most specific and confirm with the human.

#### Phase 2 plan and Phase 3 prep

From the selected profile reference, copy into the conversion plan:

- Profile name and **why it applies** (preamble match)
- Resolved args (`project`, `project_root`, etc.)
- **Literal prep commands** from the profile
- Build context, Dockerfile `-f` path, and local image tags (fill in the path table)

In Phase 3, **run the prep commands directly** from the plan — no wrapper
scripts. **If any prep command fails, stop and alert the human** — do not run
docker builds until prep succeeds. Then follow the selected profile's docker
build commands (section 9).

#### Example: frontend Next.js

Profile: [references/profiles/frontend-nextjs.md](references/profiles/frontend-nextjs.md) —
follow that reference for prep (commands vary by app) and docker build paths. Do not
assume every Next.js app uses the same nx targets as spyglass.

Docker build commands: see the profile reference.

### Docker daemon

Before ECR login or `docker build`, confirm the Docker daemon is reachable:

```bash
if ! docker info >/dev/null 2>&1; then
  echo "Docker is not running."
fi
```

If Docker is not running, try to start **Rancher Desktop** and wait until the
daemon is ready (common on Faire Mac laptops):

```bash
# macOS — launch Rancher Desktop if installed
if ! docker info >/dev/null 2>&1; then
  if [ "$(uname -s)" = "Darwin" ] && [ -d "/Applications/Rancher Desktop.app" ]; then
    open -a "Rancher Desktop"
    echo "Waiting for Docker (Rancher Desktop)…"
    for i in $(seq 1 60); do
      docker info >/dev/null 2>&1 && break
      sleep 2
    done
  fi
fi

if ! docker info >/dev/null 2>&1; then
  echo "Docker is still not available — ask the human to start Rancher Desktop (or their Docker runtime) and retry."
  exit 1
fi
```

Poll for up to ~2 minutes. If Rancher is not installed, `open` fails, or the
daemon never becomes ready, **ask the human** to start Rancher Desktop (or
Docker) manually — do not proceed with the build until `docker info` succeeds.

### Platform

For **local smoke builds** (Tier A/B), always use the laptop's **native**
platform. Profile references include the `NATIVE_PLATFORM` snippet.

Do not build all `platforms.txt` entries locally unless the human explicitly
requests multi-arch verification — defer full platform coverage to CI.

### Build command

Requires section 0.1 auth, successful profile prep (section 9.0), and WizOS
secrets when the converted Dockerfile uses `apk-auth` (section 3). ECR login,
then build using the **selected profile reference** for `--build-arg`,
`--secret`, context, `-f`, and image tags.

Generic shape (substitute values from the profile):

```bash
NATIVE_PLATFORM="linux/$(uname -m)"
[ "$(uname -m)" = "aarch64" ] && NATIVE_PLATFORM="linux/arm64"
[ "$(uname -m)" = "x86_64" ] && NATIVE_PLATFORM="linux/amd64"

aws ecr get-login-password --region us-east-1 \
  | docker login --username AWS --password-stdin \
    632898149584.dkr.ecr.us-east-1.amazonaws.com

docker build \
  --platform "$NATIVE_PLATFORM" \
  # --build-arg … and --secret … per profile
  -f "<dockerfile>" \
  -t "<image>:wizos-test" \
  "<build-context>"
```

When converting an existing image, also build a **source reference image** for
Tier B log comparison — see the profile reference for the pre-conversion build
command. Use the same build context; restore the pre-conversion Dockerfile in
the context layout first when the profile requires it.

If the source image cannot be rebuilt locally, note that in the summary and ask
the human whether a previously published tag can stand in for `<name>:source-test`.

Fix any prep or build failure before finishing. **Do not proceed to docker build
after a failed prep step.**

Profile-specific examples:

- [references/profiles/frontend-agent-runner.md](references/profiles/frontend-agent-runner.md)
- [references/profiles/frontend-nextjs.md](references/profiles/frontend-nextjs.md)
- [references/profiles/it-eng-golang-service.md](references/profiles/it-eng-golang-service.md)
- [references/profiles/it-eng-python-project.md](references/profiles/it-eng-python-project.md)
- [references/profiles/platform-configs-container.md](references/profiles/platform-configs-container.md)

### 9.4 Tier A — Build sanity

Confirm the converted image filesystem is usable. **Override the entrypoint**
with `/bin/sh` — this only validates the image layer stack, not runtime startup:

```bash
docker run --rm --entrypoint /bin/sh "<name>:wizos-test" -c 'exit 0'
```

Tier A passing is **necessary but not sufficient** for conversion sign-off.

### 9.4.1 Tier A+ — UID/GID parity (when `USER` is set)

When the source Dockerfile sets `USER <username>`, verify the converted image
assigns the **same** numeric uid and gid. See [conversion-rules.md section
4.3](conversion-rules.md#43-runtime-identity-uidgid).

Run on **both** images after they are built:

```bash
docker run --rm --entrypoint /bin/sh "<name>:source-test" -c 'id <username>'
docker run --rm --entrypoint /bin/sh "<name>:wizos-test" -c 'id <username>'
```

**Pass** when `uid=` and `gid=` lines match. **Fail** when they differ — check
`RUNTIME_UID` / `RUNTIME_GID` defaults and `adduser`/`addgroup` references.
Unpinned WizOS `adduser -S` often assigns a different uid than Debian `useradd -r`
(e.g. 100 vs 999), which breaks Kubernetes `runAsUser` and `COPY --chown` alignment.

Include both commands and their full output in the validation report.

### 9.5 Tier B — Runtime sanity (default entrypoint)

Exercise the image's **default** `ENTRYPOINT` and `CMD` (no `--entrypoint`
override). The goal is to confirm the conversion did not **change startup
behavior** relative to the source image — not to prove the app is fully healthy
in isolation (missing env vars, databases, and other runtime deps are expected
locally).

#### Discover runtime metadata

Before running containers, collect from the Dockerfile and sibling docs only —
**do not invent** env vars or service dependencies:

- `ENV`, `EXPOSE`, `PORT`, `CMD` / `ENTRYPOINT` from the Dockerfile
- `README.md`, `smoke-test.json`, or `build.properties` beside the Dockerfile
- Health probe paths in the consuming repo (e.g. k8s/terraform `path = "/health"`)
- Ask the human when health path, port, or minimal env for a fair comparison is unclear

#### Static entrypoint path check (converted image)

When the converted image's effective `ENTRYPOINT` is a single executable path
(exec form), verify it exists before runtime smoke:

```bash
IMAGE="<name>:wizos-test"
ENTRYPOINT_PATH="$(
  docker inspect --format '{{if .Config.Entrypoint}}{{index .Config.Entrypoint 0}}{{end}}' "$IMAGE"
)"
if [ -n "$ENTRYPOINT_PATH" ] && [ "$ENTRYPOINT_PATH" != "null" ]; then
  docker run --rm --entrypoint /bin/sh "$IMAGE" -c \
    "test -e '$ENTRYPOINT_PATH' || { echo 'ENTRYPOINT path missing: $ENTRYPOINT_PATH'; exit 1; }"
fi
```

A missing path (e.g. `docker-entrypoint.sh` when the Dockerfile added one but **`node-faire` has none**
per platform-configs) is a **hard failure**
— fix the Dockerfile before Tier B.

#### Capture startup logs (source vs converted)

Run **both** images with the **same** script flags. Use only env vars already
set in the Dockerfile `ENV` instructions or that the human explicitly provided
for both runs — pass the same `--env` values to each invocation.

**Always use** `scripts/capture-runtime-logs.sh` ([skill script path](../SKILL.md#cross-repo-lookups)) — do not copy an inline shell function:

```bash
SKILL_ROOT="<directory-containing-SKILL.md>"
CAPTURE_RUNTIME_LOGS="${SKILL_ROOT}/scripts/capture-runtime-logs.sh"

"$CAPTURE_RUNTIME_LOGS" \
  --image "<name>:source-test" \
  --output /tmp/source-runtime.log \
  --smoke-seconds 20

"$CAPTURE_RUNTIME_LOGS" \
  --image "<name>:wizos-test" \
  --output /tmp/converted-runtime.log \
  --smoke-seconds 20
```

When the Dockerfile sets `PORT` / `EXPOSE`, add `--port` to **both** runs (same
container port, same `--env` overrides):

```bash
PORT=80   # from Dockerfile ENV / EXPOSE

"$CAPTURE_RUNTIME_LOGS" \
  --image "<name>:source-test" \
  --output /tmp/source-runtime.log \
  --smoke-seconds 20 \
  --port "$PORT" \
  --env "KEY=value"   # only when human supplied for BOTH images

"$CAPTURE_RUNTIME_LOGS" \
  --image "<name>:wizos-test" \
  --output /tmp/converted-runtime.log \
  --smoke-seconds 20 \
  --port "$PORT" \
  --env "KEY=value"
```

The script prints a foreground `docker run --rm -it …` repro command on
**stderr** before capture, and appends it to each output file footer as
`wizos-smoke-docker-run`. Use that line in conversion summaries and PR proof
(not only the `capture-runtime-logs.sh` invocation). Internally the script runs
detached (`docker run -d`), sleeps, captures logs with `docker logs`, and removes
the container — the `--rm -it` form matches manual reproduction: logs stream to
the terminal and the container is removed when you stop it (Ctrl+C).

The script appends deterministic metadata lines to each output file:

```text
wizos-smoke-docker-run=<shell-quoted docker run --rm -it …>
wizos-smoke-docker-logs=<shell-quoted docker logs <cid>>   # internal capture only
wizos-smoke-image=<tag>
wizos-smoke-running=true|false
wizos-smoke-exit=<code>
wizos-smoke-seconds=<n>
wizos-smoke-container-port=<n>   # when --port was set
wizos-smoke-host-port=<n>          # when --port was set and mapping succeeded
```

Parse `wizos-smoke-docker-run`, `wizos-smoke-running`, and `wizos-smoke-host-port`
from stderr or these footers when reporting validation and deciding whether to
run the health probe (section 9.6).

#### Compare logs — equivalence, not perfection

Read both log files and classify the outcome:

| Outcome                                                                                                                                                    | Verdict         | Action                                                                                           |
| ---------------------------------------------------------------------------------------------------------------------------------------------------------- | --------------- | ------------------------------------------------------------------------------------------------ |
| **Equivalent failure** — both exit or fail to bind for the same reason (e.g. missing `ENVIRONMENT`, Redis unreachable, expected config error)              | **Pass** Tier B | Note the shared limitation in the summary; proceed to health probe only if a container stayed up |
| **Equivalent success** — both stay running; logs show the same listen/ready messages (modulo base-image noise)                                             | **Pass** Tier B | Proceed to [health probe](#96-tier-b--health-endpoint-optional) if path is known                 |
| **Regression** — converted fails differently (e.g. `exec: "docker-entrypoint.sh": not found`, immediate exit while source stays up, new stack trace class) | **Fail**        | **Stop and escalate** to the human (section 9.7) — do not merge                                  |
| **Ambiguous** — cannot tell whether differences are base-image noise or a real regression                                                                  | **Fail**        | **Stop and escalate** (section 9.7)                                                              |

Normalization tips when comparing:

- Ignore timestamps, container IDs, and hostname lines
- Treat missing env / external service errors as **equivalent** when both images show the same error class
- Treat **new** entrypoint, permission, or missing-binary errors on the converted image as **regressions**

### 9.6 Tier B — Health endpoint (optional)

Only after Tier B log comparison **passes**, and only when a health path is
**documented** (see [Discover runtime metadata](#discover-runtime-metadata)) —
do not guess paths.

If either image has `wizos-smoke-running=true` in its log footer, read
`wizos-smoke-host-port` from the same file (when `--port` was used) and probe:

```bash
# Example: host port from converted image log footer
HOST_PORT="$(
  grep '^wizos-smoke-host-port=' /tmp/converted-runtime.log | tail -1 | cut -d= -f2-
)"
curl -fsS "http://127.0.0.1:${HOST_PORT}${HEALTH_PATH}"
```

Repeat for the source log when comparing health between both images.

| Outcome                                              | Verdict  | Action                                                      |
| ---------------------------------------------------- | -------- | ----------------------------------------------------------- |
| Both running; both return success on the health path | **Pass** | Note in summary                                             |
| Source healthy; converted unhealthy                  | **Fail** | **Escalate** (section 9.7)                                  |
| Neither reachable (both failed earlier for env/deps) | **Skip** | Already passed via log equivalence                          |
| Only converted running; health fails                 | **Fail** | **Escalate** unless logs explain an expected local-only gap |

### 9.7 Escalation — stop and ask the human

**Stop conversion sign-off** and ask the human what to do next when:

- Tier B log comparison shows a **regression** (section 9.5)
- Static entrypoint check fails (missing executable)
- Health probe passes on source but fails on converted
- You need env vars, secrets, or sidecar services not declared in the Dockerfile
  to make a fair comparison — ask the human to supply the **same** minimal set
  for both images, or to waive Tier B with justification
- Source image (`<name>:source-test`) could not be built and no substitute tag exists

In the escalation message, include:

1. What you ran (`docker run` args, images, timeout)
2. Relevant excerpts from `/tmp/source-runtime.log` and `/tmp/converted-runtime.log`
3. `docker inspect` `Entrypoint` / `Cmd` for source built, converted, and both bases
4. Your classification (equivalent failure vs regression vs ambiguous)
5. A concrete question — e.g. "Should converted image use `ENTRYPOINT []`?" or
   "Please provide env X for both smoke runs"

Do **not** add env vars, mock services, or Dockerfile changes beyond the agreed
plan to make Tier B pass without human confirmation.

### 9.8 Reporting local validation to the human

**Before delivering conversion results, read and follow**
[local-validation-output-template.md](local-validation-output-template.md).

That file defines the mandatory **Local validation** and **PR local testing proof**
sections. Do not substitute a compact pass/fail table for the full template.

Also include prerequisite commands when you ran them (ECR login, WizOS secret
export, `aws ecr get-login-password`) so the full session is reproducible.

If a command failed, include the **failed command** and the relevant stderr —
not only the fix you applied afterward.

### Platform / QEMU failures

If the build fails with errors that point at **cross-arch emulation** — QEMU,
`exec format error`, binfmt, `Illegal instruction`, slow/hung multi-platform
builds, or similar — **tell the human** what failed. Confirm you are already
building for `$NATIVE_PLATFORM` only (section 9). Do not treat emulator
flakiness as a Dockerfile bug without confirming a native-platform build was
attempted.

A passing native-platform **Tier A** build sanity check plus **Tier B** runtime
log comparison (and health probe when applicable) are sufficient for local
verification. Note in the PR or summary when full `platforms.txt` multi-arch
coverage was not verified locally — CI still builds all listed platforms (see
[references/profiles/platform-configs-container.md](references/profiles/platform-configs-container.md)).
