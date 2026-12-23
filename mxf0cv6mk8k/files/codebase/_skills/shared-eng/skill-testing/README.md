# Skill Verification

Validates [Agent Skills](https://agentskills.io) against quality standards.

## Setup

```bash
./skill-testing/setup.sh
source .venv/bin/activate
```

## Usage

```bash
# Blocking checks (schema + lint) — free, no API key needed
python skill-testing/verify.py skills/my-skill/
```

## Verifiers

| Script                          | What It Does                                                      | Blocks PR? |
| ------------------------------- | ----------------------------------------------------------------- | ---------- |
| `verify.py`                     | Schema (valid SKILL.md format) + lint (content length, links)     | Yes        |
| Catalogue check                 | Name is unique across Faire's catalogued skills                   | Yes        |
| `find_duplicate_skill_names.py` | Lists catalogue skills that already share a duplicate name (JSON) | No         |

## Writing Good Skills

**Do**: Include examples, add Usage section, keep scope focused, keep critical info in the skill

**Don't**: Write agent workflows as skills, defer critical instructions to external links

> **Self-contained skills:** External docs (Notion, Google Docs) can change without triggering verification. Put critical instructions directly in the skill.

| Skill ✅             | Agent ❌                  |
| -------------------- | ------------------------- |
| "How to write tests" | "Write tests for all PRs" |
| Reusable knowledge   | Autonomous workflow       |

## CI for Other Repos

```yaml
jobs:
  verify:
    uses: Faire/shared-eng/.github/workflows/validate-skills.yml@main
    secrets: inherit
```

The reusable workflow uses the organization-provided `SNOWFLAKE_USER` and
`SNOWFLAKE_KEY_CONTENT` secrets to check names against the shared skill catalogue when
they are available; the uniqueness check is skipped if they are missing, if the
catalogue is unreachable, or if no skill was added or renamed.
`ANTHROPIC_API_KEY` remains optional and only enables the promptfoo evals.
