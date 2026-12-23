# Area B — Inventory sync

Companion playbook to [../SKILL.md](../SKILL.md); see [../reference.md](../reference.md) for the
full table/column catalog, entity↔table↔file mapping, and query cookbooks. All paths are relative to
repo root.

**How it works**: Inventory sync matches **Shopify available units** to **Faire available units**.
Committed and on-hand units can legitimately differ between the two platforms — only available units
should match. Faire's "committed" reflects open/allocated orders (including unverified-retailer holds),
which is independent of Shopify's committed count.

What governs it: `inventory_sync_enabled` + `inventorySyncMode` (`ALL/ACTIVE/SELECTED_LOCATIONS`) +
`inventorySyncPosLocations`; `shopifySellingMethod` (CASE/MIXED normalizes by `defaultCaseSize`);
`deduct_tester_inventory`. Key tables: `pos_product_options`, `inventory_counts`,
`pos_product_options.track_inventory`. Key code: Shopify→Faire pull/webhooks
`syncpos/shopify/inventory/ShopifyInventoryLevelPullerJob`,
`syncpos/shopify/webhook/ShopifyWebhookInventoryLevel{Update,Disconnect}Job`,
`ShopifyWebhookInventoryItemUpdateJob`; Faire-side compute/push
`link/internal/BrandProductOptionInventoryService`, `faire/brand/sync/inventory/FaireBrandInventoryPusherJob`,
`faire/brand/product_match/PushFaireBrandInventoryForPosOptionsJob`.

Common root causes / hypotheses:

- **Inventory doesn't repopulate after Shopify went positive → null → positive**: a
  `null` inventory level (untracked / disconnected location) may be captured as 0 and not refreshed
  when it goes back positive. Check `track_inventory`, the webhook disconnect job, and the ECL
  timeline of the inventory value; confirm whether a "null"/untracked transition stopped further
  updates.
- **Committed/on-hand units mismatch**: Inventory sync works by matching **Shopify available units**
  to **Faire available units**. Both committed and on-hand units can differ between Shopify and Faire,
  and that's intentional — only available units should match. "Committed" on Faire reflects
  open/allocated orders (including unverified-retailer holds up to ~30 days), which may differ from
  Shopify's committed units. If available units match but committed/on-hand differ, this is expected
  behavior, not a defect. Check `inventorySyncMode`/locations and `defaultCaseSize` normalization
  if available units are mismatched.
  (See: [#incident-20260112-shopify-inventory-syncing-to-on-hand-inventory-instead-of-avai](https://faire-wholesale.slack.com/archives/incident-20260112-shopify-inventory-syncing-to-on-hand-inventory-instead-of-avai))
- Counts off by a case multiple → `shopifySellingMethod = CASE/MIXED` + `defaultCaseSize`.
- Location scoping → `inventorySyncMode = SELECTED_LOCATIONS` with the wrong locations.
