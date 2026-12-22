package com.faire.catalogs.product_attribute_coverage.service

import com.faire.api.ApiException.Companion.notFound
import com.faire.brand.faire_plus.FairePlusStatusResolver
import com.faire.catalogs.persistence.CatalogsDatabase
import com.faire.catalogs.persistence.replicated.entities.DbCatalogBrandFairePlusDetailsTable
import com.faire.catalogs.product_attribute_coverage.ActiveMatchedShopifyOptionsMissingProductAttributeSummaryCache
import com.faire.catalogs.product_attribute_coverage.ProductAttributeCoveragePhaseConfig
import com.faire.catalogs.product_attribute_coverage.ProductAttributeCoveragePhaseConfig.Companion.TRANSLATION_KEY_PREFIX
import com.faire.catalogs.product_attribute_coverage.ProductAttributeCoveragePhaseResolver
import com.faire.catalogs.product_attribute_coverage.ProductAttributeCoverageSummary
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.Sizing
import com.faire.proto.product.ProductAttributeCoveragePhase
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FAIRE_PLUS)

@Singleton
internal class ProductAttributeCoverageService @Inject internal constructor(
    private val transactor: Transactor,
    private val catalogsDatabase: CatalogsDatabase,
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
        if (!shouldBrandBeTreatedAsFairePlus(brandToken)) {
            return ProductAttributeCoverageSummary(ProductAttributeCoveragePhase.NOT_FAIRE_PLUS_BRAND)
        }

        val data = transactor.callReplicaReadOnly {
            catalogsDatabase.productAttributeCoverageQueries
                .getProductOptionsMissingAttributeCountDataForBrand(brandToken.id)
                .executeAsOne()
        }

        val productAttributeCoverageSummary = ProductAttributeCoveragePhaseResolver.resolve(
            totalNumOfActiveProductOptions = data.totalNumOfProductOptions,
            numOfActiveProductOptionsMissingGtin = data.numOfProductOptionsMissingGtin,
            numOfActiveProductOptionsMissingKeyAttributes = data.numOfProductOptionsMissingWeightDimensionOrCountry,
        )

        if (shouldOnlyFindPhase || productAttributeCoverageSummary.phase == ProductAttributeCoveragePhase.COMPLETE) {
            return productAttributeCoverageSummary
        }

        val phaseConfig = ProductAttributeCoveragePhaseConfig.fromPhase(productAttributeCoverageSummary.phase)

        generateAndSetBannerData(productAttributeCoverageSummary, phaseConfig)

        fetchAndSetShopifyData(productAttributeCoverageSummary, brandToken, phaseConfig)

        if (productAttributeCoverageSummary.shopifyBulkProductEditLink != null) {
            generateAndSetShopifyModalData(productAttributeCoverageSummary, phaseConfig)
            return productAttributeCoverageSummary
        }

        generateAndSetBulkEditorLink(productAttributeCoverageSummary, brandToken, phaseConfig)

        return productAttributeCoverageSummary
    }

    private fun shouldBrandBeTreatedAsFairePlus(brandToken: Token<BRAND>): Boolean {
        val isTreatedAsFairePlus = transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbCatalogBrandFairePlusDetailsTable) { details ->
                addEq(details.brandToken, brandToken)
            }.uniqueResult()?.let { details ->
                FairePlusStatusResolver.isTreatedAsFairePlus(
                    isMarkedFairePlusInSalesforce = details.isMarkedFairePlusInSalesforce,
                    tosStatus = details.tosStatus,
                    coiStatus = details.coiStatus,
                )
            }
        }
        if (isTreatedAsFairePlus == null) {
            logger.error(
                "Unexpected missing Faire+ core entities for brand",
                CustomLogDetails.metadata("brandToken" to brandToken.id),
            )
            throw notFound(brandToken, "Brand $brandToken does not exist or is missing core entities.")
        }
        return isTreatedAsFairePlus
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
