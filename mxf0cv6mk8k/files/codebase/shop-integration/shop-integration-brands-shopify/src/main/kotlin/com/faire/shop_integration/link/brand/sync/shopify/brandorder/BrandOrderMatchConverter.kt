package com.faire.shop_integration.link.brand.sync.shopify.brandorder

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.proto.shopify.ShopifyOrder
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus.MATCHED
import com.faire.shop_integration.converters.FaireToShopifyBrandOrderConverter
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)

@Singleton
internal class BrandOrderMatchConverter @Inject internal constructor(
    private val clock: Clock,
    private val faireToShopifyBrandOrderConverter: FaireToShopifyBrandOrderConverter,
) {

    /**
     * Converts brand order and updates order match state.
     */
    fun convertBrandOrderMatch(
        session: WriteSession,
        dbOrderMatch: DbFaireBrandOrderMatch,
        brandLinkId: Id<DbBrandLink>,
    ): ConvertedOrderMatch? {
        val dbBrandOrder = dbOrderMatch.brand_order
        val dbBrandLink = session.load(brandLinkId)

        val dbOrderItems = dbBrandOrder.getItems(includeDeleted = false)
        if (dbOrderItems.isEmpty()) {
            logger.info { "Cannot convert ${dbBrandOrder.token} - it contains no Items!" }
            dbOrderMatch.syncStateManager.notReadyForCreate(
                failureMessage = "No items in order",
                now = clock.currentInstant(),
            )
            return null
        }

        val faireOptionTokenToDbProductOptionMatches = BrandProductOptionMatchQueries.findByFaireOptionTokens(
            session = session,
            brandLinkId = brandLinkId,
            faireOptionTokens = dbOrderItems.map { it.brand_product_option.token },
        ).associateBy { it.faire_product_option.token }

        val faireOptionTokenToMatchedDbOptionMatches =
            faireOptionTokenToDbProductOptionMatches.filterValues { it.match_status == MATCHED }

        // TODO: Add preorder conversion type and check isPreorder to determine order type
        val shopifyOrder = faireToShopifyBrandOrderConverter.toRealShopifyOrder(
            session = session,
            dbBrandOrder = dbOrderMatch.brand_order,
            dbOrderItems = dbOrderItems,
            faireOptionTokenToDbProductOptionMatches = faireOptionTokenToMatchedDbOptionMatches,
            brandLinkId = brandLinkId,
        )
        if (shopifyOrder.totalLineItemsPrice!!.toDouble() < 0.0) {
            dbOrderMatch.syncStateManager.notReadyForCreate(
                failureMessage = "Cannot convert ${dbBrandOrder.token} - Total price must be non-negative",
                now = clock.currentInstant(),
            )
            return null
        }

        dbOrderMatch.syncStateManager.readyForCreate()
        return ConvertedOrderMatch(
            dbFaireBrandOrderMatchId = dbOrderMatch.id,
            retailerToken = dbOrderMatch.brand_order.retailer_token,
            brandOrderToken = dbOrderMatch.brand_order.token,
            shopifyOrder = shopifyOrder,
        )
    }
}

internal data class ConvertedOrderMatch(
    val shopifyOrder: ShopifyOrder,
    val dbFaireBrandOrderMatchId: Id<DbFaireBrandOrderMatch>,
    val retailerToken: Token<RETAILER>,
    val brandOrderToken: Token<BRAND_ORDER>,
)
