# Local validation output template

**Read this file before reporting conversion results to the human or PR.**
Copy the structure below with real commands and outputs.

When you report local validation results to the human — in chat, the conversion
summary, or a PR description — **always include the exact commands you ran**,
with real values substituted for placeholders (`<name>:wizos-test` →
`goose:wizos-test`, `$CONTAINER_DIR` → the actual path, etc.).

Do **not** summarize validation as "Tier A passed" or "logs were equivalent"
without the commands. The human must be able to copy-paste and reproduce every
step.

**Mandatory for every conversion summary:** when both images were built, include
**separate command blocks** for Tier A and Tier B on the **source (before)** and
**converted (after)** images. Label them explicitly (`source` / `converted`, or
`before` / `after`). If a tier was skipped for one image, say so and give the
reason — do not omit the heading.

After builds, record image **content size** (4th column of `docker image ls`,
labeled `SIZE`). Run **once per tag** — `docker image ls` accepts only one
`repository:tag` filter at a time (other local images may share the repository
name):

```bash
docker image ls <name>:source-test | awk 'NR>1 {print $4}'
docker image ls <name>:wizos-test | awk 'NR>1 {print $4}'
```

`NR>1` skips the header row. Include both commands and their output in the
summary.

Include a **Local validation** section with this structure:

```markdown
### Local validation

**Context:** <full docker context from profile prep | stub — explain what was missing>

#### Image sizes

\`\`\`bash
docker image ls <name>:source-test | awk 'NR>1 {print $4}'
docker image ls <name>:wizos-test | awk 'NR>1 {print $4}'
\`\`\`

\`\`\`text
source-test: <awk output>
wizos-test: <awk output>
\`\`\`

#### Build context prep

\`\`\`bash
<exact prep commands from the selected profile reference, with resolved args>
\`\`\`
Result: <pass | fail — if fail, stopped before any docker build | skipped — no profile>

#### Build paths

<resolved context, -f path, and image tags from the profile reference>

#### Build — converted image (after)

\`\`\`bash
<exact docker build command from the selected profile reference>
\`\`\`

#### Build — source image (before, Tier B reference)

\`\`\`bash
<exact command from profile reference, or "not run — reason">
\`\`\`

#### Tier A — build sanity (converted / after)

\`\`\`bash
<exact docker run --entrypoint /bin/sh … on converted image tag>
\`\`\`
Result: <pass | fail>

#### Tier A — build sanity (source / before)

\`\`\`bash
<exact docker run --entrypoint /bin/sh … on source image tag, or "not run — reason">
\`\`\`
Result: <pass | fail | not run>

#### Tier A+ — UID/GID parity (when `USER` is set)

\`\`\`bash
docker run --rm --entrypoint /bin/sh <name>:source-test -c 'id <username>'
docker run --rm --entrypoint /bin/sh <name>:wizos-test -c 'id <username>'
\`\`\`

\`\`\`text
source: <id output>
converted: <id output>
\`\`\`

Result: <pass | fail | not run — source had no USER>

#### Static entrypoint check (converted)

\`\`\`bash
<exact docker inspect and docker run test -e … commands>
\`\`\`
Result: <pass | fail | skipped — ENTRYPOINT empty>

#### Tier B — runtime logs (source / before)

\`\`\`bash
SKILL_ROOT="<directory-containing-SKILL.md>"
CAPTURE_RUNTIME_LOGS="${SKILL_ROOT}/scripts/capture-runtime-logs.sh"

<exact "$CAPTURE_RUNTIME_LOGS" … invocation for source image>
\`\`\`

Raw docker (from script stderr or `wizos-smoke-docker-run=` in the log file):

\`\`\`bash
<exact docker run --rm -it … line printed by the script>
\`\`\`

Result: <running | exited | not run>

#### Tier B — runtime logs (converted / after)

\`\`\`bash
SKILL_ROOT="<directory-containing-SKILL.md>"
CAPTURE_RUNTIME_LOGS="${SKILL_ROOT}/scripts/capture-runtime-logs.sh"

<exact "$CAPTURE_RUNTIME_LOGS" … invocation for converted image>
\`\`\`

Raw docker (from script stderr or `wizos-smoke-docker-run=` in the log file):

\`\`\`bash
<exact docker run --rm -it … line printed by the script>
\`\`\`

Result: <running | exited | not run>

#### Tier B — comparison

Result: <equivalent failure | equivalent success | regression | ambiguous>
Log excerpts: <key matching or diverging lines from both outputs>

#### Tier B — health probe (if run)

\`\`\`bash
<exact curl command with resolved host port and path — repeat for source and converted when both ran>
\`\`\`
Result: <pass | fail | skipped — reason>

#### Not run locally

- <e.g. full `platforms.txt` multi-arch build — deferred to CI>

### PR local testing proof

Copy this block into the PR description (paste-ready proof of local validation).

#### Image sizes

| Image                | Content size                     |
| -------------------- | -------------------------------- |
| `<name>:source-test` | <`awk 'NR>1 {print $4}'` output> |
| `<name>:wizos-test`  | <`awk 'NR>1 {print $4}'` output> |

#### Tier A — build sanity

| Image                           | Docker command                                                          | Result                    |
| ------------------------------- | ----------------------------------------------------------------------- | ------------------------- |
| Source (`<name>:source-test`)   | `docker run --rm --entrypoint /bin/sh "<name>:source-test" -c 'exit 0'` | <pass \| fail \| not run> |
| Converted (`<name>:wizos-test`) | `docker run --rm --entrypoint /bin/sh "<name>:wizos-test" -c 'exit 0'`  | <pass \| fail \| not run> |

#### Tier A+ — UID/GID parity (when `USER` is set)

| Image                           | Docker command                                                                 | Result                    |
| ------------------------------- | ------------------------------------------------------------------------------ | ------------------------- |
| Source (`<name>:source-test`)   | `docker run --rm --entrypoint /bin/sh "<name>:source-test" -c 'id <username>'` | <pass \| fail \| not run> |
| Converted (`<name>:wizos-test`) | `docker run --rm --entrypoint /bin/sh "<name>:wizos-test" -c 'id <username>'`  | <pass \| fail \| not run> |

**UID/GID match:** <yes \| no — source uid/gid vs converted uid/gid>

#### Tier B — runtime comparison

**Verdict:** <equivalent failure \| equivalent success \| regression \| ambiguous>

| Image                           | Docker command                                                                      | Running         | Exit code |
| ------------------------------- | ----------------------------------------------------------------------------------- | --------------- | --------- |
| Source (`<name>:source-test`)   | `<exact docker run --rm -it … from capture-runtime-logs stderr or log file footer>` | <true \| false> | <code>    |
| Converted (`<name>:wizos-test`) | `<exact docker run --rm -it … from capture-runtime-logs stderr or log file footer>` | <true \| false> | <code>    |

#### Captured runtime logs

| Image                           | Log file                            |
| ------------------------------- | ----------------------------------- |
| Source (`<name>:source-test`)   | `/tmp/<name>-source-runtime.log`    |
| Converted (`<name>:wizos-test`) | `/tmp/<name>-converted-runtime.log` |

##### Source (before)

\`\`\`text
<paste full /tmp/<name>-source-runtime.log contents, including metadata footer>
\`\`\`

##### Converted (after)

\`\`\`text
<paste full /tmp/<name>-converted-runtime.log contents, including metadata footer>
\`\`\`
```

Also include prerequisite commands when you ran them (ECR login, WizOS secret
export, `aws ecr get-login-password`) so the full session is reproducible.

If a command failed, include the **failed command** and the relevant stderr —
not only the fix you applied afterward.
