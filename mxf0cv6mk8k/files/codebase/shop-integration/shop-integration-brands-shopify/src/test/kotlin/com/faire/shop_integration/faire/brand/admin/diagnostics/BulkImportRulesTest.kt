package com.faire.shop_integration.faire.brand.admin.diagnostics

import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.toId
import com.faire.proto.data.FaireMoney
import com.faire.retailers.internal_service.CreateInternalProductOption
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheckStatus
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.SyncFailureImpact
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.HasImagesRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.NameNoHtmlRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.RecentImportOutcomeRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.RetailWholesaleRatioRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.CatalogImportFacts
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.CatalogImportSnapshot
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.ConvertedVariant
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.DiagnosticSections
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.DryRun
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.ProductConversionSnapshot
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.RetailToWholesaleRatio
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.StoredValidationFlags
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.StoredValidationSnapshot
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class BulkImportRulesTest {
    @Test
    fun `stored validation follows the stored flag and notes when live data disagrees`() {
        val context = DiagnosticFixtures.context()
            .withSection(DiagnosticSections.STORED_VALIDATION, storedValidation(imageMissing = false))

        val check = HasImagesRule.check(context)

        assertThat(check.status).isEqualTo(DiagnosticCheckStatus.PASS)
        assertThat(check.note).contains("disagree")
    }

    @Test
    fun `stored validation excludes the product when the stored flag is bad`() {
        val context = DiagnosticFixtures.context()
            .withSection(DiagnosticSections.STORED_VALIDATION, storedValidation(imageMissing = true))

        val check = HasImagesRule.check(context)

        assertThat(check.status).isEqualTo(DiagnosticCheckStatus.FAIL)
        assertThat(check.impact).isEqualTo(SyncFailureImpact.EXCLUDED)
    }

    @Test
    fun `stored validation failures fall back to a draft for a released brand`() {
        val context = DiagnosticFixtures.context(brandLinks = DiagnosticFixtures.brandLinks(isReleased = true))
            .withSection(DiagnosticSections.STORED_VALIDATION, storedValidation(imageMissing = true))

        val check = HasImagesRule.check(context)

        assertThat(check.impact).isEqualTo(SyncFailureImpact.DRAFT_FALLBACK)
    }

    @Test
    fun `product name with HTML fails Faire validation`() {
        val context = DiagnosticFixtures.context(product = DiagnosticFixtures.product(name = "<b>Mug</b>"))

        val check = NameNoHtmlRule.check(context)

        assertThat(check.status).isEqualTo(DiagnosticCheckStatus.FAIL)
        assertThat(check.impact).isEqualTo(SyncFailureImpact.PRODUCT_FAILED)
    }

    @Test
    fun `retail to wholesale ratio flags converted prices outside the brand's range`() {
        val context = withConversion(DiagnosticFixtures.context(), retailCents = 5_000, wholesaleCents = 1_000)

        val check = RetailWholesaleRatioRule.check(context)

        assertThat(check.status).isEqualTo(DiagnosticCheckStatus.FAIL)
        assertThat(check.evidence.first()).contains("retail 5000 / wholesale 1000")
    }

    @Test
    fun `price rules pass with a note for brands that import as drafts`() {
        val context = withConversion(
            context = DiagnosticFixtures.context(
                brandLinks = DiagnosticFixtures.brandLinks(
                    DiagnosticFixtures.brandLink(importAs = ProductCreationLifecycleState.DRAFT),
                ),
            ),
            retailCents = 5_000,
            wholesaleCents = 1_000,
        )

        val check = RetailWholesaleRatioRule.check(context)

        assertThat(check.status).isEqualTo(DiagnosticCheckStatus.PASS)
        assertThat(check.note).contains("drafts")
    }

    @Test
    fun `a failed import whose retries ran out points to the internal failure guidance`() {
        val context = DiagnosticFixtures.context().withSection(
            DiagnosticSections.CATALOG_IMPORTS,
            CatalogImportSnapshot(
                recentImports = listOf(catalogImport(BrandCatalogImportState.FAILED, failureMessage = "All retries failed")),
                unfinishedImportCount = 0,
            ),
        )

        val check = RecentImportOutcomeRule.evaluate(context).single()

        assertThat(check.guidanceKey).isEqualTo("import_row[ended_internal]")
        assertThat(check.evidence).contains("This import selected the product")
    }

    @Test
    fun `a failed import that didn't select the product passes`() {
        val context = DiagnosticFixtures.context().withSection(
            DiagnosticSections.CATALOG_IMPORTS,
            CatalogImportSnapshot(
                recentImports = listOf(
                    catalogImport(BrandCatalogImportState.FAILED, failureMessage = null, productIds = listOf("other")),
                ),
                unfinishedImportCount = 0,
            ),
        )

        val check = RecentImportOutcomeRule.evaluate(context).single()

        assertThat(check.status).isEqualTo(DiagnosticCheckStatus.PASS)
        assertThat(check.evidence).contains("This import didn't select the product")
    }

    private fun storedValidation(imageMissing: Boolean) = StoredValidationSnapshot(
        flags = StoredValidationFlags(
            imageMissing = imageMissing,
            pricesMissing = false,
            nonPositivePrices = false,
            pricesMismatchBrandCurrency = false,
            moreThanThreeVariationTypes = false,
            moreThanMaxSupportedVariants = false,
        ),
        maxSupportedVariants = 100,
    )

    private fun withConversion(context: DiagnosticContext, retailCents: Long, wholesaleCents: Long): DiagnosticContext {
        val option = CreateInternalProductOption(
            prices = listOf(
                InternalProductOption.Price(
                    retailPrice = FaireMoney(amountCents = retailCents, currency = "USD"),
                    wholesalePrice = FaireMoney(amountCents = wholesaleCents, currency = "USD"),
                ),
            ),
        )
        return context.withSection(
            DiagnosticSections.PRODUCT_CONVERSION,
            ProductConversionSnapshot(
                dryRun = DryRun.Converted(listOf(ConvertedVariant(1L.toId(), "variant-1", option))),
                variationTypeCount = 1,
                duplicatedVariation = null,
                variationMapError = null,
                retailToWholesaleRatio = RetailToWholesaleRatio(min = 1.4, max = 3.0),
            ),
        )
    }

    private fun catalogImport(
        state: BrandCatalogImportState,
        failureMessage: String?,
        productIds: List<String> = listOf("product-1"),
    ) = CatalogImportFacts(
        token = Token.generate(),
        state = state,
        createdAt = DiagnosticFixtures.NOW,
        selectionType = ProductSelectionType.PRODUCT_IDS,
        productIds = productIds,
        productOptionIds = listOf(),
        totalProducts = 1,
        importedProducts = 0,
        failedProducts = 0,
        duplicatedProducts = 0,
        failureReason = null,
        failureMessage = failureMessage,
    )
}
