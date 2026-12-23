# platform-configs container docker build profile

## When this applies

Use this profile when **all** of the following are true:

- Consuming repo is **platform-configs**
- Dockerfile path is `containers/<name>/Dockerfile`

**Example:** `containers/kaniko-warmer/Dockerfile`.

## Resolve profile args (Phase 1)

Given `<repo-root>` and `<path-to-Dockerfile>`:

1. Confirm the path is under `<repo-root>/containers/<name>/Dockerfile`.
2. Set `<container_dir>` to `containers/<name>` (directory containing the Dockerfile).
3. Set `<image_name>` to `<name>` (basename of the container directory).

## Prep (from repo root)

**If any command fails, stop and alert the human** — do not run docker builds
until prep succeeds.

```bash
cd <repo-root>/<container_dir>

# Only when pre-build.sh exists and is executable:
./pre-build.sh
```

If `pre-build.sh` is missing or not executable, skip prep — build directly from
the container directory.

## Platforms

**Local smoke builds** — use the laptop's native platform:

```bash
NATIVE_PLATFORM="linux/$(uname -m)"
[ "$(uname -m)" = "aarch64" ] && NATIVE_PLATFORM="linux/arm64"
[ "$(uname -m)" = "x86_64" ] && NATIVE_PLATFORM="linux/amd64"
```

**CI parity** — read `platforms.txt` in `<container_dir>` when present. Each
line is one platform (e.g. `linux/amd64`). Join with commas for multi-arch CI
builds. During local WizOS verification, build **native platform only**; note
in the summary when full `platforms.txt` coverage was deferred to CI.

```bash
PLATFORMS="linux/amd64,linux/arm64"
if [ -f "<repo-root>/<container_dir>/platforms.txt" ]; then
  PLATFORMS=$(paste -sd, "<repo-root>/<container_dir>/platforms.txt")
fi
```

`platforms.txt` also informs Dockerfile conversion — single-arch vs multi-arch
affects `TARGETARCH` strategy in the [section 8](../conversion-rules.md#8-build-arguments-and-architecture).

## build.properties

When `build.properties` exists in `<container_dir>`, pass each `key=value` line
as a `--build-arg` (same as platform-configs `build-images.yaml`):

```bash
BUILD_ARGS=()
if [ -f "<repo-root>/<container_dir>/build.properties" ]; then
  while IFS='=' read -r key value || [ -n "$key" ]; do
    key=$(echo "$key" | awk '{$1=$1;print}')
    value=$(echo "$value" | awk '{$1=$1;print}')
    [ -z "$key" ] && continue
    BUILD_ARGS+=(--build-arg "${key}=${value}")
  done < "<repo-root>/<container_dir>/build.properties"
fi
```

## Docker build paths

Substitute `<repo-root>`, `<container_dir>`, and `<image_name>`:

| Variable            | Value                                    |
| ------------------- | ---------------------------------------- |
| Build context       | `<repo-root>/<container_dir>`            |
| Dockerfile `-f`     | `<repo-root>/<container_dir>/Dockerfile` |
| Converted image tag | `<image_name>:wizos-test`                |
| Source image tag    | `<image_name>:source-test`               |

## Docker build commands

After section 0.1 auth and WizOS secrets ([section 3](../conversion-rules.md#3-wizos-build-secrets-and-apk-auth)):

**Converted image (WizOS):**

```bash
aws ecr get-login-password --region us-east-1 \
  | docker login --username AWS --password-stdin \
    632898149584.dkr.ecr.us-east-1.amazonaws.com

DOCKER_BUILDKIT=1 docker build \
  --platform "$NATIVE_PLATFORM" \
  "${BUILD_ARGS[@]}" \
  --secret id=WIZOS_CLIENT_ID,env=WIZOS_CLIENT_ID \
  --secret id=WIZOS_CLIENT_SECRET,env=WIZOS_CLIENT_SECRET \
  -t "<image_name>:wizos-test" \
  "<repo-root>/<container_dir>"
```

**Source image (Tier B reference)** — use the pre-conversion Dockerfile in the
same context; omit WizOS secrets when the source Dockerfile does not use
`apk-auth`:

```bash
docker build \
  --platform "$NATIVE_PLATFORM" \
  "${BUILD_ARGS[@]}" \
  -t "<image_name>:source-test" \
  "<repo-root>/<container_dir>"
```

## Example — kaniko-warmer

**Applies because:** Dockerfile at `containers/kaniko-warmer/Dockerfile` in
platform-configs.

**Prep:** run `./pre-build.sh` in `containers/kaniko-warmer` when executable;
otherwise none.

**Paths:**

- Context: `~/faire/platform-configs/containers/kaniko-warmer`
- `-f`: `~/faire/platform-configs/containers/kaniko-warmer/Dockerfile`
- Tags: `kaniko-warmer:wizos-test`, `kaniko-warmer:source-test`
