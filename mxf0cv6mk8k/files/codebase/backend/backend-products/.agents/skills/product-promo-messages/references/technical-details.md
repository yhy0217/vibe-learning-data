# PDP promo paths and checks

## Route selection

| Decision                 | Setting and behavior                                                                                                                                                                                                                                                                                                                           |
| ------------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Retailer client cutover  | `MIGRATE_PRODUCT_DETAIL_PAGE_TO_LAYOUT_SERVICE_261016` selects both extracted PDP reads. Enable both public Layout endpoints before testing this path.                                                                                                                                                                                         |
| Public promo endpoint    | `ENABLE_PRODUCT_PROMO_MESSAGES_LAYOUT_260727` gates `GET /api/v3/layout/product-promo-messages/{product_token}` in `GetProductPromoMessagesAction`. An off setting or missing session returns an empty response.                                                                                                                               |
| Monolith shadow sampling | `SHADOW_READ_LAYOUT_SERVICE_PRODUCT_PROMO_MESSAGES_260921` controls comparison. `GET /api/product/{product_token}/product-promo-messages` calls `ProductPromoMessagesCaller`; `ShadowReadProductPromoMessagesCaller` returns the monolith response while comparing Layout. Layout's `fetchForBackendCaller` bypasses the public endpoint gate. |

The other public endpoint required for client cutover uses `ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630`.
For monolith promo requests, `RealProductPromoMessagesApi` resolves the session, retailer, product's owning brand, and optional
`option_token`; the monolith response generator uses those inputs. `option_token` is read as a string, and a
value that is not a product option token, such as the `pc_` prepack token the PDP sends when a prepack is
selected, is treated as absent rather than rejected. The Layout public route accepts `option_token`,
and the monolith forwards the selected option and client platform to Layout over RPC. The shadow comparator compares
`marginFlag` on both responses, along with `headerTagBadges` and the full `promoMessages`, including exclusivity entries.

## Banner and badge assembly

`RealProductPromoMessagesResponseGenerator` (monolith) and `ProductPromoMessagesResponseAssembler` (Layout)
request the direct response. `PdpHeaderTagBadgesFetcher` runs the separate badge graph, which owns
`ProductPromoMessagesProducer`; the core product payload graph does not run that producer.

| Caller                 | `hideBrandPromoFreeShipping` | `suppressBannersUnderAboveTheFoldRedesign` | `includeBrandPromoModalInfo` |
| ---------------------- | ---------------------------- | ------------------------------------------ | ---------------------------- |
| Direct promo response  | `false`                      | `true`                                     | `true`                       |
| Header tag badge graph | `true`                       | `false`                                    | `false`                      |

Keep the same resolved brand and retailer across both calls. Do not combine them into one call and post-filter:
free-shipping dedup depends on the call inputs and the direct suppression can skip work. The badge producer still
needs the market, brand, or volume-pricing message to build the tag.
`PDP_INFO_HIERARCHY_REDESIGN_ATF_260810` gates badge fetching, producer work, and direct banner suppression.
Keep the fetcher gate so control does not pay for the graph. The test default is on; explicitly pin both arms.

## Data and parity

- The monolith's `RealProductPromoMessagesService` reads active cart data via `CartClient.fetchByToken`.
  Layout's service already uses `CartItemQueries` over replicated `cart_items`; preserve that regional boundary.
  Keep the shared `InsiderFreeShippingDedupResolver` decision consistent across promo assembly, Insider labels,
  and `PdpShippingInformationProducer`; do not recreate promo precedence in each caller.
- Layout emits exclusivity through `LayoutExclusivityInfoTextResolver` and the shared renderer. Active or pending
  states with missing agreement or remaining-spend data omit the message rather than claiming the spend was met.
  The resolver also requires the requested retailer to match the session. A missing replica row is not proof
  the retailer has no agreement.
- Web exclusivity info text is a separate path from the banner response. Both implementations retain the
  `isMobileApp` distinction in message type and pass Faire Source eligibility to the Insider enrollment link.

## Margin flag telemetry

On live reads, when an option qualifies, `GoodMarginFlagMessageGenerator` records experiment assignment and, when the product
token is present, uses `GoodMarginFlagQualifiedRecorder` to emit the server-side PETE event
`product_page-margin_flag_eligible-action_category_other` in both arms. The event carries product and option tokens,
pricing market, option margin percentage, category median margin percentage, gap in percentage points, peer level,
English category name, and whether the flag was returned. Event recording failure does not change the response.
Use experiment assignment records for the bucket: the returned value is also false for unassigned and pretest retailers.
Dark reads evaluate the experiment without recording assignment or the PETE eligibility event.

## How to test

For the extracted public endpoint, run the focused integration test:

```shell
bazel test //layout/src/integrationTest/kotlin/com/faire/layout/actions:get_product_promo_messages_action_test
```

Use `GetProductPromoMessagesActionUnitTest` for public-gate and backend-caller behavior,
`ProductPromoMessagesResponseAssemblerTest` for the Layout response, and
`ShadowReadLayoutServiceCallerAdapterProductPromoMessagesTest` for monolith sampling and comparison.
For changes to shared shipping precedence, check `ProductPromoMessagesFreeShippingDedupComponentTest`.

1. Seed a retailer and a published product from a promo-eligible brand. With ATF off, call the monolith promo route
   with and without `option_token`. Check the legacy banners and that only an eligible selected option can add
   a margin flag. An invalid or unpublished option must not make the endpoint reject the request.
2. With ATF on, call the same route. Check that the replaced banners disappear, that eligible header tags remain,
   and that the same promo is not shown twice. Repeat logged out to ensure retailer-only fields are absent.
3. Enable the Layout promo route and compare its response for the same brand/retailer. For exclusivity edits,
   check native versus web, and include an active or pending agreement with missing spend data. Expect no fabricated
   message and no selected-option margin flag from Layout.
4. Turn the Layout promo gate off: the public Layout response is empty. Force shadow sampling separately and
   check that the monolith response still serves and that the backend caller can read the Layout response.
