# Inspect and Discovery

Read this file **before Step 1** of `spec-import`.

## Goal

Resolve the import source and return a normalized set of artifacts to import.

Output shape:

```text
IMPORT_SOURCE
MANIFEST_SOURCE
MANIFEST_VERSION
ARTIFACTS = [(artifact_type, source_path, format), ...]
```

## 1. Resolve `--from`

### If `--from` is provided

#### `--from` points to a file

1. Verify the file exists.
2. The file must be `.spec-export.json` or end with `.spec-export.json`.
3. Read and parse the JSON.
4. Validate required top-level fields:
   - `source` — string
   - `version` — string
   - `artifacts` — object
5. Validate each artifact entry:
   - key is the artifact type (`prd`, `frd`)
   - `files` exists and is a non-empty array of relative paths
   - preserve the full ordered file list; a single artifact may depend on
     multiple source files
   - `format` exists and is a string
6. If `${CLAUDE_SKILL_DIR}/schema/spec-export.schema.json` exists, validate the
   manifest against it too.
7. Resolve `artifacts.*.files` relative to the manifest's parent directory.
8. Verify each referenced file exists.
9. Keep multi-file entries grouped under the same artifact key. Do not split
   them into separate imports.

Return:

- `IMPORT_SOURCE` = absolute manifest path
- `MANIFEST_SOURCE` = manifest `source`
- `MANIFEST_VERSION` = manifest `version`
- `ARTIFACTS` from the manifest entries

#### `--from` points to a directory

1. Look for `.spec-export.json` inside that directory.
2. If present, process it exactly as above.
3. If absent, fall back to convention scan:
   - look for `prd.md`
   - look for `frd.md`
4. If at least one is found, treat all discovered files as `sdd-native`.
5. If none are found, fail with:

```text
No `.spec-export.json` manifest and no recognized artifact files (`prd.md`, `frd.md`) found in the specified directory.
```

Return:

- `IMPORT_SOURCE` = absolute directory path
- `MANIFEST_SOURCE` = `convention-scan`
- `MANIFEST_VERSION` = `null`
- `ARTIFACTS` from discovered files

### If `--from` is omitted

Attempt auto-detection before prompting.

#### 1a. Manifest scan

Scan these locations first:

- repository root
- current working directory
- `.specs/*/`

Search for `.spec-export.json`.

- If exactly one is found, confirm with the user before proceeding.
- If multiple are found, present them as options and let the user choose.

#### 1b. Loose-file scan

If no manifest is found, scan the same locations for loose:

- `prd.md`
- `frd.md`

Important:

- exclude files already inside the target spec directory being imported into
- exclude files that are clearly existing SDD artifacts under `.specs/*/`

If candidates are found, confirm before proceeding.

#### 1c. Final prompt

Only if no candidates are found at all, prompt the user for a path.

## 2. Artifact filtering

V1 supports importing only:

- `prd`
- `frd`

If the manifest includes any other artifact type, fail that entry with a clear
message and continue only if at least one supported artifact remains.

## 3. Format handling at discovery time

Discovery only records the format. Normalization decides whether it is
supported.

Expected formats:

- `sdd-native` — supported
- `watson-blueprint-v1` — recognized but unsupported in V1; manifests may list
  multiple source files that should eventually be read together to build one
  imported artifact
- anything else — unsupported

## 4. Errors to surface

| Condition                  | Message                                            |
| -------------------------- | -------------------------------------------------- |
| path missing               | `Path not found: {path}`                           |
| invalid JSON               | `Failed to parse .spec-export.json: {error}`       |
| missing required field     | `Manifest missing required field: {field}`         |
| missing referenced file    | `Manifest references {file} but it does not exist` |
| no recognized files in dir | `No recognized artifact files found`               |

## 5. Success criteria for this step

This step is complete only when:

- the source path is known
- manifest metadata is captured
- each import candidate has `artifact_type`, `source_path`, and `format`
- the next step can decide whether to create or reuse a spec
