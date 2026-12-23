# Notion Schema Reference

All database IDs and property schemas for the Component API Alignment workflow.

---

## Slate Components API (Component Database)

**data_source_id:** `3202efb5-c25a-807a-8191-000b332f662f`
**Collection URL:** `collection://3202efb5-c25a-807a-8191-000b332f662f`
**Notion URL:** `https://www.notion.so/3202efb5c25a80efa743ebf9140cfa36`
**Template ID:** `3202efb5-c25a-80c1-8a81-fc0d188fd1ce`

### Properties

| Property         | Type         | Values / Notes                                       |
| ---------------- | ------------ | ---------------------------------------------------- |
| `Component`      | title        | Component display name (e.g., "Progress Bar")        |
| `Platform`       | multi_select | "All", "Code-only", "Figma", "Web", "iOS", "Android" |
| `Figma`          | text         | Figma component name (e.g., "Slate Progress Bar")    |
| `Web`            | text         | Web component name (e.g., "ProgressBar")             |
| `iOS`            | text         | iOS component name (e.g., "ProgressBar") or `-`      |
| `Android`        | text         | Android component name (e.g., "ProgressBar") or `-`  |
| `Status`         | status       | "Not started", "In progress", "Done"                 |
| `Docs`           | relation     | Links to Slate Docs collection                       |
| `Main component` | relation     | Self-relation for parent component                   |
| `Subcomponent`   | relation     | Self-relation for child components                   |

### SQLite Table

```sql
CREATE TABLE IF NOT EXISTS "collection://3202efb5-c25a-807a-8191-000b332f662f" (
  url TEXT UNIQUE,
  createdTime TEXT,
  "Status" TEXT,        -- "Not started" | "In progress" | "Done"
  "Main component" TEXT,
  "Platform" TEXT,      -- JSON array
  "Figma" TEXT,
  "Android" TEXT,
  "Web" TEXT,
  "Docs" TEXT,
  "iOS" TEXT,
  "Subcomponent" TEXT,
  "Component" TEXT
)
```

---

## Slate Component Props (Prop Database)

**data_source_id:** `3202efb5-c25a-8018-8afa-000b58d9a2d4`
**Collection URL:** `collection://3202efb5-c25a-8018-8afa-000b58d9a2d4`

This is an **inline database** that lives inside each component page. Each row represents one prop.

### Properties

| Property         | Type         | Values / Notes                                                                                       |
| ---------------- | ------------ | ---------------------------------------------------------------------------------------------------- |
| `Figma Name`     | title        | Exact prop name from Figma (use `→` prefix for nested instances)                                     |
| `Figma Type`     | select       | "Boolean", "Enum", "String", "Slot", "Int", "Float", "Nested Instance", "N/A"                        |
| `Figma notes`    | text         | Notes about the Figma-side implementation                                                            |
| `Web name`       | text         | camelCase prop name for Web                                                                          |
| `Web Type`       | multi_select | "bool", "enum", "string", "component", "int", "float", "object", "nested props", "optional", "N/A"   |
| `iOS name`       | text         | camelCase prop name for iOS (dot-notation for nested)                                                |
| `iOS Type`       | multi_select | "bool", "enum", "string", "view builder", "int", "float", "object", "nested prop", "optional", "N/A" |
| `Android name`   | text         | camelCase prop name for Android                                                                      |
| `Android Type`   | multi_select | "bool", "enum", "string", "view builder", "int", "float", "object", "nested prop", "optional", "N/A" |
| `Platform`       | multi_select | "All", "Code-only", "Figma", "Web", "iOS", "Android"                                                 |
| `Status`         | status       | "Not started", "In discussion", "Aligned"                                                            |
| `Notes`          | text         | General alignment notes                                                                              |
| `Component`      | relation     | Relation back to the parent component in the Slate Components API collection                         |
| `Main Component` | rollup       | Rollup from Component relation                                                                       |

### SQLite Table

```sql
CREATE TABLE IF NOT EXISTS "collection://3202efb5-c25a-8018-8afa-000b58d9a2d4" (
  url TEXT UNIQUE,
  createdTime TEXT,
  "Figma Type" TEXT,    -- select
  "Component" TEXT,     -- JSON array of related page URLs
  "Web name" TEXT,
  "Notes" TEXT,
  "Figma notes" TEXT,
  "Status" TEXT,        -- "Not started" | "In discussion" | "Aligned"
  "Platform" TEXT,      -- JSON array
  "iOS name" TEXT,
  "iOS Type" TEXT,      -- JSON array (multi_select)
  "Android Type" TEXT,  -- JSON array (multi_select)
  "Android name" TEXT,
  "Web Type" TEXT,      -- JSON array (multi_select)
  "Figma Name" TEXT
)
```

---

## Community Components API (Component Database)

**data_source_id:** `e7d2efb5-c25a-83c1-8e1c-876455d426f1`
**Collection URL:** `collection://e7d2efb5-c25a-83c1-8e1c-876455d426f1`
**Template ID:** `21d2efb5-c25a-82a8-80fb-01fc4fd4394b`

> Schema is identical to Slate.

---

## Community Component Props (Prop Database)

**data_source_id:** `6f02efb5-c25a-83c2-a7d2-872e7cf36081`
**Collection URL:** `collection://6f02efb5-c25a-83c2-a7d2-872e7cf36081`

> Schema is identical to Slate prop database. `Component` relation links to Community Components API (`collection://e7d2efb5-c25a-83c1-8e1c-876455d426f1`).

---

## Related Collections

**Slate Docs:** `collection://2242efb5-c25a-8057-8e38-000b1d6b4264`

- Linked from `Docs` relation on component pages
