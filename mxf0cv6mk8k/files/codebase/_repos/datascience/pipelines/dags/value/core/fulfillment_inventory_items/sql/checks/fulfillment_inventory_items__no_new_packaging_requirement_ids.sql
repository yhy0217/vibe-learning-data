-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment

select count_if(packaging_requirement_id not in ('1', '2', '3', '8', '9')) = 0 as check_passes
from raw_shipbob.shipbob_product_variants
where packaging_requirement_id is not null
