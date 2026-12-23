# Existing account reuse

Use this reference in Step 2 to find a data-seeder catalog account the scenario can log in as,
and in Step 5 to ask the intake to reuse it. The intake makes the final reuse decision with its
own compatibility matrix (`agentic-testing-data-seeding-intake`,
`references/existing-account-selection.md`); this reference makes sure data-requester points it
at the right account instead of leaving it to create one.

## Where to look

Search tracked content under both `data/common/` and `data/prerelease/` in the data-seeder
checkout. Ignore `data/sandbox/`. Read `data/README.md` first when present, then the candidate
folder's `README.md`, its `templates/retailer/` and `templates/brand/` files, and its `.sh`
script. Never run a candidate folder.

A candidate fits only when it matches every requirement from Step 3: role, any trait the
scenario states, and the child data the steps need. Unknown is not a match; do not judge from
the folder name alone. When nothing fits, leave the request as a normal seeding request.

## POS accounts

A POS scenario is one where a step depends on a retailer having a connected POS (point of sale)
system, such as Shopify, Square, Clover, or Lightspeed: for example viewing the retailer's POS
inventory sync, POS-linked ordering, or POS connection settings. Confirm it in Step 2: the client
or backend code the step reaches reads the retailer's POS link. Mentioning a provider or
"inventory sync" is not enough on its own. A brand syncing its Shopify catalog, for example, does
not need a POS-linked retailer and follows the normal flow.

POS-linked retailers cannot be created on demand. Their POS link comes from a provider access
token held in an AWS secret and merged in at seed time, so a freshly created account has no
working link. For a POS scenario:

- Always look for an existing POS account and always ask the intake to reuse it.
- Start with `data/prerelease/shipping-receiving/pos-integrations/`, whose `README.md` lists each
  POS retailer with its email and POS type, and folders whose retailer templates set `posLink`
  or `posLinks`, such as `data/prerelease/order-reorder/pos-verified-retailer-past-orders/`.
  Search the catalog for `pos` to find others.
- Match the POS type the scenario names (for example Square versus Shopify). Confirm it from the
  folder README or the secret the script overlays (`buildkite/<slug>`); the checked-in template
  often has an empty `posLinks` or `REPLACE_ME` tokens, so it does not show the type.
- POS accounts live under `data/prerelease/`. They share databases with `new_staging`, so they
  work there too.
- Never ask the intake to create or enrich a POS account. If no catalog account has the POS type
  and traits the scenario needs, Step 6 reports the POS requirement as missing.
- Other data the scenario needs, such as a brand with products, can still be created. Step 6
  judges the POS requirement by the POS retailer's own entry in the intake's `accounts` list
  (`source: reused` and the catalog folder you named), not by the request-wide `selection`.

## Request wording

Add a reuse instruction to the Step 5 request. Name the folder and email, never the password;
the intake reads the password from the template.

```text
Use agentic-testing-data-seeding-intake. Seed in new_staging. A test needs a US retailer with a
live Square POS link that can log in and view its synced POS inventory. Reuse the existing
catalog account in data/prerelease/shipping-receiving/pos-integrations/icecream-square
(extraordinarilygoodicecream@gmail.com); do not create a new retailer, because a new account
cannot get a live POS link. List every entity you created or reused, with its token and state.
```

For a non-POS match, use the same shape without the POS reason, and let the intake create data
if it finds the candidate does not satisfy the request.
