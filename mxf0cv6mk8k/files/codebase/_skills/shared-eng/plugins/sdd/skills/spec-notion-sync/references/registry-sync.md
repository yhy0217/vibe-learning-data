# SDD Spec Registry Row Sync

Full procedure for Step 6b (`/spec-notion-sync`). Upsert **one row per spec** (not per artifact) in the [SDD Spec registry](https://app.notion.com/p/faire/SDD-Spec-registry-39c2efb5c25a80e88b6be1a1a30a2c73) (database id `39c2efb5c25a80e88b6be1a1a30a2c73`).

## Compute fields

Never fabricate a value — leave blank/unchanged if unknown:

| Field                | Value                                                                                                                                                                        |
| -------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Name                 | `{spec_name}`                                                                                                                                                                |
| Initiative type      | `initiative_path` from Step 1 (`Product` or `Technical`)                                                                                                                     |
| Docs on path         | Product: `PRD, FRD, EDD`. Technical: `EDD` alone, or `FRD, EDD` if `frd.md` exists, or `FRD` alone for `quick_change`                                                        |
| PRD/FRD/EDD approval | Only set for a doc when creating the row for the first time → `Unapproved`. Never overwrite an existing value (a human or Linear gate may have already marked it `Approved`) |
| Owner                | `Bash(git config user.email:*)` (same fallback `/spec-init` uses) if available, else leave blank                                                                             |
| Linear project       | Leave blank — this skill does not create or link Linear projects (out of scope; see Planning Gates Context)                                                                  |
| Local specs path     | `{spec_dir}`                                                                                                                                                                 |
| project-docs         | Leave blank unless a project-docs link is already recorded in `mapping.json`                                                                                                 |
| Orca plan            | Leave blank unless an Orca plan link is already recorded in `mapping.json`                                                                                                   |

## Find or create the row

1. Check `mapping.json` for a `registry` entry with `row_id`.
2. **If present** → validate with `notion-fetch`.
   - **Found** → update via `notion-update-page`, setting only the computed fields above; do not clear or overwrite Owner, Linear project, project-docs, Orca plan, or PRD/FRD/EDD approval values that already exist in Notion.
   - **Not found** (deleted) → treat as absent, continue to step 3.
3. **If absent** (no `registry` mapping entry — including a fresh checkout or another machine where `.local/` was never populated) → **search before creating** to avoid a duplicate row for a spec that already has one:
   - Call `notion-search` scoped to the registry database, querying `{spec_name}`.
   - Among results, prefer a row whose `Local specs path` property equals `{spec_dir}` (more stable than name, which can collide); if none matches on path, a single unambiguous name match is acceptable.
   - **Match found** → adopt that row's id, go to the "update" branch in step 2.
   - **No match** → create a new row with `notion-create-pages`, `parent: { "database_id": "39c2efb5c25a80e88b6be1a1a30a2c73" }`, `properties` set from the table above. This mirrors the `New SDD initiative` template's property schema — Notion's API has no "apply this database template" option on page creation, so only properties are set; the template page is reference for which properties/selects exist, not something the API invokes.
   - **Never** treat the `New SDD initiative` template page (`39c2efb5c25a8043ab6ceea08d7722b6`) itself as a row to edit, adopt, or duplicate content from — it is a template, not an initiative. Do not create a row named "TEMPLATE" or similar.
4. Store the resulting row id/url back into `mapping.json`:

   ```json
   {
     "registry": {
       "row_id": "...",
       "row_url": "https://notion.so/...",
       "last_synced_at": "{timestamp}"
     }
   }
   ```

**If the registry DB is inaccessible** (auth/permission error, or the database itself is not shared with the integration) → warn and continue: `"Could not sync the SDD Spec registry row (see error below). Artifact sync above succeeded and is unaffected."` Do not retry beyond the standard retry strategy in `references/rate-limit-strategy.md`.
