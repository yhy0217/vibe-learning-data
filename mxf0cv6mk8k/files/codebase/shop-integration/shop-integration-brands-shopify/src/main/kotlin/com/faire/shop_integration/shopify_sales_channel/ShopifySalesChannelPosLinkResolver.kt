package com.faire.shop_integration.shopify_sales_channel

import com.faire.persistence.ReadSession
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.common.persistence.DbIntegrationPosLinkPointer
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.IntegrationPosLinkPointerQueries
import com.faire.shop_integration.syncpos.common.persistence.ShopifySalesChannelPosLinkQueries

/**
 * Reconciles the two disagreeing answers to "which `pos_links` row is this Shopify store?" — the
 * `integration_pos_links` pointer, which is written once and never repaired, and a live
 * `LINKING`/`LINKED` lookup. Every read of a store's sales channel pos link goes through here so the
 * two never diverge per call site.
 */
internal object ShopifySalesChannelPosLinkResolver {

    fun resolvePosLink(session: ReadSession, shopifyStoreId: ShopifyStoreId): DbPosLink? {
        val dbPointerPosLink = findPointerPosLink(session, shopifyStoreId)
            ?: return findActivePosLink(session, shopifyStoreId)
        return resolvePosLinkForPointer(session, shopifyStoreId, dbPointerPosLink)
    }

    /**
     * Falls back to the pointer's own row when it is unlinked and no live sibling exists, so callers
     * that legitimately act on a dead row — reinstall relinking it in place — still find it.
     */
    fun resolvePosLinkForPointer(
        session: ReadSession,
        shopifyStoreId: ShopifyStoreId,
        dbPointerPosLink: DbPosLink,
    ): DbPosLink {
        return dbPointerPosLink.takeIf { it.linkState != PosLinkState.UNLINKED }
            ?: findActivePosLink(session, shopifyStoreId)
            ?: dbPointerPosLink
    }

    fun findPointerPosLink(session: ReadSession, shopifyStoreId: ShopifyStoreId): DbPosLink? {
        return IntegrationPosLinkPointerQueries.findByMerchantIdAndType(
            session = session,
            merchantId = shopifyStoreId.merchantId,
            integrationType = DbIntegrationPosLinkPointer.IntegrationType.SHOPIFY_BRAND,
        )?.posLink
    }

    private fun findActivePosLink(session: ReadSession, shopifyStoreId: ShopifyStoreId): DbPosLink? {
        return ShopifySalesChannelPosLinkQueries.findActivePosLink(session, shopifyStoreId)
    }
}
