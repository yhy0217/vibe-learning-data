package com.faire.shop_integration.faire.brand.admin.diagnostics

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticsEngine
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SyncStageKey
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.PriceComparisonEvaluator
import com.faire.shop_integration.faire.brand.admin.diagnostics.rules.ShopifyDiagnosticRules
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.DiagnosticSections
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.ShopifyDiagnosticSectionLoaders
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class AdminShopifyProductDiagnosticsService @Inject internal constructor(
    private val clock: Clock,
    private val subjectResolver: DiagnosticSubjectResolver,
    sectionLoaders: ShopifyDiagnosticSectionLoaders,
) {
    private val engine = DiagnosticsEngine(sectionLoaders.all)

    fun diagnoseShopifyProduct(brandToken: Token<BRAND>, externalId: String): AdminShopifyProductDiagnosticsResponse =
        buildResponse(externalId) { subjectResolver.resolveShopifyProduct(brandToken, it) }

    fun diagnoseShopifyVariant(brandToken: Token<BRAND>, externalId: String): AdminShopifyProductDiagnosticsResponse =
        buildResponse(externalId) { subjectResolver.resolveShopifyVariant(brandToken, it) }

    fun diagnoseFaireProduct(brandToken: Token<BRAND>, productToken: String): AdminShopifyProductDiagnosticsResponse =
        buildResponse(productToken) { subjectResolver.resolveFaireProduct(brandToken, it) }

    fun diagnoseFaireOption(brandToken: Token<BRAND>, optionToken: String): AdminShopifyProductDiagnosticsResponse =
        buildResponse(optionToken) { subjectResolver.resolveFaireOption(brandToken, it) }

    private fun buildResponse(lookupId: String, resolve: (String) -> ResolvedLookup): AdminShopifyProductDiagnosticsResponse {
        val trimmedId = lookupId.trim()
        val resolved = resolve(trimmedId)
        val run = resolved.subject?.let { engine.start(it, clock.currentDateTime()) }
        val stages = run?.evaluate(ShopifyDiagnosticRules.ALL).orEmpty()
        val variantLinks = run?.contextFor(VariantLinkGraphBuilder.requiredSections)
            ?.let { VariantLinkGraphBuilder.build(it) }
            .orEmpty()
        val priceComparisons = run?.contextFor(PriceComparisonEvaluator.REQUIRED_SECTIONS.toSet())
            ?.let { context -> PriceComparisonEvaluator.evaluate(context).map { PriceComparisonEvaluator.toProto(it) } }
            .orEmpty()
        val contentSyncToggles = run?.contextFor(setOf(DiagnosticSections.SYNC_SETTINGS))
            ?.let { ContentSyncTogglesBuilder.build(it[DiagnosticSections.SYNC_SETTINGS]) }
        return AdminShopifyProductDiagnosticsResponse(
            lookupId = trimmedId,
            subject = resolved.description,
            found = resolved.subject != null,
            faireSideTriggers = stages[SyncStageKey.FAIRE_SIDE_TRIGGERS],
            matchState = stages[SyncStageKey.MATCH_STATE],
            variantImportSilentBlocks = stages[SyncStageKey.VARIANT_IMPORT_SILENT_BLOCKS],
            variantImportBrandVisible = stages[SyncStageKey.VARIANT_IMPORT_BRAND_VISIBLE],
            variantEligibility = stages[SyncStageKey.VARIANT_ELIGIBILITY],
            variantImporter = stages[SyncStageKey.VARIANT_IMPORTER],
            bulkSelection = stages[SyncStageKey.BULK_SELECTION],
            bulkPreValidation = stages[SyncStageKey.BULK_PRE_VALIDATION],
            bulkConversion = stages[SyncStageKey.BULK_CONVERSION],
            bulkFaireValidation = stages[SyncStageKey.BULK_FAIRE_VALIDATION],
            bulkMatchSave = stages[SyncStageKey.BULK_MATCH_SAVE],
            autoCreation = stages[SyncStageKey.AUTO_CREATION],
            recentImports = stages[SyncStageKey.RECENT_IMPORTS],
            variantLinks = variantLinks,
            inventorySetup = stages[SyncStageKey.INVENTORY_SETUP],
            priceSetup = stages[SyncStageKey.PRICE_SETUP],
            priceComparison = stages[SyncStageKey.PRICE_COMPARISON],
            contentSync = stages[SyncStageKey.CONTENT_SYNC],
            priceComparisons = priceComparisons,
            contentSyncToggles = contentSyncToggles,
        )
    }
}
