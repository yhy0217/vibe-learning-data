# Product Tile (`product-tile`)

What holds for the Modular Product Tile (`RenderableProductTile`) on every platform: backend,
iOS, Android and web. Each repo's tile spec cites these by ID and never restates them.

## Skills

| Skill                               | Purpose                                                                                             |
| ----------------------------------- | --------------------------------------------------------------------------------------------------- |
| `product-tile-framework-principles` | What the framework is: the five foundations (`TILEFW-n`, in EARS) and where each layer is specified |
| `product-tile-enrichment-layer`     | Placeholder for the enrichment layer spec. No requirements yet                                      |
| `product-tile-presentation-layer`   | Spec for the wire contract: the `TILE-n` requirements, in EARS                                      |

All three are reference material with no command. Agents load one when a tile spec cites an ID,
or before changing tile enrichment, the tile contract, the code that populates it or a tile
renderer.

A foundation or a requirement is stated once, in its skill's
`references/product-requirements.ears`. The skill file points at it and does not repeat it.

All three start small. Add an entry only when it is settled, one PR at a time.

## Changing a foundation or a requirement

1. Open a PR to this plugin that changes the entry and says why.
2. IDs are permanent. Never renumber or reuse one.
3. Bump the plugin version in both manifests and in both marketplace files.

## Installation

**Claude Code:**

```text
/plugin marketplace add faire/shared-eng
/plugin install product-tile@faire-shared-eng
/reload-plugins
```

**Cursor:**

```text
/add-plugin product-tile
```

## Structure

```text
plugins/product-tile/
├── .claude-plugin/plugin.json
├── .cursor-plugin/plugin.json
├── README.md
└── skills/
    ├── product-tile-framework-principles/
    │   ├── SKILL.md
    │   └── references/
    │       └── product-requirements.ears
    ├── product-tile-enrichment-layer/
    │   ├── SKILL.md
    │   └── references/
    │       └── product-requirements.ears
    └── product-tile-presentation-layer/
        ├── SKILL.md
        └── references/
            └── product-requirements.ears
```
