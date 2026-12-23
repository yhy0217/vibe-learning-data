# Developer Handbook

This directory contains Faire's developer handbook—a practical guide for engineers.

## Philosophy

The handbook is **task-oriented, not exhaustive**. Content should be rooted in what
engineers need to do: build features, debug issues, ship code. It's not a reference
manual—it's a guide that helps engineers make good decisions quickly.

**Key principles:**

- **Start with the task** - Headlines should reflect what engineers are trying to do
  (e.g., "Choosing the Right Pattern", "Implementing an API")
- **Be prescriptive** - Don't just explain options; recommend the right choice for
  common cases
- **Link, don't duplicate** - Reference existing docs (the backend repo's styleguide/, architecture docs,
  README files) rather than copying content
- **Include enough to be useful** - Not just a link farm; provide enough context that
  engineers can act without clicking away

## What Belongs Here vs Elsewhere

| Content Type                    | Where It Goes                                                                          |
| ------------------------------- | -------------------------------------------------------------------------------------- |
| How to accomplish a task        | **Handbook** (this directory)                                                          |
| Code style rules                | [`Faire/backend` `styleguide/`](https://github.com/Faire/backend/tree/main/styleguide) |
| Architecture/design of a system | `**/architecture/` directories                                                         |
| Project-specific setup          | Project `README.md`                                                                    |
| Detailed API reference          | Code comments, generated docs                                                          |

## Linking Guidelines

**Code references should be links, not just names.** When mentioning a file, class, or
function, link directly to it rather than just stating the path.

For code **in this repository**, use relative paths so links work both locally and on GitHub:

- Good: `See [verify.py](../skill-testing/verify.py)`
- Avoid: `See skill-testing/verify.py` (not a link)
- Avoid: `See [verify.py](https://github.com/Faire/shared-eng/blob/main/skill-testing/verify.py)` (absolute URL breaks local)

For code in **other repositories** (for example `Faire/backend`), use absolute GitHub links:

- Good: `See [TokenCharGenerator.kt](https://github.com/Faire/backend/blob/main/core/core-ids/src/main/kotlin/com/faire/common/TokenCharGenerator.kt)`
- Avoid: `See ../../core/core-ids/.../TokenCharGenerator.kt` (relative paths only work inside the backend repo)

**For third-party dependencies, link to external documentation** rather than source code,
unless a specific implementation detail is being discussed.

- Good: `See [Misk WebActions](https://cashapp.github.io/misk/actions/#web-actions)`
- Avoid: Links to Misk source code on GitHub (unless discussing internals)

## Content Structure

Handbook chapters typically include:

- **Navigation header** linking to related chapters
- **Quick decision guidance** (decision trees, "which pattern to use")
- **Practical examples** with real code
- **Further Reading** section linking to detailed references

See existing chapters like [api.md](./api.md) and [api-server.md](./api-server.md) for examples.

## Tone

- Direct and practical
- Second person ("you") addressing the engineer
- Opinionated—recommend the right path, not all possible paths
- Use callouts (`> [!TIP]`, `> [!NOTE]`, `> [!WARNING]`) for important guidance
