# Frontend Next.js docker build profile

## When this applies

Use this profile when **all** of the following are true:

- Consuming repo is the **Faire frontend monorepo** (yarn + nx at repo root)
- The app's `project.json` has a `build-docker-context` target with executor
  `@faire/docker-context-nextjs:build`
- You are editing the **source** Dockerfile at `<project_root>/Dockerfile`

**Examples:** `packages/internal-apps/spyglass` (cached), `packages/internal-apps/goose`
(simple), `packages/dev-portal/cms` (turbopack).

## Resolve profile args (Phase 1)

Given `<repo-root>` and `<path-to-Dockerfile>`:

1. Normalize to the **source** Dockerfile — if the path is under
   `…/docker-context/…/Dockerfile`, strip the `docker-context/` prefix to find
   `<project_root>`.
2. Otherwise `<project_root>` is the directory containing `Dockerfile`.
3. Read `<repo-root>/<project_root>/project.json`:
   - Confirm `build-docker-context.executor` is `@faire/docker-context-nextjs:build`
   - Set `<project>` to the `name` field (e.g. `spyglass`)
4. Resolve `<prep_variant>` — see [Resolve prep variant](#resolve-prep-variant)
   below. Record it in the conversion plan.

## Resolve prep variant

Apps sharing `@faire/docker-context-nextjs:build` use **different CI build
pipelines**. Pick the prep recipe that matches what Buildkite runs for the
project.

### Decision order

Apply in order; **stop at the first match**:

1. **Pipeline override** — read `<project_group>/pipeline.mts` (the
   `packages/<group>/pipeline.mts` that lists the nx project in a build step):
   - `buildAppAndUpload("<project>"` or `buildApp("<project>"` → **`simple`**
   - `buildAndUploadNextJSTurbopack` / `buildNextJSTurbopack` with
     `"<project>"` → **`turbopack`**
   - `buildAndUploadNextJS` / `buildNextJS` with `"<project>"` → **`cached`**
2. **`project.json` fallback** (when pipeline is ambiguous or shared):
   - `targets.download-nextjs-build-cache` exists → **`cached`**
   - `targets.build.options.turbopack === true` or
     `targets.dev.options.turbopack === true` → **`turbopack`**
   - otherwise → **`simple`**

When pipeline and `project.json` disagree, **pipeline wins** (it is what CI
runs). Example: visitor has cache targets but CI uses turbopack → **`turbopack`**.

### Variant summary

| Variant       | CI helper                                                | Typical apps                              | Cache download           |
| ------------- | -------------------------------------------------------- | ----------------------------------------- | ------------------------ |
| **cached**    | `buildNextJS` / `buildAndUploadNextJS`                   | spyglass, scanner, retailer, brand-portal | yes (when target exists) |
| **simple**    | `buildApp` / `buildAppAndUpload`                         | goose, ml-model-management                | no                       |
| **turbopack** | `buildNextJSTurbopack` / `buildAndUploadNextJSTurbopack` | cms, chatgpt-app, visitor, help-center    | no                       |

### `LOCAL_PROD`

Use `LOCAL_PROD=1` for all local prep variants — it mirrors PR-branch CI for
`buildNextJS` / turbopack steps and produces a docker-friendly production build.
Main-branch `buildApp` CI may omit `LOCAL_PROD`; local verification still uses
`LOCAL_PROD=1` unless the human asks to mirror main exactly.

### Optional `build-server`

When `targets.build-server` exists in `project.json`, run it after `build` and
before `build-docker-context` (matches `buildApp` CI:
`yarn nx run-many -t build,build-server -p <project>`). Skip when the target is
absent (goose, ml-model-management).

## Prep (from repo root)

Run the block for `<prep_variant>`. **If any command fails, stop and alert the
human** — do not run docker builds until prep succeeds.

**Do not** run `download-nextjs-build-cache` unless the variant is **`cached`**
and the target exists in `project.json`.

### Cached (`cached`)

```bash
cd <repo-root>

yarn nx run <project>:download-nextjs-build-cache \
  || echo "NextJS build cache miss — continuing with full build"
LOCAL_PROD=1 yarn nx run <project>:build
yarn nx run <project>:build-docker-context
```

### Simple (`simple`)

```bash
cd <repo-root>

LOCAL_PROD=1 yarn nx run <project>:build
# Only when targets.build-server exists in project.json:
# yarn nx run <project>:build-server
yarn nx run <project>:build-docker-context
```

### Turbopack (`turbopack`)

```bash
cd <repo-root>

LOCAL_PROD=1 yarn nx run <project>:build --turbopack
yarn nx run <project>:build-docker-context
```

## Platform

Use the laptop's **native** platform for local builds:

```bash
NATIVE_PLATFORM="linux/$(uname -m)"
[ "$(uname -m)" = "aarch64" ] && NATIVE_PLATFORM="linux/arm64"
[ "$(uname -m)" = "x86_64" ] && NATIVE_PLATFORM="linux/amd64"
```

## Docker build paths (after prep)

Substitute `<repo-root>`, `<project_root>`, and `<project>`:

| Variable            | Value                                                                 |
| ------------------- | --------------------------------------------------------------------- |
| Build context       | `<repo-root>/<project_root>/docker-context`                           |
| Dockerfile `-f`     | `<repo-root>/<project_root>/docker-context/<project_root>/Dockerfile` |
| Converted image tag | `<project>:wizos-test`                                                |
| Source image tag    | `<project>:source-test`                                               |
| Runtime port        | `80` (typical; confirm `ENV PORT` / `EXPOSE` in Dockerfile)           |

Edit the **source** Dockerfile at `<repo-root>/<project_root>/Dockerfile`. Prep
copies it into the docker-context layout used by `docker build`.

## Docker build commands

After section 0.1 auth and WizOS secrets ([section 3](../conversion-rules.md#3-wizos-build-secrets-and-apk-auth)):

**Converted image (WizOS):** use the Faire Node golden image
(`main/platform-configs/node-faire`), not `wiz/node`.

```bash
aws ecr get-login-password --region us-east-1 \
  | docker login --username AWS --password-stdin \
    632898149584.dkr.ecr.us-east-1.amazonaws.com

DOCKER_BUILDKIT=1 docker build \
  --platform "$NATIVE_PLATFORM" \
  --build-arg BUILD_SHA=local-test \
  --build-arg NODE_IMAGE_REPOSITORY=632898149584.dkr.ecr.us-east-1.amazonaws.com/main/platform-configs/node-faire \
  --build-arg NODE_VERSION=24 \
  --secret id=WIZOS_CLIENT_ID,env=WIZOS_CLIENT_ID \
  --secret id=WIZOS_CLIENT_SECRET,env=WIZOS_CLIENT_SECRET \
  -f "<repo-root>/<project_root>/docker-context/<project_root>/Dockerfile" \
  -t "<project>:wizos-test" \
  "<repo-root>/<project_root>/docker-context"
```

**Source image (Tier B reference)** — restore the pre-conversion Dockerfile in
the docker-context layout first:

```bash
docker build \
  --platform "$NATIVE_PLATFORM" \
  --build-arg BUILD_SHA=local-test \
  --build-arg NODE_IMAGE_REPOSITORY=632898149584.dkr.ecr.us-east-1.amazonaws.com/dockerhub/node \
  --build-arg NODE_VERSION=24 \
  -f "<repo-root>/<project_root>/docker-context/<project_root>/Dockerfile" \
  -t "<project>:source-test" \
  "<repo-root>/<project_root>/docker-context"
```

## Runtime smoke env (Tier B)

Next.js apps validate `@faire/next-utils/env` at instrumentation startup. Docker
images built for production set `NODE_ENV=production` but usually **do not** set
`ENVIRONMENT` — Tier B smoke runs will fail without it.

Use the same runtime overrides for **both** source and converted images. Pass
them to `capture-runtime-logs.sh` via repeatable `--env` (parent skill section
9.5). Do **not** bake these into the Dockerfile for conversion smoke.

**Default baseline** (matches `start-optimized` local production runs):

| Variable      | Value   |
| ------------- | ------- |
| `ENVIRONMENT` | `local` |
| `LOCAL_PROD`  | `1`     |

`NODE_ENV`, `PORT`, `NEXTJS_APPLICATION`, and `BUILD_SHA` are typically already
set in the image `ENV` / build-args.

Add app-specific `--env` only when documented in the app README or Dockerfile
(e.g. spyglass `NEXT_SERVER_ACTIONS_ENCRYPTION_KEY` via `CMD`, not Tier B).

**Tier B example** (substitute `<project>` and log paths). The script prints
`wizos-smoke-docker-run:` on stderr — copy that line into conversion summaries.

```bash
SKILL_ROOT="<directory-containing-convert-dockerfile-wizos-SKILL.md>"
CAPTURE_RUNTIME_LOGS="${SKILL_ROOT}/scripts/capture-runtime-logs.sh"

"$CAPTURE_RUNTIME_LOGS" \
  --image "<project>:source-test" \
  --output /tmp/<project>-source-runtime.log \
  --smoke-seconds 20 \
  --port 80 \
  --env ENVIRONMENT=local \
  --env LOCAL_PROD=1

"$CAPTURE_RUNTIME_LOGS" \
  --image "<project>:wizos-test" \
  --output /tmp/<project>-converted-runtime.log \
  --smoke-seconds 20 \
  --port 80 \
  --env ENVIRONMENT=local \
  --env LOCAL_PROD=1
```

## Examples

### spyglass — cached

**Applies because:** `packages/internal-apps/spyglass/project.json` uses
`@faire/docker-context-nextjs:build`; CI uses `buildAndUploadNextJS`.

**Prep variant:** `cached`

```bash
cd ~/faire/frontend

yarn nx run spyglass:download-nextjs-build-cache \
  || echo "NextJS build cache miss — continuing with full build"
LOCAL_PROD=1 yarn nx run spyglass:build
yarn nx run spyglass:build-docker-context
```

### goose — simple

**Applies because:** `packages/internal-apps/goose/project.json` uses
`@faire/docker-context-nextjs:build`; CI uses `buildAppAndUpload` (no
`download-nextjs-build-cache` target).

**Prep variant:** `simple`

```bash
cd ~/faire/frontend

LOCAL_PROD=1 yarn nx run goose:build
yarn nx run goose:build-docker-context
```

### cms — turbopack

**Applies because:** `packages/dev-portal/cms/project.json` uses
`@faire/docker-context-nextjs:build`; CI uses `buildAndUploadNextJSTurbopack`.

**Prep variant:** `turbopack`

```bash
cd ~/faire/frontend

LOCAL_PROD=1 yarn nx run cms:build --turbopack
yarn nx run cms:build-docker-context
```

**Paths (all variants):**

- Context: `<repo-root>/<project_root>/docker-context`
- `-f`: `<repo-root>/<project_root>/docker-context/<project_root>/Dockerfile`
- Tags: `<project>:wizos-test`, `<project>:source-test`
