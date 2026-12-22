package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOMIZATION_INPUT_LIMIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOMIZATION_INSTRUCTIONS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOM_FIELD_1_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOM_FIELD_3_OPTIONS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOM_FIELD_5_CHARACTER_LIMIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOM_LEAD_TIME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.Companion.CUSTOMIZATION_GROUP_COUNT
import com.faire.catalogs.bulk_products.service.CustomizationGroupColumns
import com.faire.catalogs.bulk_products.service.CustomizationGroupField
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class CustomizationGroupColumnsTest {
    @Test
    fun `every group has one identifier per field`() {
        val columns = CustomizationGroupColumns.identifiers.map { CustomizationGroupColumns.columnFor(it)!! }

        with(columns) {
            assertThat(this).hasSize(CUSTOMIZATION_GROUP_COUNT * CustomizationGroupField.entries.size)
            assertThat(this).doesNotHaveDuplicates()
            assertThat(map { it.groupIndex }.distinct()).containsExactlyElementsOf(0 until CUSTOMIZATION_GROUP_COUNT)
        }
    }

    @Test
    fun `identifiers resolve to their group position and field`() {
        with(CustomizationGroupColumns.columnFor(CUSTOM_FIELD_1_NAME)!!) {
            assertThat(groupIndex).isEqualTo(0)
            assertThat(groupNumber).isEqualTo(1)
            assertThat(field).isEqualTo(CustomizationGroupField.NAME)
        }
        with(CustomizationGroupColumns.columnFor(CUSTOM_FIELD_3_OPTIONS)!!) {
            assertThat(groupIndex).isEqualTo(2)
            assertThat(field).isEqualTo(CustomizationGroupField.OPTIONS)
        }
        with(CustomizationGroupColumns.columnFor(CUSTOM_FIELD_5_CHARACTER_LIMIT)!!) {
            assertThat(groupIndex).isEqualTo(4)
            assertThat(field).isEqualTo(CustomizationGroupField.CHAR_LIMIT)
        }
    }

    @Test
    fun `sheet order lists every field of a group before the next group`() {
        val columns = CustomizationGroupColumns.identifiersInSheetOrder.map { CustomizationGroupColumns.columnFor(it)!! }

        with(columns) {
            assertThat(this).containsExactlyInAnyOrderElementsOf(
                CustomizationGroupColumns.identifiers.map { CustomizationGroupColumns.columnFor(it)!! },
            )
            assertThat(map { it.groupIndex }).isSorted()
            assertThat(chunked(CustomizationGroupField.entries.size)).allSatisfy { group ->
                assertThat(group.map { it.field }).containsExactlyElementsOf(CustomizationGroupField.entries)
            }
        }
    }

    @Test
    fun `legacy customization and lead time identifiers are not group columns`() {
        assertThat(CustomizationGroupColumns.columnFor(CUSTOMIZATION_INSTRUCTIONS)).isNull()
        assertThat(CustomizationGroupColumns.columnFor(CUSTOMIZATION_INPUT_LIMIT)).isNull()
        assertThat(CustomizationGroupColumns.columnFor(CUSTOM_LEAD_TIME)).isNull()
    }
}
