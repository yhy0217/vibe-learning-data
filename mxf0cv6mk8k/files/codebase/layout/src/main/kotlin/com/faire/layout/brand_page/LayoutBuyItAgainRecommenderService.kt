package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireAdapter
import com.faire.enrichment.products.producers.PreviouslyOrderedProductImageApplicator
import com.faire.enrichment.products.producers.ProductImageCandidateSetBuilder.ProductImageInputs
import com.faire.layout.brand_page.BuyItAgainRecommenderService.PreviouslyOrderedSummary
import com.faire.layout.persistence.DbProduct
import com.faire.layout.persistence.DbRetailerPurchasedProduct
import com.faire.layout.persistence.DbRetailerPurchasedProductTable
import com.faire.layout.persistence.DbRetailerPurchasedProductTableDef
import com.faire.orders.RetailerPurchasedProductPurchaseState
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Product
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.query.YawnQueryOrder
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutBuyItAgainRecommenderService @Inject internal constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val previouslyOrderedProductImageApplicator: PreviouslyOrderedProductImageApplicator,
) : BuyItAgainRecommenderService {
    override fun hasProductTokensForBrandWithOrderHistory(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): Boolean {
        return transactor.callReplicaReadOnly { session ->
            brandOrderHistoryCriteria(session, retailerToken, brandToken).exists()
        }
    }

    override fun getPreviouslyOrderedSummary(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): PreviouslyOrderedSummary {
        val snapshot = transactor.callReplicaReadOnly { session ->
            val productCount = brandOrderHistoryCriteria(session, retailerToken, brandToken).rowCount()
            if (productCount == 0L) {
                PreviouslyOrderedProductSnapshot(productCount = 0L, imageInputs = null)
            } else {
                val mostRecentlyPurchased = brandOrderHistoryCriteria(
                    session = session,
                    retailerToken = retailerToken,
                    brandToken = brandToken,
                    orderByMostRecent = true,
                )
                    .maxResults(1)
                    .list()
                    .firstOrNull()
                PreviouslyOrderedProductSnapshot(
                    productCount = productCount,
                    imageInputs = mostRecentlyPurchased?.product?.toImageInputs(),
                )
            }
        }
        val imageInputs = snapshot.imageInputs
        val banditImage = imageInputs?.let { inputs ->
            previouslyOrderedProductImageApplicator.apply(
                inputs = listOf(inputs),
                recordAssignment = true,
            ).imagesByProductToken[inputs.productToken]
        }
        return PreviouslyOrderedSummary(
            productCount = snapshot.productCount,
            mostRecentlyPurchasedImage = banditImage ?: imageInputs?.baselineImage,
        )
    }

    private fun DbProduct.toImageInputs(): ProductImageInputs {
        val productImages = getWiredSortedImages(wireAdapter)
        val optionImages = publishedOptions.flatMap { option -> option.images.map { it.toWire() } }
        return ProductImageInputs(
            productToken = token,
            baselineImage = productImages.firstOrNull(),
            images = productImages + optionImages,
            impressionId = null,
            optionCount = publishedOptions.size,
        )
    }

    // Distinct products this retailer has previously ordered (delivered) from this brand that are still visible
    // (published + for sale). The table is keyed by (retailerToken, productToken), so each matching row is a
    // distinct product. When [orderByMostRecent] is set, rows are ordered by most recent purchase first.
    private fun brandOrderHistoryCriteria(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        orderByMostRecent: Boolean = false,
    ): EntityYawnQueryBuilder<
        DbRetailerPurchasedProduct,
        DbRetailerPurchasedProductTableDef<DbRetailerPurchasedProduct>,
        > = session.createYawnCriteria(DbRetailerPurchasedProductTable) { row ->
        val products = join(row.product)

        addEq(row.cid.retailerToken, retailerToken)
        addEq(row.brandToken, brandToken)
        addEq(row.purchaseState, RetailerPurchasedProductPurchaseState.ORDERED)
        addIsNotNull(row.lastDeliveredAt)
        addEq(products.lifecycleState, Product.LifecycleState.PUBLISHED)
        addEq(products.state, Product.State.FOR_SALE)

        if (orderByMostRecent) {
            order(YawnQueryOrder.desc(row.lastOrderedAt), YawnQueryOrder.asc(row.cid.productToken))
        }
    }
}

private data class PreviouslyOrderedProductSnapshot(
    val productCount: Long,
    val imageInputs: ProductImageInputs?,
)
