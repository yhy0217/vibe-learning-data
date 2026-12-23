---
name: create-fairespace-site
description: >
  Create, deploy, or update a static Fairespace tenant site at
  {slug}.space.faire.team. Use when the user wants a Fairespace site, mentions
  fairespace or space.faire.team, wants to publish, host, or update a static
  internal site on the Fairespace platform, or asks to deploy an internal tool
  page. Always trigger for any request that mentions faire space deploy,
  space.faire.team, or Fairespace (one word) as a hosting platform, including
  redeploys of an existing slug.
disable-model-invocation: true
argument-hint: "[site-idea]"
metadata:
  product_area: FAIRESPACE
  id: 86620deb-785d-47f1-be6c-1a88fd13ef21
  version: 3
  default_install: true
---

# Create a Fairespace site

Go from a site idea to a live URL, or update a site that already exists. Ask
only for missing deploy metadata on **new** sites. Write a static folder with a
root `index.html`, run `faire space deploy`, and return
`https://{slug}.space.faire.team`.

Creating and updating both use `faire space deploy`. There is no separate
update command. On overwrite, omitted metadata flags keep the existing
registry values. See **Update an existing site** when the slug is already live.

This is a **side-effectful deploy**. Do not invent a second upload path, and do
not deploy the apex catalog (`yarn nx deploy fairespace`). Prefer the CLI so the
run can finish unattended once flags are known.

`$ARGUMENTS` is an optional site idea. Treat it as the starting prompt when present.

## Prerequisites

Check these before generating files. Stop if either fails.

1. **Faire CLI** is on `PATH` (`faire space deploy --help` succeeds). If it is
   missing, tell the user to install `faire-cli` from Managed Software Center
   and stop.

## Workflow

### 1. Gather the idea and deploy flags

Collect anything the user has not already given. Do not ask for values that are
already in the prompt.

If they named an existing live slug and want to redeploy or change it, do not
re-collect create-time metadata. Follow **Update an existing site** instead.

For the full list of flags that can be provided, run `faire space deploy --help`. Use this list and the table below to determine what information to collect from the user.
The output from `faire space deploy --help` should be considered the source of truth if you see any discrepency between that output and the table below.

| Flag                             | When not provided via $ARGUMENTS and the user has not pointed at an existing static folder. |
| -------------------------------- | ------------------------------------------------------------------------------------------- |
| Site idea / contents             | Always, unless they pointed at an existing static folder                                    |
| `--slug`                         | Always. Lowercase kebab-case hostname label                                                 |
| `--description`                  | Always. Short catalog blurb                                                                 |
| `--user-scope`                   | Always. One of `personal`, `team`, `multi-team`                                             |
| `--product-area`                 | When scope is `team` or `multi-team`                                                        |
| `--stability`                    | When scope is `multi-team`                                                                  |
| `--owner`                        | When the user is deploying for someone else; otherwise the CLI uses the authenticated user  |
| `--name`, `--sme`, `--user-tags` | Only if the user volunteers them                                                            |
| `--discoverable`                 | Only if the user mentions discoverability. Has defaults depending on `--user-scope`         |

Run `faire space deploy --help` if you need the current flag list. Do not
pre-validate slugs, reserved names, file-count caps, or flag combinations
yourself. Pass flags through to `faire space deploy` and treat CLI stderr as
the source of truth.

### 2. Create the site

If the user has pointed to an existing folder of static assets continue to step 3.

Based on the description of the site from the user create the necessary assets to implement their request.
This can be done through one of two ways and each depends on what the user wants to do:

1. A simple set of static js/css/html files:

- Always an option
- Great choice for simple sites

2. A NextJS app that can then be built into a static output

- Only an option when the user is working within the `frontend` repo
- When working in the `frontend` repo and the site requires functionality via `fairespace-client` (db, websockets, ai, etc)

In general, when in the frontend repo and using advanced features via the `fairespace-client` then use a full NextJS app.

#### Creating a NextJS App

When working in the frontend you can generate a NextJS app setup with Fairespace in mind via `yarn nx g fairespace-project <site-slug>`.
You will know if this is an option if the `yarn nx g  fairespace-project <site-slug>` succeeds.

Do NOT create a NextJS app without using the NX generator.

#### Advanced Features

Fairespace server provides some APIs that tenant Fairspace sites can call to add more functionality to their site.
This includes but is not limited to: databse access, websockets, user info, Fairey chat

If the users description of what they want you to build requires access to any of those features then read [references/advanced-features.md](references/advanced-features.md)

### 3. Assemble a static directory

If the user already has a folder of static assets, use that instead of creating one.

If generating assets and not using a NextJs app use `.scratchpad/fairespace/{slug}` as an output folder.

If you are using a NextJS app, then build the app (`yarn nx build <project_name>`) and it should output a static set of assets that you can upload.

Requirements:

- There **must** be a root `index.html`. If the entry file has another name,
  rename or copy it to `index.html` before deploy — the host maps `<slug>.space.faire.team/` to that
  file and rejects uploads without it.
- Keep the site static — no server, no `node_modules`. Include only files
  needed at runtime; strip source maps, intermediate build artifacts, and
  unused assets before deploying.
- Never upload customer PII, secrets, `.env` files, credentials, or private
  keys. When deploying a user-supplied folder (not agent-generated), scan for `.env`, `*.pem`, `*.key`, `*secret*`, and `*credential*` filenames before running deploy.
  If any are found, list them and ask the user to confirm they contain no sensitive values before proceeding.

Match the idea. A one-pager can be a single `index.html`. A richer tool can be
HTML/CSS/JS. Do not introduce a backend.

### 4. Deploy

```bash
faire space deploy <path_to_static_assets> \
  --slug <slug> \
  --description <description> \
  --user-scope <personal|team|multi-team> \
  # plus any conditional / optional flags from step 1
```

If the user asked for a dry run, use the `--dry-run` flag and forward the output to the user. Do not report the URL as live.

**Overwrite another owner's site:** if the CLI says the slug is taken by someone
else, do not pass `--force` on your own. Ask:

> This slug is owned by \<owner from the CLI error\>. Do you want to overwrite
> it? Type yes to confirm.

**Only pass `--force` if the user responds affirmatively with clear intent.**

## Update an existing site

Use this section when the slug already exists at
`https://{slug}.space.faire.team`. Still run `faire space deploy` — the CLI
detects the existing registry entry, syncs assets, and merges metadata.

Run `faire space deploy --help` for the current flag list. Treat that output as
the contract if it disagrees with this section.

Required on every overwrite: a local static directory and `--slug`.
`--description` and `--user-scope` are **not** required when the site already
exists.

Before deploy, apply **step 3** to that directory — root `index.html`, static
runtime files only (no source maps or build artifacts), and the secret/credential
filename scan for user-supplied folders. Skipping the create flow does not skip
those checks.

The local folder is the **full** site. Deploy syncs with delete, so files that
are missing locally are removed from the live site. If you only have a partial
tree, download first, then edit, then deploy:

```bash
faire space download <slug> --out <dir>
```

Files land in `<dir>/<slug>/`. Deploy that folder, not a subset of it.

Pass `-y` / `--yes` on unattended overwrites so the CLI does not wait on the
confirmation prompt. Keep the same `--force` rule as create if another owner
holds the slug. `--dry-run` still validates without uploading or writing the
registry.

### Upload new assets without changing metadata

Omit every metadata flag. The CLI keeps the existing name, description,
discoverability, playground flag, user-scope, product-area, owner, stability,
user-tags, and SME.

```bash
faire space deploy <path_to_static_assets> \
  --slug <existing-slug> \
  -y
```

Do not re-pass `--description`, `--user-scope`, `--name`, `--product-area`,
`--stability`, `--owner`, `--sme`, `--user-tags`, `--discoverable`, or
`--is-playground` unless the user asked to change them.

### Update metadata at the same time as assets

Pass **only** the flags that should change. Omitted flags keep their existing
registry values. You can change assets and metadata in one deploy.

```bash
faire space deploy <path_to_static_assets> \
  --slug <existing-slug> \
  --description "<new description>" \
  -y
```

Add any other flags the user asked to change. Do not re-supply flags they did
not mention.

When changing `--user-scope`, also apply the step 1 conditional rules: pass
`--product-area` when the new scope is `team` or `multi-team`, and `--stability`
when it is `multi-team`, even if the user only named the scope change. Other
unchanged metadata flags still stay omitted.

## Report the result

Confirm success by checking that `faire space deploy` exits with code 0. Do not
report the URL as live if the exit code is non-zero.

On success, return:

```text
https://{slug}.space.faire.team
```

Also mention the local folder path so they can iterate. The site is Okta-gated
for Faire employees.

## Failure handling

| Symptom                              | What to do                                             |
| ------------------------------------ | ------------------------------------------------------ |
| `faire` not found                    | Install `faire-cli` from Managed Software Center; stop |
| Auth / SSO / credentials             | Run `faire sso`, retry deploy once.                    |
| Missing `index.html`                 | Add or rename the entry file at the folder root; retry |
| Slug reserved or invalid             | Ask the user for a new slug.                           |
| Slug owned by someone else           | Ask before `--force` (see above)                       |
| File count / size cap                | Trim assets; CLI enforces the cap                      |
| Unknown flag / missing required flag | Re-read `--help`, ask for the missing value, retry     |
| Overwrite confirmation prompt        | Rerun with `-y` / `--yes` for unattended deploys       |

Do not scrape reserved-slug lists or product-area enums out of other repos.
The CLI is the contract.

## Out of scope

- Deploying the Fairespace **apex hub** / catalog app
  (`yarn nx deploy fairespace`, or any platform-configs / backend change)
- Calling Fairespace HTTP APIs to register a site (the CLI already does
  registry + asset sync)
- Non-Fairespace hosting (GitHub Pages, generic S3, Netlify, etc.)

## Resources

- **Advanced Features**: `references/advanced-features.md` - When the site requires access to advanced
  Fairespace features such as database, websockets, user info, Fairey chat
