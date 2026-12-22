package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SHELF_LIFE_V2
import com.faire.catalogs.bulk_products.service.EditableProductAttributeColumn
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.ReadableCell
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class EditableProductAttributeColumnTest {
    private val shelfLifeValues = ProductTaxonomyAttributeValues(
        attribute = ProductTaxonomyAttribute(token = "ta_shelflife", name = "Shelf life"),
        values = listOf(
            ProductTaxonomyAttributeValue(token = "tav_sixmonths", value_ = "6-12 months"),
            ProductTaxonomyAttributeValue(token = "tav_oneyear", value_ = "1 year or more"),
        ),
    )

    @Test
    fun `a blank cell leaves the attribute out when the column keeps values on blank`() {
        val entity = column(keepValueWhenBlank = true).decorate(ProductOrOptionData(), cell(""))

        assertThat(entity.attributes).doesNotContainKey(SHELF_LIFE_V2)
    }

    @Test
    fun `a blank cell clears the attribute by default`() {
        val entity = column(keepValueWhenBlank = false).decorate(ProductOrOptionData(), cell(""))

        assertThat(entity.attributes).containsEntry(SHELF_LIFE_V2, null)
    }

    @Test
    fun `a filled cell sets the matching value when the column keeps values on blank`() {
        val entity = column(keepValueWhenBlank = true).decorate(ProductOrOptionData(), cell("6-12 MONTHS"))

        assertThat(entity.attributes[SHELF_LIFE_V2]?.values?.map { it.token }).containsExactly("tav_sixmonths")
    }

    private fun column(keepValueWhenBlank: Boolean): EditableProductAttributeColumn = EditableProductAttributeColumn(
        columnIndex = 0,
        displayName = "Shelf life",
        identifier = SHELF_LIFE_V2,
        width = null,
        overrideHeaderColor = null,
        productTaxonomyAttributeValues = shelfLifeValues,
        stringTranslator = mockk<StringTranslator>(relaxed = true),
        keepValueWhenBlank = keepValueWhenBlank,
    )

    private fun cell(value: String): ReadableCell<ProductOrOptionData, String> = ReadableCell<ProductOrOptionData, String>(
        columnIndex = 0,
        type = CellType.String,
        value = value,
    ) { entity, _ -> entity }
}
