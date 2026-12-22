package com.faire.shop_integration.link.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_INBOUND_APPLICATION
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.shop_integration.exception.EntityNotFoundException
import com.faire.shop_integration.link.brand.DbBrandInboundApplicationLink.BrandInboundApplicationLinkState.LINKED

internal object BrandInboundApplicationLinkQueries {

    fun findByInboundApplicationToken(
        session: ReadSession,
        token: Token<BRAND_INBOUND_APPLICATION>,
    ): DbBrandInboundApplicationLink {
        return findByInboundApplicationTokenOrNull(session, token)
            ?: throw EntityNotFoundException("DbBrandInboundApplicationLink[token=$token] not found")
    }

    private fun findByInboundApplicationTokenOrNull(
        session: ReadSession,
        token: Token<BRAND_INBOUND_APPLICATION>,
    ): DbBrandInboundApplicationLink? {
        return session.createYawnCriteria(DbBrandInboundApplicationLinkTable) { links ->
            addEq(links.brandInboundApplicationToken, token)
        }.uniqueResult()
    }

    fun countLinkedByPosLinkToken(
        session: ReadSession,
        posLinkToken: Token<RETAILER_POS_LINK>,
    ): Long {
        return session.createYawnCriteria(DbBrandInboundApplicationLinkTable) { links ->
            val posLinks = join(links.posLink)
            addEq(posLinks.token, posLinkToken)
            addEq(links.linkState, LINKED)
        }.rowCount()
    }

    fun findLinkedApplicationByPosLinkToken(
        session: ReadSession,
        posLinkToken: Token<RETAILER_POS_LINK>,
    ): DbBrandInboundApplicationLink? {
        return session.createYawnCriteria(DbBrandInboundApplicationLinkTable) { links ->
            val posLinks = join(links.posLink)
            addEq(posLinks.token, posLinkToken)
            addEq(links.linkState, LINKED)
        }.uniqueResult()
    }
}
