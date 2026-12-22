-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment

-- The table drops the backend unit columns and maps each unit to a conversion
-- factor; an unmapped unit would land every brand_* value for that row as null.
select count_if(cm.mass_unit not in ('OUNCES', 'POUNDS', 'KILOGRAMS', 'GRAMS')) = 0
   and count_if(um.mass_unit not in ('OUNCES', 'POUNDS', 'KILOGRAMS', 'GRAMS')) = 0
   and count_if(cm.distance_unit not in ('INCHES', 'CENTIMETERS')) = 0
   and count_if(um.distance_unit not in ('INCHES', 'CENTIMETERS')) = 0 as check_passes
from core_value.fulfillment_inventory_items ii
    join production.product_options po
        on po.token = ii.product_option_token
    left join production.physical_measurements cm
        on cm.id = po.case_measurements_id
    left join production.physical_measurements um
        on um.id = po.physical_measurements_id
