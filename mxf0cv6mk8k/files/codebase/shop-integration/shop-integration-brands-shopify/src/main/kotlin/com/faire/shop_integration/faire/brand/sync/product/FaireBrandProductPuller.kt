package com.faire.shop_integration.faire.brand.sync.product

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.Product.LifecycleState
import com.faire.retailers.internal_service.GetInternalProductsForBrandResponse
import com.faire.retailers.internal_service.GetInternalProductsSortBy
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.logFailure
import com.faire.shop_integration.client.loopPagesByCursor
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.DbFaireBrandProduct
import com.faire.shop_integration.faire.brand.FaireBrandProductPersistor
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatcher
import com.faire.shop_integration.faire.getProductsForBrandWithCursor
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.Action.CREATE_OR_UPDATE
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.DataStream.PRODUCT
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.Direction.PULL
import com.faire.shop_integration.util.toBasicIso8601
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import java.time.Instant

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)

/**
 * Service to pull Faire products from a brand.
 * This can be used from API endpoints, event handlers, job handlers, or any other place in the code.
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
@Singleton
internal class FaireBrandProductPuller @Inject internal constructor(
    private val transactor: Transactor,
    private val brandProductOptionMatcher: BrandProductOptionMatcher,
    private val brandLinkScoping: BrandLinkScoping,
    private val catalogsServiceClient: CatalogsServiceClient,
    private val faireBrandProductPersistor: FaireBrandProductPersistor,
    @Named("faireBrandProductPullerPageSize") private val pageSize: Long,
) {
    /**
     * Pulls a single product for a brand, persist it to the database and run side-effects.
     *
     * @param brandToken The brand token
     * @param productToken The product token to pull
     *
     * @return Boolean value, true if product was pulled, false otherwise.
     */
    fun pullProduct(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
    ): Boolean {
        var pulled = false

        pullProducts(
            brandToken = brandToken,
            productTokens = setOf(productToken),
            onPersistedProducts = { persistedProducts ->
                pulled = persistedProducts.any { it.token == productToken }
            },
        )

        return pulled
    }

    /**
     * Pulls products for a brand, persist them to the database and run side-effects.
     *
     * @param brandToken The brand token
     * @param updatedAtMin The minimum updated timestamp (null to pull all products)
     * @param productTokens Optional list of specific product tokens to pull (if provided, updatedAtMin is ignored)
     * @param onPersistedProducts function called after a chunk of pulled products is persisted
     * @param runAfterEachPage function called after each page is pulled and processed
     */
    fun pullProducts(
        brandToken: Token<BRAND>,
        updatedAtMin: Instant? = null,
        productTokens: Set<Token<PRODUCT>> = setOf(),
        onPersistedProducts: (persistedProducts: List<PersistedProductData>) -> Unit = { },
        runAfterEachPage: () -> Unit = {},
    ) {
        var updatedProductCount = 0

        loopPagesByCursor(runAfterEachPage) { cursor ->
            val response = fetchNextPage(brandToken, cursor, updatedAtMin, productTokens) ?: return@loopPagesByCursor null
            val responseProducts = response.products

            for (productChunk in responseProducts.chunked(10)) {
                transactor.callPrimary { session ->
                    val dbProducts = productChunk.map { product ->
                        faireBrandProductPersistor.save(session, product, brandToken)
                    }

                    updatedProductCount += dbProducts.size

                    updateMatchesForDeletedProductsAndOptions(session, dbProducts)
                    brandProductOptionMatcher.createMatchesForAllOptionsWithoutThem(session)

                    onPersistedProducts(dbProducts.map { PersistedProductData.fromDbProduct(session, it) })
                }
            }

            return@loopPagesByCursor response.nextPageCursor
        }

        emitProductsPulledMetrics(totalProductsPulled = updatedProductCount)
    }

    private fun fetchNextPage(
        brandToken: Token<BRAND>,
        cursor: String?,
        updatedAtMin: Instant?,
        productTokens: Set<Token<PRODUCT>> = setOf(),
    ): GetInternalProductsForBrandResponse? {
        return try {
            if (cursor == null) { // First page
                catalogsServiceClient.getProductsForBrandWithCursor(
                    brandToken = brandToken.id,
                    limit = pageSize.toInt(),
                    sortBy = GetInternalProductsSortBy.UPDATED_AT,
                    updatedAtMin = updatedAtMin?.toBasicIso8601(),
                    includeDeleted = true,
                    productTokens = productTokens.mapToSet { it.id },
                )
            } else { // Subsequent pages
                catalogsServiceClient.getProductsForBrandWithCursor(brandToken = brandToken.id, cursorString = cursor)
            }
        } catch (e: ApiFailureException) {
            logger.logFailure(e)
            null
        }
    }

    private fun emitProductsPulledMetrics(totalProductsPulled: Int) {
        SynchronizationMetric.record(
            value = totalProductsPulled,
            labels = SynchronizationMetric.getSyncLabelsForFaire(
                dataStream = PRODUCT,
                direction = PULL,
                action = CREATE_OR_UPDATE,
                posIntegrationSource = brandLinkScoping.posSource,
            ),
        )
    }

    private fun updateMatchesForDeletedProductsAndOptions(
        session: WriteSession,
        dbProducts: List<DbFaireBrandProduct>,
    ) {
        for (dbFaireBrandProduct in dbProducts) {
            for (dbFaireBrandProductOption in dbFaireBrandProduct.options) {
                if (dbFaireBrandProductOption.lifecycle_state2 == LifecycleState.SOFT_DELETED) {
                    brandProductOptionMatcher.maybeMarkMatchAsFaireDeleted(
                        session,
                        faireOptionToken = dbFaireBrandProductOption.token,
                        brandLinkId = brandLinkScoping.brandLinkId,
                    )
                }
            }
        }
    }

    data class PersistedProductData(
        val token: Token<PRODUCT>,
        val faireUpdatedAt: Instant,
    ) {
        companion object {
            fun fromDbProduct(session: ReadSession, dbProduct: DbFaireBrandProduct): PersistedProductData {
                return PersistedProductData(
                    token = dbProduct.token,
                    faireUpdatedAt = dbProduct.faire_updated_at,
                )
            }
        }
    }
}
