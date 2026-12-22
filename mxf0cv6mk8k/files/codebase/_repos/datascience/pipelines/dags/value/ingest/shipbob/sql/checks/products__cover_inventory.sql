-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment

-- Products is the only source of is-fragile, at ~95% coverage (5.1% unmatched on
-- 2026-09-17); 10% is the tolerance before the flag is mostly null. The vintage
-- equality catches one TaskGroup skipping while the other rebuilds, which would
-- leave the two tables a catalog generation apart.
with coverage as (
    select
          count(*)                            as inventory_rows
        , count_if(pv.inventory_id is null)   as unmatched_rows
    from __SCHEMA__.shipbob_inventory i
        left join (
            select distinct inventory_id
            from __SCHEMA__.shipbob_product_variants
        ) pv
            on i.inventory_id = pv.inventory_id
),
vintage as (
    select
          (select max(_inserted_at) from __SCHEMA__.shipbob_inventory)        as inventory_loaded_at
        , (select max(_inserted_at) from __SCHEMA__.shipbob_product_variants) as variants_loaded_at
)
select
      coalesce(c.unmatched_rows / nullif(c.inventory_rows, 0), 0) <= 0.10
  and v.inventory_loaded_at = v.variants_loaded_at
from coverage c
    cross join vintage v
