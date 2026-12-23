---
name: create-fairespace-site
description: >
  Create and deploy a static Fairespace tenant site from an idea to a live URL
  at {slug}.space.faire.team. Use when the user wants a Fairespace site, mentions
  fairespace or space.faire.team, wants to publish or host a static internal site
  on the Fairespace platform, or asks to deploy an internal tool page. Always
  trigger for any request involving faire space deploy or Fairespace hosting.
disable-model-invocation: true
argument-hint: "[site-idea]"
metadata:
  product_area: WEB_PLATFORM
  id: 86620deb-785d-47f1-be6c-1a88fd13ef21
  version: 1
  default_install: true
---

# Create a Fairespace site

Go from a site idea to a live URL. Ask only for missing deploy metadata, write a
static folder with a root `index.html`, run `faire space deploy`, and return
`https://{slug}.space.faire.team`.

This is a **side-effectful deploy**. Do not invent a second upload path, and do
not deploy the apex catalog (`yarn nx deploy fairespace`). Prefer the CLI so the
run can finish unattended once flags are known.

`$ARGUMENTS` is an optional site idea. Treat it as the starting prompt when present.

## Prerequisites

Check these before generating files. Stop if either fails.

1. **Faire CLI** is on `PATH` (`faire space deploy --help` succeeds). If it is
   missing, tell the user to install `faire-cli` from Managed Software Center
   and stop.
2. **AWS auth** via `faire sso`. Do not run `aws sso login` without a profile
   — that refreshes the default AWS profile, which deploy does not use. If
   deploy fails with auth/credentials/SSO errors, tell the user to run
   `faire sso` and retry.

## Workflow

### 1. Gather the idea and deploy flags

Collect anything the user has not already given. Do not ask for values that are
already in the prompt.

| Flag                             | When to ask                                                                                |
| -------------------------------- | ------------------------------------------------------------------------------------------ |
| Site idea / contents             | Always, unless they pointed at an existing static folder                                   |
| `--slug`                         | Always. Lowercase kebab-case hostname label                                                |
| `--description`                  | Always. Short catalog blurb                                                                |
| `--user-scope`                   | Always. One of `personal`, `team`, `multi-team`                                            |
| `--product-area`                 | When scope is `team` or `multi-team`                                                       |
| `--stability`                    | When scope is `multi-team`                                                                 |
| `--owner`                        | When the user is deploying for someone else; otherwise the CLI uses the authenticated user |
| `--name`, `--sme`, `--user-tags` | Only if the user volunteers them                                                           |

Run `faire space deploy --help` if you need the current flag list. Do not
pre-validate slugs, reserved names, file-count caps, or flag combinations
yourself. Pass flags through to `faire space deploy` and treat CLI stderr as
the source of truth.

### 2. Assemble a static directory

Default output folder: `.scratchpad/fairespace/{slug}/` (gitignored in Faire
repos). If the user already has a static folder, use that instead of generating
one.

Requirements:

- There **must** be a root `index.html`. If the entry file has another name,
  rename or copy it to `index.html` before deploy — the host maps `/` to that
  file and rejects uploads without it.
- Keep the site static — no server, no `node_modules`. Include only files
  needed at runtime; strip source maps, intermediate build artifacts, and
  unused assets before deploying.
- Never upload customer PII, secrets, `.env` files, credentials, or private
  keys.

Match the idea. A one-pager can be a single `index.html`. A richer tool can be
HTML/CSS/JS. Do not introduce a backend.

### 3. Deploy

```bash
faire space deploy <path> \
  --slug <slug> \
  --description <description> \
  --user-scope <personal|team|multi-team> \
  # plus any conditional / optional flags from step 1
```

If the user asked for a dry run, pass the CLI's dry-run / preview flag from
`--help` and do **not** report the URL as live.

**Overwrite another owner's site:** if the CLI says the slug is taken by someone
else, do not pass `--force` on your own. Ask:

> This slug is owned by \<owner from the CLI error\>. Do you want to overwrite
> it? Type yes to confirm.

Only pass `--force` if the user responds affirmatively with clear intent.

### 4. Report the result

Confirm success by checking that `faire space deploy` exits with code 0. Do not
report the URL as live if the exit code is non-zero.

On success, return:

```text
https://{slug}.space.faire.team
```

Also mention the local folder path so they can iterate. The site is Okta-gated
for Faire employees.

## Failure handling

| Symptom                              | What to do                                                      |
| ------------------------------------ | --------------------------------------------------------------- |
| `faire` not found                    | Install `faire-cli` from Managed Software Center; stop          |
| Auth / SSO / credentials             | Ask the user to run `faire sso`, then retry                     |
| Missing `index.html`                 | Add or rename the entry file at the folder root; retry          |
| Slug reserved or invalid             | Pick a new slug from the CLI error; do not guess reserved lists |
| Slug owned by someone else           | Ask before `--force` (see above)                                |
| File count / size cap                | Trim assets; CLI enforces the cap                               |
| Unknown flag / missing required flag | Re-read `--help`, ask for the missing value, retry              |

Do not scrape reserved-slug lists or product-area enums out of other repos.
The CLI is the contract.

## Out of scope

- Deploying the Fairespace **apex hub** / catalog app
  (`yarn nx deploy fairespace`, or any platform-configs / backend change)
- Calling Fairespace HTTP APIs to register a site (the CLI already does
  registry + asset sync)
- Non-Fairespace hosting (GitHub Pages, generic S3, Netlify, etc.)
