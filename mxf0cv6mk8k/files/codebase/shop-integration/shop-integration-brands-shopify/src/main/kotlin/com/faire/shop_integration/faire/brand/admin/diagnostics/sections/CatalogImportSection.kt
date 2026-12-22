package com.faire.shop_integration.faire.brand.admin.diagnostics.sections

import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.admin.diagnostics.ShopifyDiagnosticsQueries
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSection
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSectionLoader
import com.faire.shop_integration.faire.brand.catalog.BrandCatalogImportQueries
import com.faire.shop_integration.faire.brand.catalog.DbBrandCatalogImport
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val RECENT_IMPORTS_LIMIT = 5

internal data class CatalogImportSnapshot(
    val recentImports: List<CatalogImportFacts>,
    val unfinishedImportCount: Long,
)

internal data class CatalogImportFacts(
    val token: Token<FAIRE_SYNC_CATALOG_IMPORT>,
    val state: BrandCatalogImportState,
    val createdAt: DateTime,
    val selectionType: ProductSelectionType,
    val productIds: List<String>,
    val productOptionIds: List<String>,
    val totalProducts: Long,
    val importedProducts: Long,
    val failedProducts: Int,
    val duplicatedProducts: Int,
    val failureReason: ApiFailureReason?,
    val failureMessage: String?,
)

@Singleton
internal class CatalogImportSectionLoader @Inject constructor(
    private val transactor: Transactor,
) : DiagnosticSectionLoader<CatalogImportSnapshot> {
    override val section: DiagnosticSection<CatalogImportSnapshot> = DiagnosticSections.CATALOG_IMPORTS

    override val dependsOn: Set<DiagnosticSection<*>> = setOf(DiagnosticSections.BRAND_LINKS)

    override fun load(context: DiagnosticContext): CatalogImportSnapshot {
        val brandLinkId = context[DiagnosticSections.BRAND_LINKS].activeBrandLink?.id
            ?: return CatalogImportSnapshot(recentImports = listOf(), unfinishedImportCount = 0)
        return transactor.callReplicaReadOnly { session ->
            CatalogImportSnapshot(
                recentImports = ShopifyDiagnosticsQueries.findRecentCatalogImports(session, brandLinkId, RECENT_IMPORTS_LIMIT)
                    .map { toFacts(session, it) },
                unfinishedImportCount = BrandCatalogImportQueries.countUnfinishedImports(session, brandLinkId),
            )
        }
    }

    private fun toFacts(session: ReadSession, dbImport: DbBrandCatalogImport): CatalogImportFacts = CatalogImportFacts(
        token = dbImport.token,
        state = dbImport.state,
        createdAt = dbImport.createdAt,
        selectionType = dbImport.productSelectionType,
        productIds = dbImport.productIds.toList(),
        productOptionIds = dbImport.productOptionIds.toList(),
        totalProducts = dbImport.total_products_count,
        importedProducts = dbImport.imported_products_count,
        failedProducts = dbImport.failedProductsCount,
        duplicatedProducts = dbImport.duplicatedProductsCount,
        failureReason = dbImport.failure?.reason,
        failureMessage = dbImport.failure?.message,
    )
}
