package com.faire.shop_integration.shopify_sales_channel

import com.faire.changetracking.ChangeSet
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.proto.data.PosIntegrationSource
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.listener.PosSyncEventListener
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ShopifySalesChannelPosSyncEventListener @Inject internal constructor(
    private val transactor: Transactor,
    private val shopifyDbPosProductValidator: ShopifyDbPosProductValidator,
) : PosSyncEventListener {
    override fun onPosProductUpdated(
        posLinkToken: Token<RETAILER_POS_LINK>,
        posProductId: Id<DbPosProduct>,
        posProductChangeSet: ChangeSet,
    ) {
        val posSource = transactor.callPrimaryReadOnly { session ->
            PosLinkQueries.posSourceByToken(session, posLinkToken)
        }
        if (posSource != PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND) return

        shopifyDbPosProductValidator.validateAndPostProductResourceFeedback(posLinkToken, posProductId)
    }
}
