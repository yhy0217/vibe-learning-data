// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.attribute_coverage

import com.faire.brand.faire_plus.BrandFairePlusService
import com.faire.catalogs.product_attribute_coverage.ActiveMatchedShopifyOptionsMissingProductAttributeSummaryCache
import com.faire.catalogs.product_attribute_coverage.ProductAttributeCoveragePhaseConfig
import com.faire.catalogs.product_attribute_coverage.ProductAttributeCoveragePhaseConfig.Companion.TRANSLATION_KEY_PREFIX
import com.faire.catalogs.product_attribute_coverage.ProductAttributeCoveragePhaseResolver
import com.faire.catalogs.product_attribute_coverage.ProductAttributeCoverageSummary
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.localization.StringTranslator
import com.faire.persistence.BackendDatabase
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.Sizing
import com.faire.proto.product.ProductAttributeCoveragePhase
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Service for the Product Attributes Coverage project where we encourage brands to fill in important product attributes such as
 * GTIN, weight, dimensions and madeInCountry. The helper is primarily used to determine which phase the brand is in and generating data
 * relating to number of product options missing key attributes and all the text to render in the UI.
 * Currently there are two main phases, P1 --> encourage brands to fill in GTIN and P2 --> encourage brands to fill in other key
 * attributes like weight, country of origin and dimensions.
 */
@Singleton
internal class ProductAttributeCoverageService @Inject internal constructor(
    private val transactor: Transactor,
    private val backendDatabase: BackendDatabase,
    private val brandFairePlusService: BrandFairePlusService,
    private val shopifyProductAttributeCoverageCache: ActiveMatchedShopifyOptionsMissingProductAttributeSummaryCache,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val stringTranslator: StringTranslator,
) {

    fun getPhase(brandToken: Token<BRAND>): ProductAttributeCoveragePhase {
        return getSummary(brandToken, true).phase
    }

    fun getSummary(brandToken: Token<BRAND>): ProductAttributeCoverageSummary {
        return getSummary(brandToken, false)
    }

    private fun getSummary(brandToken: Token<BRAND>, shouldOnlyFindPhase: Boolean): ProductAttributeCoverageSummary {
        // Confirm we have a Faire+ brand otherwise the product attribute coverage does not apply
        val isFairePlusBrand = brandFairePlusService.shouldBrandBeTreatedAsFairePlus(brandToken)
        if (!isFairePlusBrand) {
            return ProductAttributeCoverageSummary(ProductAttributeCoveragePhase.NOT_FAIRE_PLUS_BRAND)
        }

        // Find the phase and the number of product options missing a key attribute for the corresponding phase
        val data = transactor.callReplicaReadOnly {
            backendDatabase.productAttributeCoverageQueries
                .getProductOptionsMissingAttributeCountDataForBrand(brandToken.id)
                .executeAsOne()
        }

        val productAttributeCoverageSummary = ProductAttributeCoveragePhaseResolver.resolve(
            totalNumOfActiveProductOptions = data.totalNumOfProductOptions,
            numOfActiveProductOptionsMissingGtin = data.numOfProductOptionsMissingGtin,
            numOfActiveProductOptionsMissingKeyAttributes = data.numOfProductOptionsMissingWeightDimensionOrCountry,
        )

        // Skip computing number of Shopify products if the caller does not need it or we are in the COMPLETE phase
        if (shouldOnlyFindPhase || productAttributeCoverageSummary.phase == ProductAttributeCoveragePhase.COMPLETE) {
            return productAttributeCoverageSummary
        }

        val phaseConfig = ProductAttributeCoveragePhaseConfig.fromPhase(productAttributeCoverageSummary.phase)

        // Fill in the bannerBodyText, bannerCta and bannerIcon
        generateAndSetBannerData(productAttributeCoverageSummary, phaseConfig)

        // Enrich productAttributeCoverageSummary with Shopify data
        fetchAndSetShopifyData(productAttributeCoverageSummary, brandToken, phaseConfig)

        // If we have a Shopify link then we don't need a Faire bulk editor link
        if (productAttributeCoverageSummary.shopifyBulkProductEditLink != null) {
            // Fill in the shopifyModalTitle, shopifyModalBodyText, shopifyModalCta, shopifyModalCancel
            generateAndSetShopifyModalData(productAttributeCoverageSummary, phaseConfig)
            return productAttributeCoverageSummary
        }

        // Generate a Faire bulk editor link
        generateAndSetBulkEditorLink(productAttributeCoverageSummary, brandToken, phaseConfig)

        return productAttributeCoverageSummary
    }

    private fun generateAndSetBannerData(
        productAttributeCoverageSummary: ProductAttributeCoverageSummary,
        phaseConfig: ProductAttributeCoveragePhaseConfig,
    ) {
        val bannerBodyText = phaseConfig.getBannerBodyText(productAttributeCoverageSummary, stringTranslator)
        val bannerIcon = FaireIcon(type = FaireIcon.Type.CAUTION, iconSize = Sizing.SIZING_L)

        productAttributeCoverageSummary.bannerBodyText = bannerBodyText
        productAttributeCoverageSummary.bannerIcon = bannerIcon
        productAttributeCoverageSummary.bannerCta = stringTranslator.get("$TRANSLATION_KEY_PREFIX.banner_cta")
    }

    private fun generateAndSetShopifyModalData(
        productAttributeCoverageSummary: ProductAttributeCoverageSummary,
        phaseConfig: ProductAttributeCoveragePhaseConfig,
    ) {
        val shopifyModalTitle = phaseConfig.getShopifyModalTitle(stringTranslator)
        val shopifyModalBodyText = phaseConfig.getShopifyModalBodyText(productAttributeCoverageSummary, stringTranslator)

        productAttributeCoverageSummary.shopifyModalTitle = shopifyModalTitle
        productAttributeCoverageSummary.shopifyModalBodyText = shopifyModalBodyText
        productAttributeCoverageSummary.shopifyModalCta = stringTranslator.get("$TRANSLATION_KEY_PREFIX.shopify_modal_cta")
        productAttributeCoverageSummary.shopifyModalCancel = stringTranslator.get("$TRANSLATION_KEY_PREFIX.shopify_modal_cancel")
    }

    private fun fetchAndSetShopifyData(
        productAttributeCoverageSummary: ProductAttributeCoverageSummary,
        brandToken: Token<BRAND>,
        phaseConfig: ProductAttributeCoveragePhaseConfig,
    ) {
        val productAttributesToCheck = phaseConfig.getProductAttributesToCheck()
        val summary = shopifyProductAttributeCoverageCache
            .getActiveMatchedShopifyOptionsMissingProductAttributeSummary(brandToken, productAttributesToCheck)

        productAttributeCoverageSummary.isContentSyncEnabled = summary.isContentSyncEnabled
        productAttributeCoverageSummary.numOfActiveShopifyProductOptionsMissingKeyAttribute =
            summary.numOfProductOptionsMissingAttributes
        productAttributeCoverageSummary.shopifyBulkProductEditLink = summary.shopifyBulkProductEditLink
    }

    private fun generateAndSetBulkEditorLink(
        productAttributeCoverageSummary: ProductAttributeCoverageSummary,
        brandToken: Token<BRAND>,
        phaseConfig: ProductAttributeCoveragePhaseConfig,
    ) {
        val urlQueryParameters = phaseConfig.getBulkEditorQueryParameters() ?: return
        val faireBulkProductEditLink = urlFactoryBuilderProvider.get()
            .build(viewOnTheWeb = true)
            .brandBulkEditor(columns = urlQueryParameters, brandToken = brandToken)
            .toString()
        productAttributeCoverageSummary.faireBulkProductEditLink = faireBulkProductEditLink
    }
}
