# Faire Agent Testing

Validates faire **agentic workflow** profiles (schema and lint) and agent **package** manifests (`*.pkg.yaml`, etc.).

In **Faire/shared-eng** CI, legacy agents under `.agent-profiles/agents/` are checked by `validate-faire-agents.yml`; the package manifests under `packages_search_dir` and every agent YAML they reference are checked by `validate-agent-package.yml` (which runs `verify_package.py` then `verify.py`). Other repos can call both workflows via `workflow_call`.

`validate-agent-package.yml` searches one directory per invocation (`packages_search_dir`, default `faire-agentic-workflows`), so shared-eng's own `agent-packages/` manifests get a second, shared-eng-only job in that workflow. That job runs the same three passes as the first one: `verify_package.py`, then `list_package_agents.py`, then `verify.py` on every agent YAML those manifests reference. Those manifests span sibling repositories, so both manifest-reading passes take `--allow-missing-external-paths`: an absent package path outside the working directory is skipped, while a missing in-repo path, or a path that exists but is not a directory, still fails.

## Usage

```bash
# From repo root (e.g. shared-eng)
python faire-agent-testing/verify.py .agent-profiles/agents/*.yaml
python faire-agent-testing/verify.py agent.yaml --verifiers schema,lint

# Package manifests (paths resolved per manifest: `resolve_paths_from` + `--working-dir`)
python faire-agent-testing/verify_package.py agent-package.pkg.yaml --working-dir "$(pwd)" --verbose

# List agent YAML paths referenced by manifests (validates unless --skip-validate)
python faire-agent-testing/list_package_agents.py workflow.pkg.yaml --working-dir "$(pwd)" --json

# Manifests spanning sibling repos: skip absent packages outside --working-dir
# (same flag, same scope, on both tools)
python faire-agent-testing/list_package_agents.py agent-packages/analyze.pkg.yaml \
  --working-dir "$(pwd)" --json --allow-missing-external-paths
```

## Trunk integration

Use the public schema URL so validation stays up to date without a local schema file.

**Entrypoint:** `.trunk/scripts/trunk_schema_verify.py` (imports from faire-agent-testing).

Trunk is configured in `.trunk/trunk.yaml` to run this script on `**/.agent-profiles/agents/*.yaml`. Run from the repo root.
