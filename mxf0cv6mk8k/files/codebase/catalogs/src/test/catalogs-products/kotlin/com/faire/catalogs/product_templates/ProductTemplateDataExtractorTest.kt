package com.faire.catalogs.product_templates

import com.faire.catalogs.product_templates.service.ProductTemplateDataExtractor
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.TaxonomyType
import com.faire.proto.data.TemplateField.ATTRIBUTES
import com.faire.proto.data.TemplateField.OPTIONS
import com.faire.proto.data.TemplateField.PRODUCT_TYPE
import com.faire.proto.data.TemplateField.SELLING_METHOD
import com.faire.proto.data.TemplateField.TEMPLATE_PRICE
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class ProductTemplateDataExtractorTest {
    private val taxonomyType = TaxonomyType(token = "tt_123")
    private val attributeValues = listOf(ProductTaxonomyAttributeValues())
    private val variationMap = ProductVariationMap(entries = listOf(ProductVariationMap.Entry(name = "Size")))
    private val prices = listOf(ProductOption.Price(wholesalePrice = FaireMoney(amountCents = 1000, currency = "USD")))
    private val product = BrandProductUpdate(
        taxonomyType = taxonomyType,
        attributeValues = attributeValues,
        variationMap = variationMap,
        unitMultiplier = 12,
        minOrderQuantity = 2,
        perStyleMinOrderQuantity = 6,
        options = listOf(BrandProductOptionUpdate(prices = prices)),
    )

    @Test
    fun `extract only populates the ticked fields`() {
        val data = ProductTemplateDataExtractor.extract(product, listOf(SELLING_METHOD))

        assertThat(data.includedFields).containsExactly(SELLING_METHOD)
        assertThat(data.unitMultiplier).isEqualTo(12)
        assertThat(data.minOrderQuantity).isEqualTo(2)
        assertThat(data.perStyleMinOrderQuantity).isEqualTo(6L)
        assertThat(data.taxonomyType).isNull()
        assertThat(data.attributeValues).isEmpty()
        assertThat(data.variationMap).isNull()
        assertThat(data.prices).isEmpty()
    }

    @Test
    fun `extract populates every v1 field when all are ticked`() {
        val allFields = listOf(PRODUCT_TYPE, ATTRIBUTES, OPTIONS, SELLING_METHOD, TEMPLATE_PRICE)

        val data = ProductTemplateDataExtractor.extract(product, allFields)

        assertThat(data.taxonomyType).isEqualTo(taxonomyType)
        assertThat(data.attributeValues).isEqualTo(attributeValues)
        assertThat(data.variationMap).isEqualTo(variationMap)
        assertThat(data.prices).isEqualTo(prices)
    }

    @Test
    fun `applyFieldMask narrows an existing snapshot down to the new mask`() {
        val fullSnapshot = ProductTemplateDataExtractor.extract(
            product,
            listOf(PRODUCT_TYPE, ATTRIBUTES, OPTIONS, SELLING_METHOD, TEMPLATE_PRICE),
        )

        val narrowed = ProductTemplateDataExtractor.applyFieldMask(fullSnapshot, listOf(PRODUCT_TYPE, ATTRIBUTES))

        assertThat(narrowed.includedFields).containsExactly(PRODUCT_TYPE, ATTRIBUTES)
        assertThat(narrowed.taxonomyType).isEqualTo(taxonomyType)
        assertThat(narrowed.attributeValues).isEqualTo(attributeValues)
        assertThat(narrowed.variationMap).isNull()
        assertThat(narrowed.unitMultiplier).isNull()
        assertThat(narrowed.minOrderQuantity).isNull()
        assertThat(narrowed.perStyleMinOrderQuantity).isNull()
        assertThat(narrowed.prices).isEmpty()
    }
}
