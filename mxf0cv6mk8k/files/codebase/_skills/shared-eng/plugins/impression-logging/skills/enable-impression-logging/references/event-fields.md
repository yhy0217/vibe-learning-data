# Client impression event fields

Where surface, container, variant, and join ids live on client events.
Typed and legacy are two families for the same tile; they often do not
share the same container string. Pair them by data fetch id (request id), then take the
distinct values you see. Do not require proto same-name.

Sources (do not re-fetch to restate this file):

- [Product Impression Standardization: FE Data Schema](https://app.notion.com/p/2172efb5c25a80568ec5cfe2079d3653)
- [Product Tile Click and Impression Revamp: Phase 2](https://app.notion.com/p/38e760e8959749a0a4db905a24e8b134)

Kinesis: `ANALYTICS.KINESIS.VIEWPORT_IMPRESSIONS` and `EVENTS`. PETE still
stores typed payloads as a `PARAMETERS` array.

## Meanings

| Context                 | Means                                                                  |
| ----------------------- | ---------------------------------------------------------------------- |
| Combined placement      | Unique id for a container; surface and container packed into one value |
| Surface                 | Which page the tile is on                                              |
| Container               | Which slot or carousel on that page                                    |
| Container variant       | Optional sub-flavor of that container                                  |
| Surface variant (token) | Surface-specific identifier                                            |
| Page view               | All tiles from one page load                                           |
| Request / data fetch    | Backend call that returned this tile                                   |
| Impression / candidate  | This tile instance in that response                                    |

## Legacy name to typed name

| Meaning                       | Legacy name                                                                    | Typed name                                                      |
| ----------------------------- | ------------------------------------------------------------------------------ | --------------------------------------------------------------- |
| Combined surface+container id | `Context` (`PARAMETERS[0]`)                                                    | No single typed field; later split into `surface` + `container` |
| Surface                       | `screenContext`                                                                | `surface` (`Surface` enum)                                      |
| Container                     | `containerContext` (PETE); `screen_container` was the old typed parameter name | `container` / `surface_container` / `product_surface_container` |
| Container variant             | Native `Context` part 2; SDUI last pipe when present                           | `container_variant` / `product_container_variant`               |
| Surface variant               | `token`                                                                        | `surface_variant`                                               |
| Request                       | `RequestId` / `request_id`                                                     | `data_fetch_id` (list; join on the first id)                    |
| Impression                    | `ImpressionId` / `impression_id`                                               | `data_fetch_candidate_id`                                       |
| Page view                     | none                                                                           | `surface_view_id` (frontend UUID; wider than one fetch)         |

SDUI legacy `containerContext` is often the layout slug, not the typed
enum. Pair families by `data_fetch_id[0]` = legacy `RequestId`. There is
no legacy `surface_view_id`.

## Typed slots

`PARAMETERS[0]` is surface. `PARAMETERS[1]` is the event JSON (one
string). `PARAMETERS[2]` is **surface variant** (the old token), not
container variant. SDUI and native use the same typed slots and enums.

Container is not its own PETE slot. It sits in that JSON under a nested
object `product_container_definition` (container + variant together).
`product_surface_container` is the `ProductSurfaceContainer` enum inside
it. Dot notation means JSON keys, not a table column. A product payload
looks like:

```json
{
  "product_container_definition": {
    "product_surface_container": "<CONTAINER>",
    "product_container_variant": "<VARIANT>"
  },
  "data_fetch_id": ["<ID>"],
  "data_fetch_candidate_id": "<ID>",
  "surface_view_id": "<UUID>"
}
```

| Meaning                | Who fills it                                                                                                                          | Typed field                                    | Kinesis                                                                        |
| ---------------------- | ------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------- | ------------------------------------------------------------------------------ |
| Surface                | Client                                                                                                                                | `surface`                                      | `PARAMETERS[0]`                                                                |
| Container              | Client. SDUI forwards the layout response; native hardcodes the enum. Null is a gap.                                                  | `container` (`ProductSurfaceContainer`)        | JSON `PARAMETERS[1]`: `product_container_definition.product_surface_container` |
| Container variant      | Client. SDUI from layout `componentVariant`; native hardcoded or EMPTY. EMPTY means none; UNKNOWN means resolution failed. Not `[2]`. | `containerVariant` (`ProductContainerVariant`) | JSON `PARAMETERS[1]`: `product_container_definition.product_container_variant` |
| Surface variant        | Client. Surface-specific token, or empty.                                                                                             | `surface_variant` (oneOf)                      | `PARAMETERS[2]`                                                                |
| Request / data fetch   | Backend response                                                                                                                      | `data_fetch_id`                                | JSON `PARAMETERS[1]`: `data_fetch_id` (list)                                   |
| Impression / candidate | Backend response — this tile in that payload                                                                                          | `data_fetch_candidate_id`                      | JSON `PARAMETERS[1]`: `data_fetch_candidate_id`                                |
| Page view              | Frontend UUID for the page load                                                                                                       | `surface_view_id`                              | JSON `PARAMETERS[1]`: `surface_view_id`                                        |

Brand tiles use `brand_container_definition.brand_surface_container` in
the same JSON slot. Brand has no legacy container enum.

Filter typed product JSON with `CONTAINS` on the exact key and value. Do
not `LIKE` (`_` is a wildcard).

Typed event keys (product). Container is on every key. The number is
the proto field tag, not a PETE `PARAMETERS` index. The value is still
in JSON `PARAMETERS[1]` (`product_container_definition.product_surface_container`).

| Event key                                           | Replaces                                       | Table                  | Proto tag (not PETE) |
| --------------------------------------------------- | ---------------------------------------------- | ---------------------- | -------------------- |
| `product_tile-client_product_impression_enter-view` | `product_tile-tile-view`                       | `VIEWPORT_IMPRESSIONS` | `container` tag 7    |
| `product_tile-client_product_impression_dwell-view` | none (new)                                     | `VIEWPORT_IMPRESSIONS` | `container` tag 6    |
| `product_tile-client_product_impression_leave-view` | none (new)                                     | `VIEWPORT_IMPRESSIONS` | `container` tag 6    |
| `product_tile-product_click-click`                  | `product_tile-product-click`                   | `EVENTS`               | `container` tag 5    |
| `product_tile-product_quick_add-click`              | quantity-picker expand / choose-options clicks | `EVENTS`               | `container` tag 5    |
| `product_tile-product_save_to_board-click`          | `product_tile-heart-click`                     | `EVENTS`               | `container` tag 5    |
| `product_tile-product_brand-click`                  | `product_tile-brand_name-click`                | `EVENTS`               | `container` tag 5    |

## Legacy `containerContext`

| Tile origin     | Value                                                                                                                       |
| --------------- | --------------------------------------------------------------------------------------------------------------------------- |
| SDUI            | Server `categoryUniqueIdentifier` (layout slug). Not required to match `ProductTileContainer` or `ProductSurfaceContainer`. |
| Layout element  | `onClickEventName` cast to `ProductTileScreenContainer`                                                                     |
| Everything else | Constant from `ProductTileScreenContainer`                                                                                  |

## Piped `Context` on `PARAMETERS[0]`

Legacy `Context` is a unique identifier for each container: surface and
container in one value (`ProductTileContainer`). Separate `screenContext`
(surface) and `containerContext` (container) were added later; typed
events keep those as two fields. Do not treat `[0]` as container-only, and
do not confuse it with typed `PARAMETERS[0]` (surface).

Split on `|`. Native vs SDUI then differ. Phase 2 still logs the later
surface and container slots; do not ignore `[0]` when resolving the
counterpart.

| Origin         | Shape                                          | Part 1                                              | Part 2                                                    | Part 3 (optional)            |
| -------------- | ---------------------------------------------- | --------------------------------------------------- | --------------------------------------------------------- | ---------------------------- |
| Native         | `surface+container\|variant`                   | Combined id (`ProductTileContainer`)                | Variant                                                   | —                            |
| SDUI (correct) | `…_LAYOUT_ELEMENT\|<ContainerName>\|<variant>` | Layout-element enum (name ends in `LAYOUT_ELEMENT`) | Container name (layout slug / `categoryUniqueIdentifier`) | Variant, if the tile has one |

Some existing SDUI events put the container in the second or third part,
and the variant in the second or last part, depending on the event. The
intended form is always layout-element enum, then container name, then
optional variant. Extra pipes after a native combined id are variant or
path segments, not a layout-element container.

## Legacy event indices

Shared prefix: `Context` `[0]`, `RequestId` `[1]`, product `[2]`,
`promotedBy` `[3]`. Tile-view inserts visibility/dwell before
`ImpressionId`, so that id is not in the same slot as clicks.

| Event key                                                   | `RequestId` | `ImpressionId` | `screenContext` | `containerContext` | `token` |
| ----------------------------------------------------------- | ----------- | -------------- | --------------- | ------------------ | ------- |
| `product_tile-tile-view`                                    | `[1]`       | `[6]`          | `[7]`           | `[8]`              | `[9]`   |
| `product_tile-product-click`                                | `[1]`       | `[4]`          | `[5]`           | `[6]`              | `[7]`   |
| `product_tile-middle-click`                                 | `[1]`       | `[4]`          | `[5]`           | `[6]`              | `[7]`   |
| `product_tile-right-click`                                  | `[1]`       | `[4]`          | `[5]`           | `[6]`              | `[7]`   |
| `product_tile-quantity_picker_expand-click`                 | `[1]`       | `[4]`          | `[5]`           | `[6]`              | `[7]`   |
| `product_tile-quantity_picker_choose_options-click`         | `[1]`       | `[4]`          | `[5]`           | `[6]`              | `[7]`   |
| `product_tile-brand_name-click`                             | `[1]`       | `[4]`          | `[5]`           | `[6]`              | `[7]`   |
| `product_tile-heart-click`                                  | `[1]`       | `[4]`          | `[5]`           | `[6]`              | `[7]`   |
| `product_tile-quick_add_update_quantity-submit`             | `[1]`       | `[4]`          | `[6]`           | `[7]`              | `[8]`   |
| `product_tile-choose_options_quantity_update_button-submit` | `[1]`       | `[4]`          | `[6]`           | `[7]`              | `[8]`   |
| `boards-product_save_to_board-submit`                       | `[1]`       | `[4]`          | `[6]`           | `[7]`              | `[8]`   |
| `boards-product_remove_from_board-submit`                   | `[1]`       | `[4]`          | `[6]`           | `[7]`              | `[8]`   |

Presence pairing: take the legacy container from tile-view
`containerContext` (`PARAMETERS[8]`), not click `containerContext`. Join
families by data fetch id (request id): typed `data_fetch_id[0]` =
legacy `RequestId` (`PARAMETERS[1]`). Do not join `[8]` to `data_fetch_id`.

Submit keys in the table still have `containerContext`; required-fields
copies of `catch_all_legacy_product_events_have_required_fields.sql` filter
those keys on surface only. Do not add `PARAMETERS[7] = <CONTAINER>` there.

## Backend (not in the FE schemas)

`PRODUCT_IMPRESSIONS.product_surface_container` /
`BRAND_IMPRESSIONS.brand_surface_container` are the typed container at
request time. `container_name` is the legacy column and is often null on
new product rows. `path` is the recording path, not an enum.
`IMPRESSION_REQUESTS` has no container column; join it by `request_id`.
Not logged for impersonating employees.
