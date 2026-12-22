package com.faire.shop_integration.faire.brand.sync.product

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.retailers.internal_service.GetInternalProductsSortBy
import com.faire.shop_integration.client.loopPagesByCursor
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.FaireBrandProductPersistor
import com.faire.shop_integration.faire.getProductsForBrandWithCursor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
@Singleton
internal class FaireBrandProductPullerService @Inject internal constructor(
    private val brandLinkScoping: BrandLinkScoping,
    private val catalogsServiceClient: CatalogsServiceClient,
    private val transactor: Transactor,
    private val faireBrandProductPersistor: FaireBrandProductPersistor,
) {
    /**
     * Persist a list of Faire products into retailers-pos
     *
     * @param lockRefresh: lambda to be run after each page of products is retrieved. If called by a locking entity, e.g.
     * a SyncJob, a function to refresh the lock should be passed
     */
    fun pullProductsByTokenPaginated(missingTokens: Set<Token<PRODUCT>>, pageSize: Long, lockRefresh: () -> Unit) {
        // We intentionally don't want to proceed if there is an exception
        loopPagesByCursor(runAfterEachPage = lockRefresh) { cursor ->
            val response = if (cursor == null) { // First page
                catalogsServiceClient.getProductsForBrandWithCursor(
                    brandToken = brandLinkScoping.faireBrandToken.id,
                    limit = pageSize.toInt(),
                    sortBy = GetInternalProductsSortBy.UPDATED_AT,
                    productTokens = missingTokens.mapToSet { it.id },
                    includeDeleted = true,
                )
            } else { // Subsequent pages
                catalogsServiceClient.getProductsForBrandWithCursor(
                    brandToken = brandLinkScoping.faireBrandToken.id,
                    cursorString = cursor,
                )
            }

            transactor.callPrimary { session ->
                for (product in response.products) {
                    faireBrandProductPersistor.save(session, product, brandLinkScoping.faireBrandToken)
                }
            }

            return@loopPagesByCursor response.nextPageCursor
        }
    }
}
