package com.faire.shop_integration.link.brand

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Manages an inbound application link.
 *
 * Currently, a pos link can only have at most 1 linked brand inbound application.
 */
@Singleton
internal class BrandInboundApplicationLinkManager @Inject internal constructor() {
    fun unlinkBrandInboundApplicationLinkIfExists(session: WriteSession, posLinkToken: Token<RETAILER_POS_LINK>) {
        val dbBrandInboundApplicationLink = BrandInboundApplicationLinkQueries.findLinkedApplicationByPosLinkToken(
            session = session,
            posLinkToken = posLinkToken,
        ) ?: return

        dbBrandInboundApplicationLink.unlink()
        session.update(dbBrandInboundApplicationLink)
    }
}
