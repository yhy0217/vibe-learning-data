# Browser country override (web)

How a web Execute gives its own `agent-browser` session the scenario's `country`. Setting the
country never sets the language.

## Country

The app resolves a logged-out visitor's session country from the `X-If-GeoIP-Country-ISO`
request header, which takes an ISO 3166-1 alpha-3 code. Set it on the session before opening
the scenario's entry route:

```bash
agent-browser set headers '{"X-If-GeoIP-Country-ISO":"<COUNTRY_CODE>"}'
```

Replace `<COUNTRY_CODE>` with the scenario's `country`, an ISO 3166-1 alpha-3 code. For example,
use `MEX` for Mexico.

A new browser context drops it: set it again after `recording_lifecycle.sh reset-context` and
after `recording_lifecycle.sh start` (the Execute skill's **Record**), before opening the entry
route. At clean up, clear it:

```bash
agent-browser set headers '{}'
```

A language override, or a locale route prefix such as `/en-ca/`, never changes the country. A
signed-in account's country comes from the account, not from this header.

## Confirm

After the entry route opens and before the scenario's first step, confirm on the page that the
country took effect, such as with the country-specific field. If it did not, the scenario is
`blocked`, with what the page showed.
