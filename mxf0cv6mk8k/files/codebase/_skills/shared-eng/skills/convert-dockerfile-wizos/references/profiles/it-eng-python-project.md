# it-eng-python project docker build profile

## When this applies

Use this profile when **all** of the following are true:

- Consuming repo is **it-eng-python** (`github.com/Faire/it-eng-python`)
- Dockerfile path is `projects/<name>/Dockerfile`
- `requirements.txt` in the same directory (or a `pip install` line in the
  Dockerfile) references `github.com/Faire/it-eng-python` via
  `git+https://github.com/...` (private `libs` install)

**Examples:** `projects/watchdog/Dockerfile` (depends on
`libs[datadog,mist] @ git+https://github.com/faire/it-eng-python`).

## Resolve profile args (Phase 1)

Given `<repo-root>` and `<path-to-Dockerfile>`:

1. Confirm the path is under `<repo-root>/projects/<name>/Dockerfile`.
2. Set `<project_dir>` to `projects/<name>` (directory containing the Dockerfile).
3. Set `<project_name>` to `<name>` (basename of the project directory).
4. Confirm `<repo-root>/<project_dir>/requirements.txt` or the Dockerfile
   references `github.com/Faire/it-eng-python` or `github.com/faire/it-eng-python`.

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
if ! gh repo view Faire/it-eng-python --json name -q .name &>/dev/null; then
  gh auth refresh -h github.com -s repo   # authorize Faire org SSO in browser
fi
export GITHUB_TOKEN="$(gh auth token)"
gh repo view Faire/it-eng-python       # hard stop if SSO or repo access is still missing
```

Do not commit or log `WIZOS_*` or `GITHUB_TOKEN` values.

**Prep failure signals:**

| Symptom                                              | Likely fix                                                                                                  |
| ---------------------------------------------------- | ----------------------------------------------------------------------------------------------------------- |
| AWS `Unable to locate credentials` / expired session | `aws sso login --profile root-corp-it-infra-dev-admin` (or `root-corp-it-infra-prod-admin`) and re-run prep |
| `gh auth status` shows Faire SSO not authorized      | `gh auth refresh -h github.com -s repo`                                                                     |
| `pip install` → `401 Unauthorized`                   | Re-run `gh auth refresh` and confirm Faire SSO                                                              |
| `secret GITHUB_TOKEN: not found`                     | Re-export `GITHUB_TOKEN` from `gh auth token`                                                               |

## Platform

Use the laptop's **native** platform for local builds:

```bash
NATIVE_PLATFORM="linux/$(uname -m)"
[ "$(uname -m)" = "aarch64" ] && NATIVE_PLATFORM="linux/arm64"
[ "$(uname -m)" = "x86_64" ] && NATIVE_PLATFORM="linux/amd64"
```

## Docker build paths

Substitute `<repo-root>`, `<project_dir>`, and `<project_name>`:

| Variable            | Value                                  |
| ------------------- | -------------------------------------- |
| Build context       | `<repo-root>/<project_dir>`            |
| Dockerfile `-f`     | `<repo-root>/<project_dir>/Dockerfile` |
| Converted image tag | `<project_name>:wizos-test`            |
| Source image tag    | `<project_name>:source-test`           |

## Docker build commands

After the [prep block](#prep-from-repo-root):

**Converted image (WizOS):**

```bash
DOCKER_BUILDKIT=1 docker build \
  --platform "$NATIVE_PLATFORM" \
  --secret id=GITHUB_TOKEN,env=GITHUB_TOKEN \
  --secret id=WIZOS_CLIENT_ID,env=WIZOS_CLIENT_ID \
  --secret id=WIZOS_CLIENT_SECRET,env=WIZOS_CLIENT_SECRET \
  -f "<repo-root>/<project_dir>/Dockerfile" \
  -t "<project_name>:wizos-test" \
  "<repo-root>/<project_dir>"
```

**Source image (Tier B reference)** — same context and secrets:

```bash
DOCKER_BUILDKIT=1 docker build \
  --platform "$NATIVE_PLATFORM" \
  --secret id=GITHUB_TOKEN,env=GITHUB_TOKEN \
  --secret id=WIZOS_CLIENT_ID,env=WIZOS_CLIENT_ID \
  --secret id=WIZOS_CLIENT_SECRET,env=WIZOS_CLIENT_SECRET \
  -f "<repo-root>/<project_dir>/Dockerfile" \
  -t "<project_name>:source-test" \
  "<repo-root>/<project_dir>"
```

Tier B runtime verification follows the parent skill
[local-build-verification.md](../local-build-verification.md) — no profile-specific
overrides.

## Example — watchdog

**Applies because:** `projects/watchdog/Dockerfile`; `requirements.txt` installs
`libs` from `git+https://github.com/faire/it-eng-python`.

**Resolved args:** `<project_dir>` = `projects/watchdog`, `<project_name>` =
`watchdog`.

**Prep:** run the [prep block](#prep-from-repo-root) with `<repo-root>` =
`~/faire/it-eng-python` and `<project_dir>` = `projects/watchdog`.

**Build:**

```bash
DOCKER_BUILDKIT=1 docker build \
  --platform "$NATIVE_PLATFORM" \
  --secret id=GITHUB_TOKEN,env=GITHUB_TOKEN \
  --secret id=WIZOS_CLIENT_ID,env=WIZOS_CLIENT_ID \
  --secret id=WIZOS_CLIENT_SECRET,env=WIZOS_CLIENT_SECRET \
  -f ~/faire/it-eng-python/projects/watchdog/Dockerfile \
  -t watchdog:wizos-test \
  ~/faire/it-eng-python/projects/watchdog
```

**Paths:** context and `-f` = `~/faire/it-eng-python/projects/watchdog`; tags
`watchdog:wizos-test`, `watchdog:source-test`.
