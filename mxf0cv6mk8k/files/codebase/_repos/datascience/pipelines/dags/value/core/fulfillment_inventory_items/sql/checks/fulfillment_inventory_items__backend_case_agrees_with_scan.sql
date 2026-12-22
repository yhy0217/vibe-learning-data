-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment

-- Regression alarm for the backend ShipBob measurements sync: where a brand has
-- both MEASUREMENTS_SYNC and PRODUCT_SYNC on, the backend case measurement of a
-- vendor-matched, live, Cubiscanned option should equal the ShipBob scan in fai_*.
-- The sync never writes regex-only or soft-deleted options, so those are out of
-- scope. 12,593 / 12,643 (99.6%) agree on 2026-10-05; the rest are long-stale
-- unsynced items. The 99% floor leaves room for scans that reach fai_* a day
-- before the backend sync writes them.
with synced_brands as (
    select brand_token
    from shipping.fulfillment_sync_settings
    where fulfillment_vendor = 'SHIPBOB'
        and config_type in ('MEASUREMENTS_SYNC', 'PRODUCT_SYNC')
        and enabled
    group by 1
    having count(distinct config_type) = 2
)

select count(1) > 0
   and count_if(
           abs(ii.brand_case_length_in - ii.fai_length_in) <= 0.01
           and abs(ii.brand_case_width_in - ii.fai_width_in) <= 0.01
           and abs(ii.brand_case_height_in - ii.fai_height_in) <= 0.01
           and abs(ii.brand_case_weight_oz - ii.fai_weight_oz) <= 0.01
       ) >= 0.99 * count(1) as check_passes
from core_value.fulfillment_inventory_items ii
    join shipping.fulfillment_product_vendor_matches vm
        on vm.vendor_inventory_id = ii.shipbob_inventory_id
    join production.product_options po
        on po.token = vm.product_option_token
    join synced_brands sb
        on sb.brand_token = po.brand_token
where vm.fulfillment_vendor = 'SHIPBOB'
    and not vm.is_deleted
    and po.state <> 'DELETED'
    and ii.is_dimension_validated
    and ii.dimension_source = 'ShipbobScan'
    and ii.brand_case_length_in is not null
    and ii.brand_case_width_in is not null
    and ii.brand_case_height_in is not null
    and ii.brand_case_weight_oz is not null
