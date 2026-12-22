package com.faire.carts.brand_cart_details

import com.faire.backfila.client.BackfillConfig
import com.faire.brand.promos.BrandPromoCollectionFetcher
import com.faire.carts.brand_cart_details.BackfillTieredPromoBrandCartDetails.Parameters
import com.faire.carts.persistence.DbBrandCartTable
import com.faire.carts.persistence.DbBrandPromoCollection
import com.faire.carts.persistence.DbBrandPromoCollectionTable
import com.faire.carts.persistence.splitToTokens
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.common.NeverNotify
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.persistence.entity_backfill.YawnKeyedBackfill
import com.faire.proto.carts.BrandCart.State.ACTIVE
import com.faire.proto.data.BrandPromoCollection
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.project.YawnProjections
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CART)
private const val PUBLISH_BATCH_SIZE = 100

/**
 * One-time Backfila backfill that publishes [SystemComputeBrandCartDetailsJob] for active brand
 * carts belonging to brands with an eligible `ACTIVE` `TIERED` [DbBrandPromoCollection] row, so
 * pre-migration [DbBrandCartDetails] rows populate their tiered-promo ordering columns.
 */
@Singleton
@TagProductArea(ProductArea.CART)
@NeverNotify
internal class BackfillTieredPromoBrandCartDetails @Inject constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
) : YawnKeyedBackfill<DbBrandPromoCollection, Token<BRAND_PROMO_COLLECTION>, Parameters>() {

    override fun primaryKeyName(): String = "token"

    override fun primaryKeyHibernateName(): String = "token"

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Parameters>,
    ): EntityYawnQueryBuilder<DbBrandPromoCollection, *> {
        return session.createYawnCriteria(DbBrandPromoCollectionTable) { collections ->
            addEq(collections.state, BrandPromoCollection.State.ACTIVE)
            addEq(collections.type, BrandPromoCollection.Type.TIERED)
            addIsNull(collections.promotionalEventType)
            addIn(collections.program, BrandPromoCollectionFetcher.EXPOSED_BRAND_PROMO_COLLECTION_PROGRAMS)
            if (config.parameters.brandTokens.isNotEmpty()) {
                addIn(collections.brandToken, config.parameters.brandTokens)
            }
        }
    }

    override fun runBatch(keys: List<Token<BRAND_PROMO_COLLECTION>>, config: BackfillConfig<Parameters>) {
        val brandTokens = transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbBrandPromoCollectionTable) { collections ->
                addIn(collections.token, keys)
                addEq(collections.state, BrandPromoCollection.State.ACTIVE)
                addEq(collections.type, BrandPromoCollection.Type.TIERED)
                addIsNull(collections.promotionalEventType)
                addIn(collections.program, BrandPromoCollectionFetcher.EXPOSED_BRAND_PROMO_COLLECTION_PROGRAMS)
                project(collections.brandToken)
            }.distinct().set()
        }
        if (brandTokens.isEmpty()) return

        var totalMatchedCarts = 0
        for (brandToken in brandTokens) {
            var cursor: Token<BRAND_CART>? = null
            do {
                val page = fetchActiveBrandCartsPage(
                    brandToken = brandToken,
                    cursor = cursor,
                    pageSize = config.parameters.cartPageSize,
                )
                val rowsToProcess = page.take(config.parameters.cartPageSize)
                if (rowsToProcess.isEmpty()) break

                totalMatchedCarts += rowsToProcess.size
                if (!config.dryRun) {
                    val jobs = rowsToProcess.map { row ->
                        SystemComputeBrandCartDetailsJob(
                            retailerToken = row.retailerToken,
                            brandTokens = setOf(brandToken),
                            recordDiscrepancies = false,
                        )
                    }
                    jobs.chunked(PUBLISH_BATCH_SIZE, jobPublisher::publishInBatch)
                }

                cursor = if (page.size > config.parameters.cartPageSize) page.last().token else null
            } while (cursor != null)
        }

        if (config.dryRun) {
            logger.info(
                "Dry run: would publish brand cart details recompute jobs for active tiered promo brands",
                CustomLogDetails.metadata(
                    "brandCount" to brandTokens.size,
                    "activeBrandCartCount" to totalMatchedCarts,
                ),
            )
        }
    }

    private fun fetchActiveBrandCartsPage(
        brandToken: Token<BRAND>,
        cursor: Token<BRAND_CART>?,
        pageSize: Int,
    ): List<ActiveBrandCartRow> {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.brandToken, brandToken)
                addIsNull(brandCarts.checkedOutAt)
                addEq(brandCarts.hasPositiveQuantityItem, true)
                addEq(brandCarts.state, ACTIVE)
                addIsNotNull(brandCarts.retailerToken)
                if (cursor != null) {
                    addGe(brandCarts.token, cursor)
                }
                orderAsc(brandCarts.token)
                project(YawnProjections.pair(brandCarts.token, brandCarts.retailerToken))
            }.maxResults(pageSize + 1).list().mapNotNull { (token, retailerToken) ->
                retailerToken?.let { ActiveBrandCartRow(token = token, retailerToken = it) }
            }
        }
    }

    private data class ActiveBrandCartRow(
        val token: Token<BRAND_CART>,
        val retailerToken: Token<RETAILER>,
    )

    internal data class Parameters(
        val cartPageSize: Int = 100,
        val brandTokensString: String = "",
    ) {
        val brandTokens: Set<Token<BRAND>> = brandTokensString.splitToTokens()

        init {
            require(cartPageSize > 0) { "cartPageSize must be positive: $cartPageSize" }
            require(brandTokensString.isBlank() || brandTokens.isNotEmpty()) {
                "brandTokensString has no valid brand tokens: $brandTokensString"
            }
        }
    }
}
