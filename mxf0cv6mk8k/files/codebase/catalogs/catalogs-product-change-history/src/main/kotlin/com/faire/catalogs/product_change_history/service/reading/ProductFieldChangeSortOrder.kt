package com.faire.catalogs.product_change_history.service.reading

import com.faire.proto.data.ProductFieldChange
import com.faire.proto.data.ProductFieldChange.FieldType
import com.faire.proto.data.ProductFieldChange.FieldType.BACKORDERED_UNTIL_DATE
import com.faire.proto.data.ProductFieldChange.FieldType.LIFECYCLE_STATE
import com.faire.proto.data.ProductFieldChange.FieldType.ON_HAND_INVENTORY
import com.faire.proto.data.ProductFieldChange.FieldType.OPTION_LIFECYCLE_STATE
import com.faire.proto.data.ProductFieldChange.FieldType.RETAIL_PRICE
import com.faire.proto.data.ProductFieldChange.FieldType.WHOLESALE_PRICE

/**
 * Product field changes are ordered from highest to lowest priority, with product-level changes above
 * option level-changes.
 */
internal object ProductFieldChangeSortOrder {
    private val SORT_ORDER: Map<FieldType, Int> = listOf(
        /** Product-level fields **/
        LIFECYCLE_STATE,
        /** Option-level fields **/
        OPTION_LIFECYCLE_STATE,
        WHOLESALE_PRICE,
        RETAIL_PRICE,
        ON_HAND_INVENTORY,
        BACKORDERED_UNTIL_DATE,
    ).mapIndexed { index, fieldType -> fieldType to index }.toMap()

    fun fieldTypeSortKey(fieldType: FieldType): Int = SORT_ORDER[fieldType] ?: Int.MAX_VALUE

    fun optionGroupedComparator(): Comparator<ProductFieldChange> =
        compareBy<ProductFieldChange, String?>(nullsFirst()) { it.optionDetails?.optionToken }
            .thenBy { fieldTypeSortKey(it.fieldType!!) }
            .thenBy { it.inventoryLocation?.managedBy?.value }
}
