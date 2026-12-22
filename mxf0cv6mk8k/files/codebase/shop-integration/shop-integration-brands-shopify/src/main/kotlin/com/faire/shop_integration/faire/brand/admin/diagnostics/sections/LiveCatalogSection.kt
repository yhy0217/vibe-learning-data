package com.faire.shop_integration.faire.brand.admin.diagnostics.sections

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.retailers.internal_service.InternalProduct
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSection
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSectionLoader
import com.faire.shop_integration.faire.brand.catalog.sync.ShopIntegrationCatalogSyncConsts.GET_FAIRE_PRODUCTS_MINIMUM_LIMIT
import com.faire.shop_integration.faire.getProductsForBrandWithCursor
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal sealed interface LiveCatalogSnapshot {
    fun productOrNull(token: Token<PRODUCT>?): InternalProduct? = (this as? Loaded)?.productsByToken?.get(token)

    data class Loaded(val productsByToken: Map<Token<PRODUCT>, InternalProduct>) : LiveCatalogSnapshot

    data class Unavailable(val reason: String) : LiveCatalogSnapshot
}

@Singleton
internal class LiveCatalogSectionLoader @Inject constructor(
    private val catalogsServiceClient: CatalogsServiceClient,
) : DiagnosticSectionLoader<LiveCatalogSnapshot> {
    override val section: DiagnosticSection<LiveCatalogSnapshot> = DiagnosticSections.LIVE_CATALOG

    override val dependsOn: Set<DiagnosticSection<*>> = setOf(DiagnosticSections.PRODUCT_MATCHES)

    override fun load(context: DiagnosticContext): LiveCatalogSnapshot {
        val productTokens = context[DiagnosticSections.PRODUCT_MATCHES].matchedFaireProductTokens
        if (productTokens.isEmpty()) {
            return LiveCatalogSnapshot.Loaded(mapOf())
        }
        return try {
            val products = catalogsServiceClient.getProductsForBrandWithCursor(
                brandToken = context.subject.brandToken.id,
                productTokens = productTokens.mapToSet { it.id },
                limit = productTokens.size.coerceAtLeast(GET_FAIRE_PRODUCTS_MINIMUM_LIMIT),
                includeDeleted = true,
            ).products
            LiveCatalogSnapshot.Loaded(
                products.mapNotNull { product -> product.token?.let { it.toToken<PRODUCT>() to product } }.toMap(),
            )
        } catch (e: Exception) {
            LiveCatalogSnapshot.Unavailable("Catalog service call failed: ${e.message}")
        }
    }
}
