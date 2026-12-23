# Local Plugin Testing

Use this guide when developing a plugin in this repo and you want to test
local, unreleased changes before publishing them.

## Plugin directories

Each plugin lives under `plugins/`:

- `plugins/sdd`
- `plugins/pr-review`

Pass the plugin root directory to Claude Code. Do **not** point at
`.claude-plugin/` directly.

## Claude Code

Local plugin testing is currently documented for Claude Code.

### Test a plugin from this repo

From the repo root:

```bash
claude --plugin-dir ./plugins/sdd
```

Or:

```bash
claude --plugin-dir ./plugins/pr-review
```

You can also use an absolute path:

```bash
claude --plugin-dir /workspace/plugins/sdd
```

## Tips

- Re-run `claude ... --plugin-dir ...` after making plugin changes so Claude
  reloads the local plugin contents.
- Keep the `--plugin-dir` path pointed at the plugin root (`plugins/<name>`),
  since the plugin manifest lives under that directory.
- If you only want the published version, use the marketplace install flow
  instead of `--plugin-dir`.

## Cursor

Cursor uses the published plugin flow today. This guide only covers local
testing with Claude Code.
