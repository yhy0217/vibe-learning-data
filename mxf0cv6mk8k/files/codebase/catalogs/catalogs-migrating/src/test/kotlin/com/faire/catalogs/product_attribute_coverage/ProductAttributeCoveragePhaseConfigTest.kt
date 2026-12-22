package com.faire.catalogs.product_attribute_coverage

import com.faire.catalogs.product_attribute_coverage.ProductAttributeCoveragePhaseConfig.Companion.TOO_MANY_PRODUCTS_THRESHOLD
import com.faire.catalogs.product_attribute_coverage.ProductAttributeCoveragePhaseConfig.Companion.TRANSLATION_KEY_PREFIX
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.NoopStringTranslator
import com.faire.proto.product.ProductAttributeCoveragePhase
import com.faire.retailers.pos.internal.GetActiveMatchedShopifyOptionsMissingProductAttributeSummaryRequest.ProductAttribute
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val BELOW_THRESHOLD_COUNT = TOO_MANY_PRODUCTS_THRESHOLD - 1
private const val ABOVE_THRESHOLD_COUNT = TOO_MANY_PRODUCTS_THRESHOLD + 1

@TagProductArea(ProductArea.FAIRE_PLUS)
internal class ProductAttributeCoveragePhaseConfigTest {

    private val stringTranslator = NoopStringTranslator()

    private val missingGtinConfig = ProductAttributeCoveragePhaseConfig.fromPhase(ProductAttributeCoveragePhase.MISSING_GTIN)

    private val missingKeyAttributesConfig = ProductAttributeCoveragePhaseConfig.fromPhase(
        ProductAttributeCoveragePhase.MISSING_KEY_ATTRIBUTES,
    )

    private val completeConfig = ProductAttributeCoveragePhaseConfig.fromPhase(ProductAttributeCoveragePhase.COMPLETE)

    @Test
    fun `fromPhase returns config for MISSING_GTIN phase`() {
        val config = ProductAttributeCoveragePhaseConfig.fromPhase(ProductAttributeCoveragePhase.MISSING_GTIN)
        assertThat(config.phase).isEqualTo(ProductAttributeCoveragePhase.MISSING_GTIN)
    }

    @Test
    fun `fromPhase returns config for MISSING_KEY_ATTRIBUTES phase`() {
        val config = ProductAttributeCoveragePhaseConfig.fromPhase(ProductAttributeCoveragePhase.MISSING_KEY_ATTRIBUTES)
        assertThat(config.phase).isEqualTo(ProductAttributeCoveragePhase.MISSING_KEY_ATTRIBUTES)
    }

    @Test
    fun `fromPhase returns complete config for COMPLETE phase`() {
        val config = ProductAttributeCoveragePhaseConfig.fromPhase(ProductAttributeCoveragePhase.COMPLETE)
        assertThat(config.phase).isEqualTo(ProductAttributeCoveragePhase.COMPLETE)
    }

    @Test
    fun `fromPhase returns complete config for UNKNOWN phase`() {
        val config = ProductAttributeCoveragePhaseConfig.fromPhase(
            ProductAttributeCoveragePhase.PRODUCT_ATTRIBUTE_COVERAGE_PHASE_UNKNOWN,
        )
        assertThat(config.phase).isEqualTo(ProductAttributeCoveragePhase.COMPLETE)
    }

    @Test
    fun `fromPhase returns complete config for NOT_FAIRE_PLUS_BRAND phase`() {
        val config = ProductAttributeCoveragePhaseConfig.fromPhase(ProductAttributeCoveragePhase.NOT_FAIRE_PLUS_BRAND)
        assertThat(config.phase).isEqualTo(ProductAttributeCoveragePhase.COMPLETE)
    }

    @Test
    fun `fromPhase returns complete config for NOT_ENABLED phase`() {
        val config = ProductAttributeCoveragePhaseConfig.fromPhase(ProductAttributeCoveragePhase.NOT_ENABLED)
        assertThat(config.phase).isEqualTo(ProductAttributeCoveragePhase.COMPLETE)
    }

    @Test
    fun `hasManyProductsMissingAttribute returns false when count is null`() {
        val data = summary()
        assertThat(missingGtinConfig.hasManyProductsMissingAttribute(data)).isFalse()
    }

    @Test
    fun `hasManyProductsMissingAttribute returns false when count is at threshold`() {
        val data = summary(totalMissing = TOO_MANY_PRODUCTS_THRESHOLD)
        assertThat(missingGtinConfig.hasManyProductsMissingAttribute(data)).isFalse()
    }

    @Test
    fun `hasManyProductsMissingAttribute returns false when count is below threshold`() {
        val data = summary(totalMissing = BELOW_THRESHOLD_COUNT)
        assertThat(missingGtinConfig.hasManyProductsMissingAttribute(data)).isFalse()
    }

    @Test
    fun `hasManyProductsMissingAttribute returns true when count exceeds threshold`() {
        val data = summary(totalMissing = ABOVE_THRESHOLD_COUNT)
        assertThat(missingGtinConfig.hasManyProductsMissingAttribute(data)).isTrue()
    }

    @Test
    fun `MISSING_GTIN getBannerBodyText returns null when count is null`() {
        val data = summary()
        assertThat(missingGtinConfig.getBannerBodyText(data, stringTranslator)).isNull()
    }

    @Test
    fun `MISSING_GTIN getBannerBodyText returns count-specific text when below threshold`() {
        val data = summary(totalMissing = BELOW_THRESHOLD_COUNT)
        val result = missingGtinConfig.getBannerBodyText(data, stringTranslator)
        assertThat(result).isEqualTo("$TRANSLATION_KEY_PREFIX.banner_body_text.gtin:$BELOW_THRESHOLD_COUNT")
    }

    @Test
    fun `MISSING_GTIN getBannerBodyText returns many-products text when above threshold`() {
        val data = summary(totalMissing = ABOVE_THRESHOLD_COUNT)
        val result = missingGtinConfig.getBannerBodyText(data, stringTranslator)
        assertThat(result).isEqualTo("$TRANSLATION_KEY_PREFIX.banner_body_text.gtin_many_products")
    }

    @Test
    fun `MISSING_GTIN getBulkEditorQueryParameters returns GTIN query`() {
        assertThat(missingGtinConfig.getBulkEditorQueryParameters()).isEqualTo("?GTIN=true&columns=gtin")
    }

    @Test
    fun `MISSING_GTIN getProductAttributesToCheck returns GTIN`() {
        assertThat(missingGtinConfig.getProductAttributesToCheck()).containsExactly(ProductAttribute.GTIN)
    }

    @Test
    fun `MISSING_GTIN getShopifyModalTitle returns gtin title`() {
        assertThat(missingGtinConfig.getShopifyModalTitle(stringTranslator))
            .isEqualTo("$TRANSLATION_KEY_PREFIX.shopify_modal_title.gtin")
    }

    @Test
    fun `MISSING_GTIN getShopifyModalBodyText returns many-products text when above threshold`() {
        val data = summary(totalMissing = ABOVE_THRESHOLD_COUNT, shopifyMissing = ABOVE_THRESHOLD_COUNT)
        val result = missingGtinConfig.getShopifyModalBodyText(data, stringTranslator)
        assertThat(result).isEqualTo("$TRANSLATION_KEY_PREFIX.shopify_modal_body_text.gtin_many_products")
    }

    @Test
    fun `MISSING_GTIN getShopifyModalBodyText returns null when total missing is null`() {
        val data = summary(totalMissing = null)
        assertThat(missingGtinConfig.getShopifyModalBodyText(data, stringTranslator)).isNull()
    }

    @Test
    fun `MISSING_GTIN getShopifyModalBodyText returns null when shopify missing is null`() {
        val data = summary(totalMissing = 10L, shopifyMissing = null)
        assertThat(missingGtinConfig.getShopifyModalBodyText(data, stringTranslator)).isNull()
    }

    @Test
    fun `MISSING_GTIN getShopifyModalBodyText returns all-shopify text when total equals shopify count`() {
        val data = summary(totalMissing = 10L, shopifyMissing = 10L)
        val result = missingGtinConfig.getShopifyModalBodyText(data, stringTranslator)
        assertThat(result).isEqualTo("$TRANSLATION_KEY_PREFIX.shopify_modal_body_text.gtin_all:10")
    }

    @Test
    fun `MISSING_GTIN getShopifyModalBodyText returns mixed text when total differs from shopify count`() {
        val data = summary(totalMissing = 20L, shopifyMissing = 12L)
        val result = missingGtinConfig.getShopifyModalBodyText(data, stringTranslator)
        assertThat(result).isEqualTo("$TRANSLATION_KEY_PREFIX.shopify_modal_body_text.gtin_mixed:20:12")
    }

    @Test
    fun `MISSING_KEY_ATTRIBUTES getBannerBodyText returns key attributes text regardless of count`() {
        val data = summary(totalMissing = 5L)
        assertThat(missingKeyAttributesConfig.getBannerBodyText(data, stringTranslator))
            .isEqualTo("$TRANSLATION_KEY_PREFIX.banner_body_text.key_attributes")
    }

    @Test
    fun `MISSING_KEY_ATTRIBUTES getBulkEditorQueryParameters returns key attributes query`() {
        assertThat(missingKeyAttributesConfig.getBulkEditorQueryParameters())
            .isEqualTo("?useKeyAttributesFlow=true&columns=madeIn&columns=itemMeasurements")
    }

    @Test
    fun `MISSING_KEY_ATTRIBUTES getProductAttributesToCheck returns WEIGHT and COUNTRY_OF_ORIGIN`() {
        assertThat(missingKeyAttributesConfig.getProductAttributesToCheck())
            .containsExactly(ProductAttribute.WEIGHT, ProductAttribute.COUNTRY_OF_ORIGIN)
    }

    @Test
    fun `MISSING_KEY_ATTRIBUTES getShopifyModalTitle returns key attributes title`() {
        assertThat(missingKeyAttributesConfig.getShopifyModalTitle(stringTranslator))
            .isEqualTo("$TRANSLATION_KEY_PREFIX.shopify_modal_title.key_attributes")
    }

    @Test
    fun `MISSING_KEY_ATTRIBUTES getShopifyModalBodyText returns all text when above threshold`() {
        val data = summary(totalMissing = ABOVE_THRESHOLD_COUNT, shopifyMissing = ABOVE_THRESHOLD_COUNT - 1)
        val result = missingKeyAttributesConfig.getShopifyModalBodyText(data, stringTranslator)
        assertThat(result).isEqualTo("$TRANSLATION_KEY_PREFIX.shopify_modal_body_text.key_attributes_all")
    }

    @Test
    fun `MISSING_KEY_ATTRIBUTES getShopifyModalBodyText returns null when total missing is null`() {
        val data = summary(totalMissing = null)
        assertThat(missingKeyAttributesConfig.getShopifyModalBodyText(data, stringTranslator)).isNull()
    }

    @Test
    fun `MISSING_KEY_ATTRIBUTES getShopifyModalBodyText returns null when shopify missing is null`() {
        val data = summary(totalMissing = 10L, shopifyMissing = null)
        assertThat(missingKeyAttributesConfig.getShopifyModalBodyText(data, stringTranslator)).isNull()
    }

    @Test
    fun `MISSING_KEY_ATTRIBUTES getShopifyModalBodyText returns all text when total equals shopify count`() {
        val data = summary(totalMissing = 10L, shopifyMissing = 10L)
        val result = missingKeyAttributesConfig.getShopifyModalBodyText(data, stringTranslator)
        assertThat(result).isEqualTo("$TRANSLATION_KEY_PREFIX.shopify_modal_body_text.key_attributes_all")
    }

    @Test
    fun `MISSING_KEY_ATTRIBUTES getShopifyModalBodyText returns mixed text when total differs from shopify count`() {
        val data = summary(totalMissing = 30L, shopifyMissing = 20L)
        val result = missingKeyAttributesConfig.getShopifyModalBodyText(data, stringTranslator)
        assertThat(result).isEqualTo("$TRANSLATION_KEY_PREFIX.shopify_modal_body_text.key_attributes_mixed:20")
    }

    @Test
    fun `COMPLETE getBannerBodyText returns null`() {
        assertThat(completeConfig.getBannerBodyText(summary(), stringTranslator)).isNull()
    }

    @Test
    fun `COMPLETE getBulkEditorQueryParameters returns null`() {
        assertThat(completeConfig.getBulkEditorQueryParameters()).isNull()
    }

    @Test
    fun `COMPLETE getProductAttributesToCheck returns empty list`() {
        assertThat(completeConfig.getProductAttributesToCheck()).isEmpty()
    }

    @Test
    fun `COMPLETE getShopifyModalTitle returns null`() {
        assertThat(completeConfig.getShopifyModalTitle(stringTranslator)).isNull()
    }

    @Test
    fun `COMPLETE getShopifyModalBodyText returns null`() {
        assertThat(completeConfig.getShopifyModalBodyText(summary(), stringTranslator)).isNull()
    }

    private fun summary(
        totalMissing: Long? = null,
        shopifyMissing: Long? = null,
    ): ProductAttributeCoverageSummary = ProductAttributeCoverageSummary(
        phase = ProductAttributeCoveragePhase.COMPLETE,
        numOfActiveProductOptionsMissingKeyAttributes = totalMissing,
        numOfActiveShopifyProductOptionsMissingKeyAttribute = shopifyMissing,
    )
}
