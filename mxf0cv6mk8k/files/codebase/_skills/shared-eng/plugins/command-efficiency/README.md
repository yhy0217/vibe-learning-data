# Command Efficiency (command-efficiency)

A home for skills and tooling that make running commands in Faire repos more efficient — avoiding wasted time, wasted context, and wasted CI cycles.

## What It Does

Holds skills that help agents execute command more efficiently.

The plugin is not tied to a specific stack — skills here can target frontend, backend, mobile, infra, or any other repo where commands are slow, noisy, or easy to misuse.

## Available Skills

### running-frontend-checks

How to run and iterate on frontend validation commands (`yarn nx test`, `yarn nx lint`, `yarn nx tsc`, `yarn nx affected`) efficiently — capture to `$TMPDIR/fe-check-*.log`, re-read rather than re-run, and scope tightly before widening.

See [skills/running-frontend-checks/SKILL.md](skills/running-frontend-checks/SKILL.md) for full documentation.

## Adding a new skill

Good candidates for this plugin are skills that teach agents to run **expensive, noisy, or easily-misused commands** more efficiently in any Faire repo. Examples that would fit:

- Backend service test/build loops (Gradle, Bazel)
- iOS/Android build and test invocations
- Long-running data pipeline or query commands
- Any command where naive "re-run to re-see output" wastes minutes per cycle

Skills that are just general coding conventions, language guidance, or domain workflows belong in a different plugin.

To add a skill, drop a new `skills/<skill-name>/SKILL.md` directory and bump the `version` in both `.claude-plugin/plugin.json` and `.cursor-plugin/plugin.json` (and the marketplace entry).

## Plugin Structure

```text
plugins/command-efficiency/
├── .claude-plugin/
│   └── plugin.json
├── .cursor-plugin/
│   └── plugin.json
├── skills/
│   └── running-frontend-checks/
│       └── SKILL.md
└── README.md
```

## Setup

### Claude Code Plugin Installation

```text
/plugin marketplace add faire/shared-eng
# or: /plugin marketplace add git@github.com:Faire/shared-eng.git
/plugin install command-efficiency@faire-shared-eng
/reload-plugins
```

### Cursor Plugin Installation

```text
/add-plugin command-efficiency
```
