package com.faire.shop_integration.faire.brand.admin.diagnostics.rules

import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.DiagnosticCheck
import com.faire.shop_integration.AdminShopifyProductDiagnosticsResponse.SyncFailureImpact
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticChecks
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SingleCheckRule
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.SyncStageKey
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.CatalogImportFacts
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.DiagnosticSections
import com.faire.shop_integration.faire.brand.admin.diagnostics.sections.ShopifyProductSnapshot
import com.faire.shop_integration.faire.brand.catalog.BrandCatalogImportQueries
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState

private const val CATALOG_IMPORT_REF = "BrandCatalogImportService"
private const val ALL_RETRIES_FAILED_MESSAGE = "All retries failed"

internal object BrandLinkLinkedRule : SingleCheckRule(SyncStageKey.RECENT_IMPORTS, DiagnosticSections.BRAND_LINKS) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val id = "import_brand_link_linked"
        val rule = "Brand's Shopify link is LINKED"
        val activeBrandLink = context[DiagnosticSections.BRAND_LINKS].activeBrandLink
            ?: return DiagnosticChecks.needsActiveBrandLink(id, rule)
        return DiagnosticChecks.check(
            id = id,
            rule = rule,
            failed = activeBrandLink.linkState != BrandLinkState.LINKED,
            impact = SyncFailureImpact.IMPORT_FAILED,
            evidence = listOf("link_state = ${activeBrandLink.linkState}"),
            codeReference = "$CATALOG_IMPORT_REF.createCatalogImport",
        )
    }
}

internal object NoUnfinishedImportRule : SingleCheckRule(
    SyncStageKey.RECENT_IMPORTS,
    DiagnosticSections.BRAND_LINKS,
    DiagnosticSections.CATALOG_IMPORTS,
) {
    override fun check(context: DiagnosticContext): DiagnosticCheck {
        val id = "import_none_unfinished"
        val rule = "No other bulk import is unfinished"
        if (context[DiagnosticSections.BRAND_LINKS].activeBrandLink == null) {
            return DiagnosticChecks.needsActiveBrandLink(id, rule)
        }
        val unfinishedCount = context[DiagnosticSections.CATALOG_IMPORTS].unfinishedImportCount
        return DiagnosticChecks.check(
            id = id,
            rule = rule,
            failed = unfinishedCount > 0,
            impact = SyncFailureImpact.IMPORT_FAILED,
            evidence = listOf("$unfinishedCount unfinished imports"),
            codeReference = "$CATALOG_IMPORT_REF.createNewCatalogImport",
        )
    }
}

internal object RecentImportOutcomeRule : DiagnosticRule(
    SyncStageKey.RECENT_IMPORTS,
    DiagnosticSections.SHOPIFY_PRODUCT,
    DiagnosticSections.CATALOG_IMPORTS,
) {
    private val ENDED_IMPORT_STATES = setOf(
        BrandCatalogImportState.FAILED,
        BrandCatalogImportState.CANCELLED,
        BrandCatalogImportState.EXPIRED,
    )

    override fun evaluate(context: DiagnosticContext): List<DiagnosticCheck> {
        val product = context[DiagnosticSections.SHOPIFY_PRODUCT]
        return context[DiagnosticSections.CATALOG_IMPORTS].recentImports.map { outcome(product, it) }
    }

    private fun outcome(product: ShopifyProductSnapshot, catalogImport: CatalogImportFacts): DiagnosticCheck {
        val id = "import_${catalogImport.token}"
        val rule = "Bulk import ${catalogImport.token} finished without failures"
        val selectedThisProduct = selectedThisProduct(product, catalogImport)
        val evidence = listOfNotNull(
            "State ${catalogImport.state}, created ${catalogImport.createdAt}, selection ${catalogImport.selectionType}",
            "Products: ${catalogImport.totalProducts} total, ${catalogImport.importedProducts} imported, " +
                "${catalogImport.failedProducts} failed, ${catalogImport.duplicatedProducts} duplicated",
            when (selectedThisProduct) {
                true -> "This import selected the product"
                false -> "This import didn't select the product"
                null -> "Can't tell from the database whether this import selected the product"
            },
            catalogImport.failureMessage?.let { "Failure: ${catalogImport.failureReason}: $it" },
        )
        return when {
            selectedThisProduct == false -> DiagnosticChecks.pass(
                id = id,
                rule = rule,
                evidence = evidence,
                note = "This import didn't include the product, so its outcome doesn't affect it.",
                guidanceKey = "import_row",
            )
            catalogImport.state in ENDED_IMPORT_STATES -> DiagnosticChecks.fail(
                id = id,
                rule = rule,
                impact = SyncFailureImpact.IMPORT_FAILED,
                evidence = evidence,
                codeReference = CATALOG_IMPORT_REF,
                guidanceKey = if (catalogImport.failureMessage?.contains(ALL_RETRIES_FAILED_MESSAGE) == true) {
                    "import_row[ended_internal]"
                } else {
                    "import_row[ended]"
                },
            )
            catalogImport.state !in BrandCatalogImportQueries.FINISHED_STATES -> DiagnosticChecks.cannotVerify(
                id = id,
                rule = rule,
                evidence = evidence,
                codeReference = CATALOG_IMPORT_REF,
                guidanceKey = "import_row[unfinished]",
            )
            catalogImport.failedProducts > 0 -> DiagnosticChecks.fail(
                id = id,
                rule = rule,
                impact = SyncFailureImpact.PRODUCT_FAILED,
                evidence = evidence,
                note = "Per-product failure reasons aren't stored, only the count.",
                codeReference = CATALOG_IMPORT_REF,
                guidanceKey = "import_row[partial]",
            )
            else -> DiagnosticChecks.pass(id = id, rule = rule, evidence = evidence, guidanceKey = "import_row")
        }
    }

    private fun selectedThisProduct(product: ShopifyProductSnapshot, catalogImport: CatalogImportFacts): Boolean? =
        when (catalogImport.selectionType) {
            ProductSelectionType.PRODUCT_IDS -> product.externalId in catalogImport.productIds
            ProductSelectionType.PRODUCT_VARIANT_IDS -> product.variants.any { it.externalId in catalogImport.productOptionIds }
            else -> null
        }
}
