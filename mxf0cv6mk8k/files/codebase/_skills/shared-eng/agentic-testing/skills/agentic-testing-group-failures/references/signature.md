# Failure signature

The grouping stage writes a five-field signature for every candidate failing check, then
`failure_groups.py key` groups checks whose signatures match after normalisation. Two checks share
a signature when one fix would plausibly repair both, so each field names the stored thing that
went wrong and leaves out the steps a test took to reach it.

## Fields

| Field      | What it names                                                                                                                     | Example                                        |
| ---------- | --------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------- |
| `surface`  | The page where the first failing check ran: its route template from the route registry on web, its navigation bar title on mobile | `/brand-portal/my-shop/products/:productToken` |
| `action`   | What the user did right before that check, as one verb                                                                            | `save`                                         |
| `entity`   | The record the check reads                                                                                                        | `product`                                      |
| `field`    | The stored attribute or settings block the check reads back, at the level the record stores it                                    | `customizations`                               |
| `mismatch` | One of the values below                                                                                                           | `not_persisted`                                |

| `mismatch`         | When                                                                                 |
| ------------------ | ------------------------------------------------------------------------------------ |
| `not_persisted`    | A saved value returns to its old value after a reload, a relaunch or another visit   |
| `wrong_value`      | The page shows a value other than the one the steps produced                         |
| `missing`          | An expected element, message or value is absent                                      |
| `unexpected`       | An element, message or value appears that the spec says should not                   |
| `not_rejected`     | Invalid input is accepted                                                            |
| `wrongly_rejected` | Valid input is refused                                                               |
| `error`            | An error page or alert, a 4xx or 5xx response, an uncaught exception or an app crash |
| `wrong_copy`       | The text differs from the spec's wording while the behaviour matches                 |

## Writing each field

- Take `surface` from the candidate's `surface` when it has one: the page or screen Execute
  recorded when it judged the check (`failure-groups.md`). Only a candidate without one, such as a
  check from a run before Execute recorded it or a blocked scenario, takes `surface` from its
  notes. Then it is the first check that failed, even when the note leads with a later effect. A
  note that starts with a stale cart line after a product editor save that did not persist has the
  product editor as its surface.
- A check that reports more than one independent failure (`llm-grouping.md`) gets the signature
  of the first one in the note that is not a side remark. Assignment can still place it with a
  group through a later failure, never through a side remark.
- For web, a recorded `surface` is the page's URL path, such as
  `/brand-portal/my-shop/products/p_abc12345`. Find the route module whose path matches that page,
  or the page the notes name when nothing was recorded, under
  `<workspace_root>/frontend/packages/web-api/web-api/src/routes/www/` and copy its exported
  `route` constant as written, such as `export const route = '/brand-portal/my-shop/products/bulk-uploader'`.
  Keep a parameter pattern like `:productToken([^/]*)`; `key` turns every parameter into `:param`.
- For mobile, use a recorded `surface` as written, or else copy the navigation bar title the notes
  quote, in English, such as `Edit product`, which `key` normalises to `edit_product`. The same
  screen shows the same title on iOS and Android, so a defect on both platforms keeps one surface.
  Leave the signature out when the screen has no fixed title: a recorded `surface` of `null`, a
  title that names a brand, product or order, a bottom sheet, modal or search bar with no title,
  or, with nothing recorded, a note that never names the screen. The LLM pass groups those checks
  instead.
- Write `field` at the level the record stores. Edits to a character limit, a choice and a question
  on the same product all read back the product's `customizations`, so they share a field. A lead
  time shown in the product editor and the same lead time in the bulk spreadsheet share
  `lead_time`.
- For `not_rejected` and `wrongly_rejected`, name the validation rule in `field`, such as
  `customization_moq_minimum` or `character_limit_whole_number`, since each rule has its own code.
  Two checks share a validation field only when they test the same rule.
- Write every field in English, whatever language the page was in.

## Normalisation

`key` lowercases every field and joins words with underscores, except a web `surface`, which starts
with `/` and keeps its route form: `key` drops the query string, the fragment and a trailing slash,
keeps the root route as `/`, and writes every route parameter and every segment that looks like an
id, such as `p_p7aantjddf` or `12345`, as `:param`. A signature with an empty field
or a `mismatch` outside the table stays ungrouped and counts as `unsigned`.

## Input and output

The stage writes signatures into `work.json` under `signatures`, keyed `<scenario_id>#<check_id>`:

```json
{
  "signatures": {
    "test-234#3": {
      "surface": "/brand-portal/my-shop/products/:productToken",
      "action": "import",
      "entity": "product",
      "field": "lead_time",
      "mismatch": "wrong_value"
    }
  }
}
```

`key` joins candidates that share a signature into a `signature` group, adds a candidate to a
`link` group when the candidate's signature matches one of the group's members, and merges `link`
groups that share a signature. A new group records its signature under `signature`.
