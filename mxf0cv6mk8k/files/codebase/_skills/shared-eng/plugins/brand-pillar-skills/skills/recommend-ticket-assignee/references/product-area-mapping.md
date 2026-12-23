# Product Area mapping

Authoritative source (always fetch live; never cache a copy in this skill):

- Linear document id / slug: `product-area-mappings-1f78528f78e4`
- URL: [Product Area Mappings](https://linear.app/faire/document/product-area-mappings-1f78528f78e4)

Call Linear `get_document` with that id. Parse **Product Area → Pod → Linear Team**
with `${CLAUDE_SKILL_DIR}/scripts/parse_product_area_mapping.py` (stdin or file).
Do not hand-parse the ~600-row table.

## Table columns

| Column             | Meaning                                              |
| ------------------ | ---------------------------------------------------- |
| Product Area Enum  | Proto enum, e.g. `BRAND_ANALYTICS`                   |
| Product Area Label | Human name, e.g. `Brand Analytics`                   |
| Pod Enum           | `FAIRE_POD_*`, e.g. `FAIRE_POD_BRAND_CATALOG_GROWTH` |
| Linear Team        | Owning Linear team display name                      |
| Team Match         | `matched` / `excluded` / `missing`                   |
| Slack Channel      | Channel name without a leading `#`                   |
| Pillar             | `FAIRE_PILLAR_*`                                     |
| Deprecated         | `true` / `false`                                     |
| Exclude Linear     | `true` / `false`                                     |

## Lookups the parser builds

Key the same row by all of:

1. Product Area Enum
2. Product Area Label
3. Linear label form: `<Product Area Label> (Product Area)`
4. case-insensitive variants of the above

Each value includes `pod_enum`, `linear_team`, `team_match`, `slack_channel`,
`pillar`, `deprecated`, `exclude_linear`, and `routable`.

## Routable rows

A row is routable only when **all** of:

- `exclude_linear` is false
- `deprecated` is false
- `team_match` is `matched`

`validProductAreas` is the closed vocabulary for inference. Never invent an
enum or label that is not in that list.

## Stale / empty document

If `stale` is true (parser default: fewer than 100 table rows), the document is
empty, or the table is missing: **stop**. Report that the mapping is unavailable.
Do not guess owning teams.

## Product Area on the issue

Product Area is a **Linear label**, not a custom field. `list_issues` /
`get_issue` return label names flat and unprefixed (`Brand Analytics (Product Area)`,
`Bug`), not `Type/Bug`. Use `list_issue_labels` parent names when you need to
disambiguate (`parent: "Product Area"` vs `parent: "Type"`).

Resolution order:

1. A label in the Product Area group — name ends with a space plus
   `(Product Area)`. Strip that suffix and look it up.
2. A label that exactly matches a Product Area Label or Enum from the mapping.
3. A `triageIntel` suggestion of type `label` whose target name ends in
   `(Product Area)` — strong signal, still mark **inferred**.
4. A title/description token that unambiguously fuzzy-matches one Product Area
   Label. If two routable areas are plausible, skip this step and infer.

Record the source: `label`, `triageIntel`, `token`, or `inferred`.
