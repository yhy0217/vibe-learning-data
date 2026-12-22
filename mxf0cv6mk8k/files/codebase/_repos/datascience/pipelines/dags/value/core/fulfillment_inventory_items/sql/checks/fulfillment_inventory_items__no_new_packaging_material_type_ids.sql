-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment

select count_if(packaging_material_type_id not in ('1', '2', '3', '6', '8')) = 0 as check_passes
from raw_shipbob.shipbob_product_variants
where packaging_material_type_id is not null
