# Notion Sync Format Mapping — Default

Use this mapping for artifacts without a custom formatter.

## Input

- Source artifact markdown body with frontmatter removed.

## Output

- `sync_body` is the input body unchanged.

## Rules

- Preserve heading structure and section ordering from source.
- Do not rewrite or normalize content.
- Do not add synthetic sections unless explicitly requested by a custom mapping.
