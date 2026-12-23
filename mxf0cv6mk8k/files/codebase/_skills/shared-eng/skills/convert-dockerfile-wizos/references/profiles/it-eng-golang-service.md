# it-eng-golang service docker build profile

## When this applies

Use this profile when **all** of the following are true:

- Consuming repo is **it-eng-golang** (`github.com/Faire/it-eng-golang`)
- Dockerfile path is `services/<name>/Dockerfile`
- `go.mod` in the same directory as the Dockerfile declares a dependency on
  `github.com/Faire/` (private Faire modules)

**Examples:** `services/opal-floqast-connector/Dockerfile` (depends on
`github.com/Faire/it-eng-golang/opal-sdk`).

## Resolve profile args (Phase 1)

Given `<repo-root>` and `<path-to-Dockerfile>`:

1. Confirm the path is under `<repo-root>/services/<name>/Dockerfile`.
2. Set `<service_dir>` to `services/<name>` (directory containing the Dockerfile).
3. Set `<service_name>` to `<name>` (basename of the service directory).
4. Confirm `<repo-root>/<service_dir>/go.mod` contains `github.com/Faire/`.
5. Set `<binary_name>` from the Dockerfile `go build -o <binary_name>` line when
   present; otherwise default to `<service_name>`.

## Prep (from repo root)

**If any command fails, stop and alert the human** — do not run docker builds
until prep succeeds.

Run this block once before local docker builds. WizOS secret sourcing follows
[conversion-rules section 3](../conversion-rules.md#3-wizos-build-secrets-and-apk-auth).

```bash
cd <repo-root>

# AWS — IT infra admin profile with cross-account read to Production ECR (wiz/*)
# Use root-corp-it-infra-dev-admin for local dev; root-corp-it-infra-prod-admin when needed
export AWS_PROFILE="${AWS_PROFILE:-root-corp-it-infra-dev-admin}"

aws sts get-caller-identity --query Account --output text

aws ecr get-login-password --region us-east-1 \
  | docker login --username AWS --password-stdin \
    632898149584.dkr.ecr.us-east-1.amazonaws.com

export WIZOS_CLIENT_ID="$(
  aws ssm get-parameter --name /external/WIZOS_CLIENT_ID \
    --with-decryption --query Parameter.Value --output text
)"
export WIZOS_CLIENT_SECRET="$(
  aws ssm get-parameter --name /external/WIZOS_CLIENT_SECRET \
    --with-decryption --query Parameter.Value --output text
)"

# GitHub — gh OAuth token; authorize Faire org SSO when repo access fails
gh auth status -h github.com
if ! gh repo view Faire/it-eng-golang --json name -q .name &>/dev/null; then
  gh auth refresh -h github.com -s repo   # authorize Faire org SSO in browser
fi
export GITHUB_TOKEN="$(gh auth token)"
gh repo view Faire/it-eng-golang       # hard stop if SSO or repo access is still missing
```

Do not commit or log `WIZOS_*` or `GITHUB_TOKEN` values.

**Prep failure signals:**

| Symptom                                              | Likely fix                                                                                                  |
| ---------------------------------------------------- | ----------------------------------------------------------------------------------------------------------- |
| AWS `Unable to locate credentials` / expired session | `aws sso login --profile root-corp-it-infra-dev-admin` (or `root-corp-it-infra-prod-admin`) and re-run prep |
| `gh auth status` shows Faire SSO not authorized      | `gh auth refresh -h github.com -s repo` and authorize **Faire** in the browser                              |
| `go mod download` → `401 Unauthorized`               | Re-run `gh auth refresh` and confirm Faire SSO                                                              |
| `go mod download` → `Repository not found`           | Confirm read access to `Faire/it-eng-golang`                                                                |
| `secret GITHUB_TOKEN: not found`                     | Re-export `GITHUB_TOKEN` from `gh auth token`                                                               |

## Platform

Use the laptop's **native** platform for local builds:

```bash
NATIVE_PLATFORM="linux/$(uname -m)"
[ "$(uname -m)" = "aarch64" ] && NATIVE_PLATFORM="linux/arm64"
[ "$(uname -m)" = "x86_64" ] && NATIVE_PLATFORM="linux/amd64"
```

Most it-eng-golang service Dockerfiles set `GOARCH=amd64` in the build stage.
Local verification on Apple Silicon still builds the build stage via
`BUILDPLATFORM` but emits a `linux/amd64` binary — use
`NATIVE_PLATFORM=linux/amd64` when the Dockerfile hardcodes `GOARCH=amd64`, or
note in the conversion summary when the emitted arch differs from the laptop.

## Docker build paths

Substitute `<repo-root>`, `<service_dir>`, `<service_name>`, and `<binary_name>`:

| Variable            | Value                                  |
| ------------------- | -------------------------------------- |
| Build context       | `<repo-root>/<service_dir>`            |
| Dockerfile `-f`     | `<repo-root>/<service_dir>/Dockerfile` |
| Converted image tag | `<service_name>:wizos-test`            |
| Source image tag    | `<service_name>:source-test`           |

## Docker build commands

After the [prep block](#prep-from-repo-root):

**Converted image (WizOS):**

```bash
DOCKER_BUILDKIT=1 docker build \
  --platform "$NATIVE_PLATFORM" \
  --secret id=GITHUB_TOKEN,env=GITHUB_TOKEN \
  --secret id=WIZOS_CLIENT_ID,env=WIZOS_CLIENT_ID \
  --secret id=WIZOS_CLIENT_SECRET,env=WIZOS_CLIENT_SECRET \
  -f "<repo-root>/<service_dir>/Dockerfile" \
  -t "<service_name>:wizos-test" \
  "<repo-root>/<service_dir>"
```

**Source image (Tier B reference)** — same secrets and context as the converted
build; use the pre-conversion Dockerfile:

```bash
DOCKER_BUILDKIT=1 docker build \
  --platform "$NATIVE_PLATFORM" \
  --secret id=GITHUB_TOKEN,env=GITHUB_TOKEN \
  --secret id=WIZOS_CLIENT_ID,env=WIZOS_CLIENT_ID \
  --secret id=WIZOS_CLIENT_SECRET,env=WIZOS_CLIENT_SECRET \
  -f "<repo-root>/<service_dir>/Dockerfile" \
  -t "<service_name>:source-test" \
  "<repo-root>/<service_dir>"
```

Tier B runtime verification follows the parent skill
[local-build-verification.md](../local-build-verification.md) — no profile-specific
overrides.

## Example — opal-floqast-connector

**Applies because:** `services/opal-floqast-connector/Dockerfile`; `go.mod` requires
`github.com/Faire/it-eng-golang/opal-sdk`.

**Resolved args:** `<service_dir>` = `services/opal-floqast-connector`,
`<service_name>` = `<binary_name>` = `opal-floqast-connector`.

**Prep:** run the [prep block](#prep-from-repo-root) with
`<repo-root>` = `~/faire/it-eng-golang`.

**Build:**

```bash
DOCKER_BUILDKIT=1 docker build \
  --platform "$NATIVE_PLATFORM" \
  --secret id=GITHUB_TOKEN,env=GITHUB_TOKEN \
  --secret id=WIZOS_CLIENT_ID,env=WIZOS_CLIENT_ID \
  --secret id=WIZOS_CLIENT_SECRET,env=WIZOS_CLIENT_SECRET \
  -f ~/faire/it-eng-golang/services/opal-floqast-connector/Dockerfile \
  -t opal-floqast-connector:wizos-test \
  ~/faire/it-eng-golang/services/opal-floqast-connector
```

**Paths:** context and `-f` =
`~/faire/it-eng-golang/services/opal-floqast-connector`; tags
`opal-floqast-connector:wizos-test`, `opal-floqast-connector:source-test`.
