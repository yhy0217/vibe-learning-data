# Brand `tokenAlias` constraint

`tokenAlias` is reused as the brand's URL slug ("link") via `getBrandLinkForCreation`
(`packages/core/data-creation-tools/src/brand/lib/brandLink.ts` in `Faire/frontend`).

It **must** match `^[a-z0-9]{2,50}$` — lowercase letters and digits only, 2–50 characters.
Underscores, hyphens, uppercase, and spaces cause the backend to reject brand creation with
`400 — "The link must be letters (all lowercase) and digits only."` The error names a `link`
field that does not exist in `brandTemplate.json`.

## Sanitize before writing or executing

```bash
"[data-seeding skill folder]/scripts/sanitize-token-alias.sh" "$candidate"
```

Log the transformation. If sanitization leaves fewer than 2 characters, stop and report the
original value — do not call `faire create brand` with an empty alias.

## Uniqueness

```bash
grep -r '"tokenAlias"' data/
```

On collision, append a digit suffix (`artisancandles2`) and revalidate the regex. In draft mode
without a checkout, skip grep, generate a distinctive alias, and label uniqueness as provisional.

Valid: `artisancandles`, `mountainviewpottery`, `pr61711prereferral`.
Invalid (sanitize): `PR_61711_BRAND_PRE`, `MY_TEST_BRAND`, `Test-Brand`, `Jade's Jewelry`.
