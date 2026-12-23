---
name: secret-review
description: >
  Review a PR for hardcoded secrets and credentials — API keys, tokens,
  passwords, private keys, or connection strings committed as literal values,
  including keys for providers no scanner recognises (e.g. Portkey) and
  prefix-less tokens. Use when a PR adds or changes config, clients, scripts,
  tests, or any string literal that could be a credential. Trigger phrases:
  "did I leak a key", "secret review", "is this credential safe to commit",
  "scan this PR for secrets".
metadata:
  product_area: SECURITY
  id: 76a63a05-5f2e-4729-9fc5-9a599e0ed96f
  version: 2
file_review_triggers:
  - "**/.env"
  - "**/.env.*"
  - "**/*.properties"
  - "**/.npmrc"
  - "**/*.tf"
  - "**/*.tfvars"
  - "**/Dockerfile"
  - "**/Dockerfile.*"
  - "**/*.ipynb"
  - "**/*.pem"
  - "**/*.key"
content_review_triggers:
  - "(API_KEY|APIKEY|CLIENT_SECRET|ACCESS_KEY|_TOKEN|_SECRET|_PASSWORD)"
  - "\\b(apiKey|apiSecret|clientSecret|accessToken|authToken|privateKey)\\b"
  - "[Pp]ortkey|PORTKEY"
  - "x-[a-zA-Z0-9-]+-api-key"
  - "BEGIN [A-Z ]*PRIVATE KEY"
  - "NEXT_PUBLIC_[A-Z0-9_]*(KEY|SECRET|TOKEN|PASSWORD)"
---

# Secret & credential review

Catch **hardcoded secrets and credentials** a PR introduces on changed lines.
Reason about the _value_ and its _context_, not just known key shapes — and
apply the false-positive discipline below strictly; it carries the weight.

## Base protocol

1. **Scope** — only changed lines you can quote; don't flag pre-existing
   secrets on unchanged lines.
2. **Read PR intent** — title, body, and whether a file is a test fixture or
   docs change how you weigh a match.
3. **Ground each finding** — one per real secret, on the changed line, with a
   one-line exposure scenario. A skill is a lens, not evidence — justify from
   the diff, never "the skill says".

## What to flag

Any **hardcoded credential introduced on a changed line** — API key, token,
password, secret, private key, or a connection string with an inline
password. Judge by the **variable name / context and the value's entropy, not
by a known prefix**, so you also catch keys for providers no scanner
recognises (e.g. Portkey) and bare prefix-less tokens. Look anywhere a literal
can hide — assignments, constructor / function args, object fields
(`apiKey: "…"`), custom headers, URLs / connection strings, and
config / `.env` / notebook files — not just `KEY = "value"`.

**A real value must be present on the changed line.** A key's _name_ with no
value — an env-var name, a config key, a `.env.example` entry, a docs mention,
or a `getenv(...)` read — is nothing to leak; emit no finding.

A secret inlined in **client-shipped code** (bundled to a browser / app,
including build-inlined `NEXT_PUBLIC_*`) reaches every user → top severity.

## What is NOT a finding

Only flag a plausibly **live** value. Skip:

- **Names / references with no value** — docs, env-var names, config keys,
  `.env.example` placeholders, or `apiKey` used as an identifier.
- **Placeholders** — `your-api-key`, `<token>`, `xxxx…`, `changeme`,
  `example`, `REDACTED`, all-zeros, repeated chars.
- **High-entropy ≠ secret** — git SHAs, UUIDs, and content hashes are long
  and random but aren't credentials; the discriminator is a secret-like
  name / context, not entropy alone.
- **Env-var reads** — `getenv("X")`, `getSecretOrThrow(...)`, or
  `process.env.X` (non-`NEXT_PUBLIC_*`) consume a secret from a safe source
  with no literal present. (Supplying a literal — `setdefault("X", "…")`, a
  constructor arg — is still a finding.)
- **Publishable / public client keys** (e.g. Stripe `pk_live_`) — at most low
  severity.

## Calibration

The orchestrator injects the 0–1 confidence / severity rubric — don't restate
it. A near-certain live credential → top severity, high confidence. A
secret-named token you can't confirm is live → high severity with honest
(lower) confidence stated in prose; being unable to confirm liveness is
**not** a reason to drop or downgrade the finding.

## Fix to recommend

Move the value to the secret manager / runtime env injection and reference it
instead of inlining (in client code, proxy it through a server-side endpoint).
Because it was committed, **rotate the key** — removal alone doesn't undo the
exposure.

## Outputs

**Never echo the full secret value in any output** — mask all but a few
leading / trailing characters (`Kp7s…F5gH`); a review comment must not leak
the credential it flags.

- **Orchestrator (JSON):** `file_path`, `line_range`, `problem_summary`,
  `problem_details`, `action`, `confidence` (0–1), `severity` (0–1); omit
  anything below 0.5 confidence.
- **Standalone:** per finding — severity, `path:line`, the masked line, a
  one-line exposure scenario, and the fix; end with a summary. **No findings
  is a valid result.**

**Summary line:** e.g.
`**Summary.** 1 high, 0 medium. Areas: unsupported-provider-key (Portkey).`
