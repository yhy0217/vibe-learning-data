package com.faire.shop_integration.shopify_sales_channel

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.exception.EntityNotFoundException
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import jakarta.inject.Inject
import misk.exceptions.BadRequestException

internal class ShopifySalesChannelPosLinkFetcher @Inject internal constructor(
    private val transactor: Transactor,
) {

    fun getPosLinkId(session: ReadSession, shopifyStoreId: ShopifyStoreId): Id<DbPosLink>? {
        return ShopifySalesChannelPosLinkResolver.resolvePosLink(session, shopifyStoreId)?.id
    }

    fun getLinkingPosLinkToken(shopifyStoreId: ShopifyStoreId): Token<RETAILER_POS_LINK> {
        return transactor.callPrimaryReadOnly { session ->
            val posLinkId = getPosLinkId(session, shopifyStoreId)
            val dbPosLink = posLinkId?.let { PosLinkQueries.findById(session, it) }
                ?: throw EntityNotFoundException("Active PosLink not found for merchantId=$shopifyStoreId")
            if (dbPosLink.linkState != PosLinkState.LINKING) {
                throw BadRequestException("PosLink for merchantId=$shopifyStoreId is not in LINKING state")
            }
            dbPosLink.token
        }
    }
}
