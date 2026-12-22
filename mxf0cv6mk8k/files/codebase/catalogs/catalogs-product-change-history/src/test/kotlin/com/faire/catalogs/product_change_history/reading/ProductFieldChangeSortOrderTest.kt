package com.faire.catalogs.product_change_history.reading

import com.faire.catalogs.product_change_history.service.reading.ProductFieldChangeSortOrder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.InventoryLocation
import com.faire.proto.data.ProductFieldChange
import com.faire.proto.data.ProductFieldChange.FieldType
import com.faire.proto.data.ProductFieldChange.FieldType.FIELD_TYPE_UNKNOWN
import com.faire.proto.data.ProductFieldChange.FieldType.LIFECYCLE_STATE
import com.faire.proto.data.ProductFieldChange.FieldType.ON_HAND_INVENTORY
import com.faire.proto.data.ProductFieldChange.FieldType.OPTION_LIFECYCLE_STATE
import com.faire.proto.data.ProductFieldChange.FieldType.RETAIL_PRICE
import com.faire.proto.data.ProductFieldChange.FieldType.WHOLESALE_PRICE
import com.faire.proto.data.ProductFieldChange.InventoryLocationDetails
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class ProductFieldChangeSortOrderTest {
    @ParameterizedTest
    @EnumSource(FieldType::class)
    fun `all field types except UNKNOWN have explicit sort order`(fieldType: FieldType) {
        val sortKey = ProductFieldChangeSortOrder.fieldTypeSortKey(fieldType)
        if (fieldType == FIELD_TYPE_UNKNOWN) {
            assertThat(sortKey).isEqualTo(Int.MAX_VALUE)
        } else {
            assertThat(sortKey).isNotEqualTo(Int.MAX_VALUE)
        }
    }

    @Test
    fun `sort order contains no duplicate entries`() {
        val allFieldTypes = FieldType.entries.filterNot { it == FIELD_TYPE_UNKNOWN }
        val sortKeys = allFieldTypes.map { ProductFieldChangeSortOrder.fieldTypeSortKey(it) }
        val uniqueSortKeys = sortKeys.toSet()

        assertThat(sortKeys.size).isEqualTo(uniqueSortKeys.size)
    }

    @Test
    fun `sort order indices are sequential starting from 0`() {
        val allFieldTypes = FieldType.entries.filterNot { it == FIELD_TYPE_UNKNOWN }
        val sortKeys = allFieldTypes.map { ProductFieldChangeSortOrder.fieldTypeSortKey(it) }.sorted()
        val expectedIndices = allFieldTypes.indices.toList()

        assertThat(sortKeys).isEqualTo(expectedIndices)
    }

    @Test
    fun `optionGroupedComparator sorts product-level fields before option-level fields`() {
        val changes = listOf(
            createFieldChange(WHOLESALE_PRICE, "opt_token_1"),
            createFieldChange(LIFECYCLE_STATE, null),
            createFieldChange(RETAIL_PRICE, "opt_token_2"),
        )

        val sorted = changes.sortedWith(ProductFieldChangeSortOrder.optionGroupedComparator())

        // Product-level field should come first
        assertThat(sorted[0].fieldType).isEqualTo(LIFECYCLE_STATE)
        assertThat(sorted[0].optionDetails).isNull()
        // Option-level fields should come after
        assertThat(sorted[1].fieldType).isEqualTo(WHOLESALE_PRICE)
        assertThat(sorted[1].optionDetails!!.optionToken).isEqualTo("opt_token_1")
        assertThat(sorted[2].fieldType).isEqualTo(RETAIL_PRICE)
        assertThat(sorted[2].optionDetails!!.optionToken).isEqualTo("opt_token_2")
    }

    @Test
    fun `optionGroupedComparator sorts by field type priority for same option token`() {
        val optionToken = "opt_token_1"
        val changes = listOf(
            createFieldChange(ON_HAND_INVENTORY, optionToken),
            createFieldChange(OPTION_LIFECYCLE_STATE, optionToken),
            createFieldChange(WHOLESALE_PRICE, optionToken),
            createFieldChange(RETAIL_PRICE, optionToken),
        )

        val sorted = changes.sortedWith(ProductFieldChangeSortOrder.optionGroupedComparator())

        // Should be sorted by field type priority
        assertThat(sorted.map { it.fieldType }).containsExactly(
            OPTION_LIFECYCLE_STATE,
            WHOLESALE_PRICE,
            RETAIL_PRICE,
            ON_HAND_INVENTORY,
        )
    }

    @Test
    fun `optionGroupedComparator sorts by option token first, then by field type`() {
        val changes = listOf(
            createFieldChange(RETAIL_PRICE, "opt_token_2"),
            createFieldChange(LIFECYCLE_STATE, null),
            createFieldChange(WHOLESALE_PRICE, "opt_token_1"),
            createFieldChange(ON_HAND_INVENTORY, "opt_token_1"),
            createFieldChange(OPTION_LIFECYCLE_STATE, "opt_token_2"),
        )

        val sorted = changes.sortedWith(ProductFieldChangeSortOrder.optionGroupedComparator())

        // Product-level fields (null optionToken) first
        assertThat(sorted[0].fieldType).isEqualTo(LIFECYCLE_STATE)
        assertThat(sorted[0].optionDetails).isNull()

        // Then opt_token_1 fields sorted by field type priority
        assertThat(sorted[1].fieldType).isEqualTo(WHOLESALE_PRICE)
        assertThat(sorted[1].optionDetails!!.optionToken).isEqualTo("opt_token_1")
        assertThat(sorted[2].fieldType).isEqualTo(ON_HAND_INVENTORY)
        assertThat(sorted[2].optionDetails!!.optionToken).isEqualTo("opt_token_1")

        // Then opt_token_2 fields sorted by field type priority
        assertThat(sorted[3].fieldType).isEqualTo(OPTION_LIFECYCLE_STATE)
        assertThat(sorted[3].optionDetails!!.optionToken).isEqualTo("opt_token_2")
        assertThat(sorted[4].fieldType).isEqualTo(RETAIL_PRICE)
        assertThat(sorted[4].optionDetails!!.optionToken).isEqualTo("opt_token_2")
    }

    @Test
    fun `optionGroupedComparator sorts on-hand changes of the same option by location`() {
        val optionToken = "opt_token_1"
        val changes = listOf(
            createFieldChange(ON_HAND_INVENTORY, optionToken).copy(
                inventoryLocation = InventoryLocationDetails(managedBy = InventoryLocation.ManagedBy.FAIRE),
            ),
            createFieldChange(ON_HAND_INVENTORY, optionToken).copy(
                inventoryLocation = InventoryLocationDetails(managedBy = InventoryLocation.ManagedBy.BRAND),
            ),
        )

        val sorted = changes.sortedWith(ProductFieldChangeSortOrder.optionGroupedComparator())

        assertThat(sorted.map { it.inventoryLocation?.managedBy })
            .containsExactly(InventoryLocation.ManagedBy.BRAND, InventoryLocation.ManagedBy.FAIRE)
    }

    @Test
    fun `optionGroupedComparator handles all product-level fields with null option token`() {
        val changes = listOf(
            createFieldChange(WHOLESALE_PRICE, null),
            createFieldChange(LIFECYCLE_STATE, null),
            createFieldChange(RETAIL_PRICE, null),
        )

        val sorted = changes.sortedWith(ProductFieldChangeSortOrder.optionGroupedComparator())

        assertThat(sorted[0].fieldType).isEqualTo(LIFECYCLE_STATE)
        assertThat(sorted[1].fieldType).isEqualTo(WHOLESALE_PRICE)
        assertThat(sorted[2].fieldType).isEqualTo(RETAIL_PRICE)
    }

    @Test
    fun `optionGroupedComparator sorts option tokens lexicographically`() {
        val changes = listOf(
            createFieldChange(WHOLESALE_PRICE, "opt_token_z"),
            createFieldChange(WHOLESALE_PRICE, "opt_token_a"),
            createFieldChange(WHOLESALE_PRICE, "opt_token_m"),
        )

        val sorted = changes.sortedWith(ProductFieldChangeSortOrder.optionGroupedComparator())

        assertThat(sorted.map { it.optionDetails!!.optionToken }).containsExactly(
            "opt_token_a",
            "opt_token_m",
            "opt_token_z",
        )
    }

    private fun createFieldChange(fieldType: FieldType, optionToken: String?): ProductFieldChange {
        val productOptionDetails = optionToken?.let { token ->
            ProductFieldChange.ProductOptionDetails(
                optionToken = token,
            )
        }

        return ProductFieldChange(
            fieldType = fieldType,
            optionDetails = productOptionDetails,
        )
    }
}
