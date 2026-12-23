# Frontend agent runner docker build profile

## When this applies

Use this profile when **all** of the following are true:

- Consuming repo is the **Faire frontend monorepo** (`Faire/frontend`)
- Dockerfile path is exactly `.agents/runner/Dockerfile`
- The image builds **directly** with `docker build` from the `.agents/runner`
  directory, with build args from `.agents/runner/build.properties`

**Do not use** this profile for:

- **frontend-nextjs** — Next.js apps whose `project.json` has a
  `build-docker-context` target with `@faire/docker-context-nextjs:build`. Those
  need Nx/yarn prep and a generated `docker-context/` directory. The agent
  runner has neither.
- **platform-configs-container** — `containers/<name>/Dockerfile` in
  platform-configs. That includes the older `warp-runner-frontend` source image
  the runner was copied from.

This profile was written against frontend commit
`17469af8e2760a227c749e86bf2581d643d7ac65`. If the runner is not at
`.agents/runner` in the source or converted ref (for example, an older ref with
`agents/runner`), stop and ask the human.

## Resolve profile args (Phase 1)

Given `<repo-root>` (frontend checkout with the conversion branch):

1. Set `<image_name>` to `frontend-agent-runner`.
2. Set `<converted_context>` to `<repo-root>/.agents/runner`.
3. Set `<source_ref>` to the pre-conversion commit (usually the merge base of the
   conversion branch and `origin/main`). Record it in the conversion plan.
4. Set `<source_context>` to `/tmp/frontend-agent-runner-source/.agents/runner`.
   This is a detached worktree of `<source_ref>`, so the source build uses the
   pre-conversion Dockerfile **and** its own `build.properties`.

## Source facts to carry into the plan

Read these from the source `Dockerfile` and `README.md`. Do not decide the
conversion here — the parent skill's plan and human confirmation still apply.

- Base: `public.ecr.aws/docker/library/ubuntu:${UBUNTU_VERSION}@${UBUNTU_DIGEST}`,
  pinned by `UBUNTU_VERSION` and `UBUNTU_DIGEST` in `build.properties`.
- Runtime user: `USER ubuntu` — the Ubuntu base's own account, uid/gid **1000**,
  in the `sudo` group with passwordless sudo. The Dockerfile does not create it,
  so a WizOS base has no such user (conversion rules section 4.3).
- Shells: `SHELL ["/bin/bash", "-o", "pipefail", "-c"]` and
  `CMD ["/bin/bash", "-l"]`. Bash is required (conversion rules section 4.2).
- No `ENTRYPOINT`, no `EXPOSE`, no `PORT`, and **no health endpoint**.
- amd64 only: the Dockerfile rejects other `TARGETARCH` values and other base
  architectures.
- The runtime Dockerfile has no test stage. Do not pass `--target`.

## Prep (from repo root)

There is **no** Nx, yarn, or application build prep. Prep only checks the host
and the build inputs. **If any command fails, stop and alert the human** — do not
run docker builds until prep succeeds.

### 1. Native amd64 host

The runner supports only `linux/amd64`. Local verification must run on a native
amd64 Docker host:

```bash
DOCKER_ARCH="$(docker version --format '{{.Server.Arch}}')"
if [ "$DOCKER_ARCH" = "amd64" ]; then
  NATIVE_PLATFORM="linux/amd64"
else
  echo "Docker server arch is ${DOCKER_ARCH}; frontend-agent-runner supports only linux/amd64." >&2
  echo "Stop: ask the human for an amd64 Docker host." >&2
  false
fi
```

On an arm64 host (for example Apple silicon), **stop**. Do not build for
`linux/arm64`, and do not fall back to QEMU emulation of amd64 unless the human
explicitly approves it. If the human approves emulation, record that in the
validation report (section 9, Platform / QEMU failures).

### 2. Source context worktree

```bash
git -C <repo-root> worktree add --detach /tmp/frontend-agent-runner-source <source_ref>
SOURCE_CONTEXT=/tmp/frontend-agent-runner-source/.agents/runner
CONVERTED_CONTEXT=<repo-root>/.agents/runner
test -f "$SOURCE_CONTEXT/Dockerfile" && test -f "$SOURCE_CONTEXT/build.properties"
test -f "$CONVERTED_CONTEXT/Dockerfile" && test -f "$CONVERTED_CONTEXT/build.properties"
```

### 3. Read build args safely from each context

Each context uses **its own** `build.properties`: the source keeps the Ubuntu
pins; the converted context carries the WizOS base pin agreed in the plan. This
reader passes each line as one `--build-arg`. It fails on a malformed line, a
`*_DIGEST` value that is not a `sha256:` digest, a `WIZOS_*` key, or a Dockerfile
`ARG` without a default that has no value:

```bash
read_build_args() { # usage: read_build_args <context-dir>; sets BUILD_ARGS
  local dir="$1" line key value arg
  BUILD_ARGS=()
  while IFS= read -r line || [ -n "$line" ]; do
    line="${line%$'\r'}"
    case "$line" in '' | '#'*) continue ;; esac
    if ! [[ $line =~ ^([A-Z][A-Z0-9_]*)=([^[:space:]]+)$ ]]; then
      echo "Malformed line in $dir/build.properties: $line" >&2
      return 1
    fi
    key="${BASH_REMATCH[1]}"
    value="${BASH_REMATCH[2]}"
    case "$key" in WIZOS_*)
      echo "$key must not be in build.properties; pass WizOS credentials with --secret" >&2
      return 1
      ;;
    esac
    if [[ $key == *_DIGEST ]] && ! [[ $value =~ ^sha256:[0-9a-f]{64}$ ]]; then
      echo "$key is not a sha256 digest pin: $value" >&2
      return 1
    fi
    BUILD_ARGS+=(--build-arg "${key}=${value}")
  done <"$dir/build.properties"
  for arg in $(sed -nE 's/^[[:space:]]*ARG[[:space:]]+([A-Za-z_][A-Za-z0-9_]*)[[:space:]]*$/\1/p' "$dir/Dockerfile"); do
    if ! grep -qE "^${arg}=" "$dir/build.properties"; then
      echo "ARG $arg has no default and no value in $dir/build.properties" >&2
      return 1
    fi
  done
}

read_build_args "$SOURCE_CONTEXT" && SOURCE_BUILD_ARGS=("${BUILD_ARGS[@]}")
read_build_args "$CONVERTED_CONTEXT" && CONVERTED_BUILD_ARGS=("${BUILD_ARGS[@]}")
```

Copy the exact base pins into the plan and the validation report, for example:

```bash
grep -E '^[A-Z0-9_]*(VERSION|DIGEST|TAG)=' "$SOURCE_CONTEXT/build.properties"
grep -E '^[A-Z0-9_]*(VERSION|DIGEST|TAG)=' "$CONVERTED_CONTEXT/build.properties"
grep -E '^FROM ' "$SOURCE_CONTEXT/Dockerfile" "$CONVERTED_CONTEXT/Dockerfile"
```

Never select or guess a WizOS tag here; it comes from the confirmed plan
(conversion rules section 2).

## Docker build paths

| Variable                  | Value                                   |
| ------------------------- | --------------------------------------- |
| Source build context      | `$SOURCE_CONTEXT`                       |
| Source Dockerfile `-f`    | `$SOURCE_CONTEXT/Dockerfile`            |
| Converted build context   | `<repo-root>/.agents/runner`            |
| Converted Dockerfile `-f` | `<repo-root>/.agents/runner/Dockerfile` |
| Source image tag          | `frontend-agent-runner:source-test`     |
| Converted image tag       | `frontend-agent-runner:wizos-test`      |
| Platform                  | `linux/amd64` only                      |
| Runtime port / health     | none                                    |

## Docker build commands

After section 0.1 auth and WizOS secrets
([section 3](../conversion-rules.md#3-wizos-build-secrets-and-apk-auth)). Export
`WIZOS_CLIENT_ID` and `WIZOS_CLIENT_SECRET` from SSM as section 3 shows. Pass
them **only** with `--secret`; never as `--build-arg`, in `build.properties`, or
in logs.

**Converted image (WizOS):**

```bash
aws ecr get-login-password --region us-east-1 \
  | docker login --username AWS --password-stdin \
    632898149584.dkr.ecr.us-east-1.amazonaws.com

DOCKER_BUILDKIT=1 docker build \
  --platform "$NATIVE_PLATFORM" \
  "${CONVERTED_BUILD_ARGS[@]}" \
  --secret id=WIZOS_CLIENT_ID,env=WIZOS_CLIENT_ID \
  --secret id=WIZOS_CLIENT_SECRET,env=WIZOS_CLIENT_SECRET \
  -f "$CONVERTED_CONTEXT/Dockerfile" \
  -t frontend-agent-runner:wizos-test \
  "$CONVERTED_CONTEXT"
```

**Source image (Tier B reference)** — the pre-conversion Dockerfile does not use
`apk-auth`, so omit the secrets:

```bash
DOCKER_BUILDKIT=1 docker build \
  --platform "$NATIVE_PLATFORM" \
  "${SOURCE_BUILD_ARGS[@]}" \
  -f "$SOURCE_CONTEXT/Dockerfile" \
  -t frontend-agent-runner:source-test \
  "$SOURCE_CONTEXT"
```

## Verification notes

Follow [local-build-verification.md](../local-build-verification.md) sections
9.4 to 9.7, with these profile values:

- **Tier A+** — the user is `ubuntu`. Both images must report `uid=1000` and
  `gid=1000`:

  ```bash
  docker run --rm --entrypoint /bin/sh frontend-agent-runner:source-test -c 'id ubuntu'
  docker run --rm --entrypoint /bin/sh frontend-agent-runner:wizos-test -c 'id ubuntu'
  ```

- **Bash** — confirm Bash runs on both images:

  ```bash
  docker run --rm --entrypoint /bin/bash frontend-agent-runner:source-test -c 'echo "$BASH_VERSION"'
  docker run --rm --entrypoint /bin/bash frontend-agent-runner:wizos-test -c 'echo "$BASH_VERSION"'
  ```

- **Tier B log capture** — run `capture-runtime-logs.sh` on both images with no
  `--port` and no `--env`. The default `CMD` is `/bin/bash -l`, and the script
  runs without a TTY, so the shell normally exits soon after start. Compare the
  two results for equivalence (section 9.5).
- **Health probe** — skip. The runner has no health endpoint.

Local verification does not change CI. CI keeps its own build flow.

## Example

**Applies because:** `Faire/frontend` at `.agents/runner/Dockerfile`, built
directly from `.agents/runner` with `build.properties` args; no
`docker-context-nextjs` target.

**Prep:** native amd64 check, source worktree, and `read_build_args` for both
contexts. No yarn or Nx commands.

**Paths:**

- Source context: `/tmp/frontend-agent-runner-source/.agents/runner`
- Converted context: `~/faire/frontend/.agents/runner`
- `-f`: `<context>/Dockerfile`
- Tags: `frontend-agent-runner:source-test`, `frontend-agent-runner:wizos-test`
