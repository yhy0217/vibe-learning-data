package com.faire.catalogs.product_attribute_coverage

import com.faire.catalogs.product_attribute_coverage.ProductAttributeCoveragePhaseConfig.Companion.TRANSLATION_KEY_PREFIX
import com.faire.localization.StringTranslator
import com.faire.proto.product.ProductAttributeCoveragePhase
import com.faire.retailers.pos.internal.GetActiveMatchedShopifyOptionsMissingProductAttributeSummaryRequest.ProductAttribute
import org.jetbrains.annotations.VisibleForTesting

private const val MANY_PRODUCTS_SUFFIX = "many_products"

sealed interface ProductAttributeCoveragePhaseConfig {
    val phase: ProductAttributeCoveragePhase

    fun getBannerBodyText(
        data: ProductAttributeCoverageSummary,
        stringTranslator: StringTranslator,
    ): String?

    fun getBulkEditorQueryParameters(): String?

    fun getProductAttributesToCheck(): List<ProductAttribute>

    fun getShopifyModalTitle(stringTranslator: StringTranslator): String?

    fun getShopifyModalBodyText(
        data: ProductAttributeCoverageSummary,
        stringTranslator: StringTranslator,
    ): String?

    fun hasManyProductsMissingAttribute(
        data: ProductAttributeCoverageSummary,
    ): Boolean {
        val count = data.numOfActiveProductOptionsMissingKeyAttributes ?: return false
        return count > TOO_MANY_PRODUCTS_THRESHOLD
    }

    companion object {
        fun fromPhase(phase: ProductAttributeCoveragePhase): ProductAttributeCoveragePhaseConfig =
            when (phase) {
                ProductAttributeCoveragePhase.MISSING_GTIN -> MissingGtinPhaseConfig
                ProductAttributeCoveragePhase.MISSING_KEY_ATTRIBUTES -> MissingKeyAttributesPhaseConfig
                ProductAttributeCoveragePhase.COMPLETE,
                ProductAttributeCoveragePhase.PRODUCT_ATTRIBUTE_COVERAGE_PHASE_UNKNOWN,
                ProductAttributeCoveragePhase.NOT_FAIRE_PLUS_BRAND,
                ProductAttributeCoveragePhase.NOT_ENABLED,
                -> CompletePhaseConfig
            }

        const val TRANSLATION_KEY_PREFIX = "brand_products_page_attribute_coverage"

        @VisibleForTesting
        const val TOO_MANY_PRODUCTS_THRESHOLD = 90L
    }
}

private data object MissingGtinPhaseConfig : ProductAttributeCoveragePhaseConfig {
    override val phase: ProductAttributeCoveragePhase = ProductAttributeCoveragePhase.MISSING_GTIN

    override fun getBannerBodyText(
        data: ProductAttributeCoverageSummary,
        stringTranslator: StringTranslator,
    ): String? {
        val many = hasManyProductsMissingAttribute(data)
        val count = data.numOfActiveProductOptionsMissingKeyAttributes ?: return null

        return if (many) {
            stringTranslator.get("$TRANSLATION_KEY_PREFIX.banner_body_text.gtin_$MANY_PRODUCTS_SUFFIX")
        } else {
            stringTranslator.get("$TRANSLATION_KEY_PREFIX.banner_body_text.gtin", count)
        }
    }

    override fun getBulkEditorQueryParameters(): String {
        return "?GTIN=true&columns=gtin"
    }

    override fun getProductAttributesToCheck(): List<ProductAttribute> {
        return listOf(ProductAttribute.GTIN)
    }

    override fun getShopifyModalTitle(stringTranslator: StringTranslator): String {
        return stringTranslator.get("$TRANSLATION_KEY_PREFIX.shopify_modal_title.gtin")
    }

    override fun getShopifyModalBodyText(
        data: ProductAttributeCoverageSummary,
        stringTranslator: StringTranslator,
    ): String? {
        if (hasManyProductsMissingAttribute(data)) {
            return stringTranslator.get("$TRANSLATION_KEY_PREFIX.shopify_modal_body_text.gtin_$MANY_PRODUCTS_SUFFIX")
        }

        val totalMissing = data.numOfActiveProductOptionsMissingKeyAttributes ?: return null
        val shopifyMissing = data.numOfActiveShopifyProductOptionsMissingKeyAttribute ?: return null
        val isAllShopifyMatchedProducts = totalMissing == shopifyMissing

        if (isAllShopifyMatchedProducts) {
            return stringTranslator.get("$TRANSLATION_KEY_PREFIX.shopify_modal_body_text.gtin_all", totalMissing)
        }
        return stringTranslator.get("$TRANSLATION_KEY_PREFIX.shopify_modal_body_text.gtin_mixed", totalMissing, shopifyMissing)
    }
}

private data object MissingKeyAttributesPhaseConfig : ProductAttributeCoveragePhaseConfig {
    override val phase: ProductAttributeCoveragePhase = ProductAttributeCoveragePhase.MISSING_KEY_ATTRIBUTES

    override fun getBannerBodyText(
        data: ProductAttributeCoverageSummary,
        stringTranslator: StringTranslator,
    ): String {
        return stringTranslator.get("$TRANSLATION_KEY_PREFIX.banner_body_text.key_attributes")
    }

    override fun getBulkEditorQueryParameters(): String {
        return "?useKeyAttributesFlow=true&columns=madeIn&columns=itemMeasurements"
    }

    override fun getProductAttributesToCheck(): List<ProductAttribute> {
        // Shopify content sync does not currently sync dimensions so for now we only check for weight and country.
        return listOf(ProductAttribute.WEIGHT, ProductAttribute.COUNTRY_OF_ORIGIN)
    }

    override fun getShopifyModalTitle(stringTranslator: StringTranslator): String {
        return stringTranslator.get("$TRANSLATION_KEY_PREFIX.shopify_modal_title.key_attributes")
    }

    override fun getShopifyModalBodyText(
        data: ProductAttributeCoverageSummary,
        stringTranslator: StringTranslator,
    ): String? {
        if (hasManyProductsMissingAttribute(data)) {
            // The many and all cases use the same text for the Shopify modal body text
            return stringTranslator.get("$TRANSLATION_KEY_PREFIX.shopify_modal_body_text.key_attributes_all")
        }

        val totalMissing = data.numOfActiveProductOptionsMissingKeyAttributes ?: return null
        val shopifyMissing = data.numOfActiveShopifyProductOptionsMissingKeyAttribute ?: return null
        val isAllShopifyMatchedProducts = totalMissing == shopifyMissing

        if (isAllShopifyMatchedProducts) {
            return stringTranslator.get("$TRANSLATION_KEY_PREFIX.shopify_modal_body_text.key_attributes_all")
        }
        return stringTranslator.get("$TRANSLATION_KEY_PREFIX.shopify_modal_body_text.key_attributes_mixed", shopifyMissing)
    }
}

private data object CompletePhaseConfig : ProductAttributeCoveragePhaseConfig {
    override val phase: ProductAttributeCoveragePhase = ProductAttributeCoveragePhase.COMPLETE

    override fun getBannerBodyText(
        data: ProductAttributeCoverageSummary,
        stringTranslator: StringTranslator,
    ): String? {
        return null
    }

    override fun getBulkEditorQueryParameters(): String? {
        return null
    }

    override fun getProductAttributesToCheck(): List<ProductAttribute> {
        return listOf()
    }

    override fun getShopifyModalTitle(stringTranslator: StringTranslator): String? {
        return null
    }

    override fun getShopifyModalBodyText(
        data: ProductAttributeCoverageSummary,
        stringTranslator: StringTranslator,
    ): String? {
        return null
    }
}
