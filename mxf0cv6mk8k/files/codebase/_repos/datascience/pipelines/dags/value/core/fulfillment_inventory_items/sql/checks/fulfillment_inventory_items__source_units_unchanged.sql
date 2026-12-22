-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment

select count_if(dimension_unit is distinct from 'in') = 0
   and count_if(weight_unit is distinct from 'oz') = 0  as check_passes
from raw_shipbob.shipbob_inventory
