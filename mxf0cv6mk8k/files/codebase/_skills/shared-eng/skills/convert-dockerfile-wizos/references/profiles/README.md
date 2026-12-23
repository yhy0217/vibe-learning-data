# Docker build profiles

Profiles are **reference docs** under `references/profiles/` for repo-specific local
docker prep and build layout. Each profile documents:

1. **When it applies** — read the preamble and match against the consuming repo
2. **Prep commands** — run directly (no wrapper scripts)
3. **Build paths** — context, Dockerfile `-f`, and local image tags

**No colocated manifest files.** The parent `convert-dockerfile-wizos` skill
selects a profile in Phase 1, confirms the choice in the conversion plan, and
runs the profile's prep commands before local docker builds.

## Available profiles

| Profile                    | Path                                                           | Applies when                                                                                                      |
| -------------------------- | -------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------- |
| frontend-agent-runner      | [frontend-agent-runner.md](frontend-agent-runner.md)           | Faire frontend monorepo; standalone `.agents/runner/Dockerfile` built directly from `.agents/runner` (no Nx prep) |
| frontend-nextjs            | [frontend-nextjs.md](frontend-nextjs.md)                       | Faire frontend monorepo; `@faire/docker-context-nextjs:build` in `project.json`                                   |
| it-eng-golang-service      | [it-eng-golang-service.md](it-eng-golang-service.md)           | it-eng-golang; `services/<name>/Dockerfile` where `go.mod` depends on `github.com/Faire/`                         |
| it-eng-python-project      | [it-eng-python-project.md](it-eng-python-project.md)           | it-eng-python; `projects/<name>/Dockerfile` where `requirements.txt` uses `git+https` to `it-eng-python`          |
| platform-configs-container | [platform-configs-container.md](platform-configs-container.md) | platform-configs; `containers/<name>/Dockerfile`                                                                  |

## Adding a profile

1. Add `references/profiles/<name>.md` with applicability preamble, prep
   commands, path formulas, and an example.
2. Register the profile in the table above.
3. Add a discovery row to section 9.0 in [local-build-verification.md](../local-build-verification.md).
4. Document prep failure behavior: stop and alert the human before docker builds.
