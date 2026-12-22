package com.faire.catalogs.product_change_history.service.reading.parsers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.data.ProductFieldChange.FieldType
import com.faire.proto.data.ProductFieldChange.FieldType.BACKORDERED_UNTIL_DATE
import com.faire.proto.data.ProductFieldChange.FieldType.LIFECYCLE_STATE
import com.faire.proto.data.ProductFieldChange.FieldType.ON_HAND_INVENTORY
import com.faire.proto.data.ProductFieldChange.FieldType.OPTION_LIFECYCLE_STATE
import com.faire.proto.data.ProductFieldChange.FieldType.RETAIL_PRICE
import com.faire.proto.data.ProductFieldChange.FieldType.WHOLESALE_PRICE

@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class FieldValueParserModule : KAbstractModule() {
    override fun configure() {
        newMapBinder<FieldType, FieldValueParser>().apply {
            addBinding(LIFECYCLE_STATE).to<LifecycleStateFieldParser>()
            addBinding(OPTION_LIFECYCLE_STATE).to<LifecycleStateFieldParser>()
            addBinding(RETAIL_PRICE).to<PriceFieldParser>()
            addBinding(WHOLESALE_PRICE).to<PriceFieldParser>()
            addBinding(ON_HAND_INVENTORY).to<InventoryQuantityFieldParser>()
            addBinding(BACKORDERED_UNTIL_DATE).to<DateTimeFieldParser>()
        }
    }
}
