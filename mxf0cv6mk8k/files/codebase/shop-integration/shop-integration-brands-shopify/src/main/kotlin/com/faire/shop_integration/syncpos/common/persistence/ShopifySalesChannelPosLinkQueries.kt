package com.faire.shop_integration.syncpos.common.persistence

import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.PosIntegrationSource
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder

@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal object ShopifySalesChannelPosLinkQueries : EntityWithTokenQueries<DbPosLink, RETAILER_POS_LINK>(
    DbPosLink::class.java,
) {

    /**
     * Creates a base Yawn criteria for Shopify Sales Channel POS links with the standard predicates.
     * Accepts an optional block to extend filters or ordering.
     */
    private fun shopifySalesChannelPosLinkCriteria(
        session: ReadSession,
        shopifyStoreId: ShopifyStoreId,
        additional: (
            DbPosLinkEntityQueryScope.(
                DbPosLinkTableDefType,
            ) -> Unit
        )? = null,
    ): EntityYawnQueryBuilder<DbPosLink, DbPosLinkTableDefType> =
        session.createYawnCriteria(DbPosLinkTable) { posLinks ->
            addEq(posLinks.posType, RetailerPosType.SHOPIFY)
            addEq(posLinks.posSource, PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND)
            addEq(posLinks.merchantId, shopifyStoreId.merchantId)
            additional?.invoke(this, posLinks)
        }

    fun findShopifySalesChannelPosLink(
        session: ReadSession,
        shopifyStoreId: ShopifyStoreId,
    ): DbPosLink? {
        return shopifySalesChannelPosLinkCriteria(session, shopifyStoreId).uniqueResult()
    }

    fun findActivePosLink(
        session: ReadSession,
        shopifyStoreId: ShopifyStoreId,
    ): DbPosLink? {
        return shopifySalesChannelPosLinkCriteria(session, shopifyStoreId) { posLinks ->
            addIn(posLinks.linkState, PosLinkState.LINKING, PosLinkState.LINKED)
        }.uniqueResult()
    }

    fun activePosLinkExists(
        session: ReadSession,
        shopifyStoreId: ShopifyStoreId,
    ): Boolean {
        return shopifySalesChannelPosLinkCriteria(session, shopifyStoreId) { posLinks ->
            addIn(posLinks.linkState, PosLinkState.LINKING, PosLinkState.LINKED)
        }.exists()
    }

    fun findLatestByStoreId(
        session: ReadSession,
        shopifyStoreId: ShopifyStoreId,
    ): DbPosLink? {
        return shopifySalesChannelPosLinkCriteria(session, shopifyStoreId) { posLinks ->
            orderDesc(posLinks.createdAt)
        }.first()
    }
}
