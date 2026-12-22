-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment

-- Guards product_option_token on active ShipBob vendor matches:
-- 1. The overlap is non-empty.
-- 2. The published column equals the vendor match on every row updated more than 24 hours
--    before _inserted_at (matching wait_for_vendor_matches so a late-replicated match
--    landing between rebuild and this check cannot fail a clean run, while a bulk update
--    never empties the overlap).
-- 3. Whenever a ShipBob SKU carries a po_* token, it never conflicts with the vendor match.
-- 4. At least 99% of matched rows still carry a matching po_* token in SKU, absorbing
--    isolated brand SKU renames while catching systemic SKU/regex drift.
with matched as (
    select
          ii.product_option_token
        , vm.product_option_token                              as vm_product_option_token
        , regexp_substr(ii.sku, 'po_[a-zA-Z0-9]+')             as sku_product_option_token
        , vm.updated_at < dateadd('hour', -24, ii._inserted_at) as is_before_sync_window
    from core_value.fulfillment_inventory_items ii
        join shipping.fulfillment_product_vendor_matches vm
            on vm.vendor_inventory_id = ii.shipbob_inventory_id
    where vm.fulfillment_vendor = 'SHIPBOB'
        and not vm.is_deleted
        and vm.product_option_token is not null
)

select count(1) > 0
   and count_if(
           is_before_sync_window
           and product_option_token is distinct from vm_product_option_token
       ) = 0
   and count_if(
           sku_product_option_token is not null
           and sku_product_option_token <> vm_product_option_token
       ) = 0
   and count_if(sku_product_option_token = vm_product_option_token) >= 0.99 * count(1) as check_passes
from matched
