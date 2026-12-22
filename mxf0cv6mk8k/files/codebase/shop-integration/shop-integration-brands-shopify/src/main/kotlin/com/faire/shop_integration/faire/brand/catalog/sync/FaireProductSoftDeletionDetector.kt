package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.proto.data.Product
import com.faire.retailers.internal_service.GetInternalProductsSortBy
import com.faire.shop_integration.faire.brand.catalog.sync.ShopIntegrationCatalogSyncConsts.GET_FAIRE_PRODUCTS_MINIMUM_LIMIT
import com.faire.shop_integration.faire.getProductsForBrandWithCursor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class FaireProductSoftDeletionDetector @Inject constructor(
    private val catalogsServiceClient: CatalogsServiceClient,
) {
    fun anySoftDeleted(brandToken: Token<BRAND>, productTokens: Collection<Token<PRODUCT>>): Boolean {
        val faireProducts = catalogsServiceClient.getProductsForBrandWithCursor(
            brandToken = brandToken.id,
            limit = productTokens.size.coerceAtLeast(GET_FAIRE_PRODUCTS_MINIMUM_LIMIT),
            productTokens = productTokens.mapToSet { it.id },
            includeDeleted = true,
            sortBy = GetInternalProductsSortBy.UPDATED_AT,
        ).products

        return faireProducts.any { it.lifecycleState == Product.LifecycleState.SOFT_DELETED }
    }
}
