package com.faire.shop_integration.faire.brand.order_match

import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.DbFaireBrandOrder
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyBrandOrderPushService.Companion.MAX_SHOPIFY_ORDER_UPLOAD_ATTEMPTS
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant

@Singleton
internal class BrandOrderMatcher @Inject internal constructor(
    private val brandOrderMatchFactory: DbFaireBrandOrderMatch.Factory,
    private val brandLinkScoping: BrandLinkScoping,
    private val transactor: Transactor,
) {

    fun createIfMissing(
        session: WriteSession,
        dbFaireBrandOrder: DbFaireBrandOrder,
        dbBrandLink: DbBrandLink,
    ): DbFaireBrandOrderMatch {
        return FaireBrandOrderMatchQueries.singleOrNullByBrandOrderId(session, dbBrandLink.id, dbFaireBrandOrder.id)
            ?: brandOrderMatchFactory.create(
                session = session,
                dbFaireBrandOrder = dbFaireBrandOrder,
                dbBrandLink = dbBrandLink,
                maxRetries = MAX_SHOPIFY_ORDER_UPLOAD_ATTEMPTS, // TODO: move this out of here
            )
    }

    fun matchAllExistingOrdersForBrand(updatedAfter: Instant) {
        val orderIdsMissingMatches = transactor.callPrimaryReadOnly { session ->
            FaireBrandOrderMatchQueries.listOrdersMissingMatches(
                session,
                brandToken = brandLinkScoping.faireBrandToken,
                updatedAfter = updatedAfter,
            )
        }

        for (orderId in orderIdsMissingMatches) {
            transactor.callPrimary { session ->
                val dbFaireBrandOrder = session.load(orderId)
                val dbBrandLink = session.load(brandLinkScoping.brandLinkId)

                createIfMissing(session, dbFaireBrandOrder, dbBrandLink)
            }
        }
    }
}
