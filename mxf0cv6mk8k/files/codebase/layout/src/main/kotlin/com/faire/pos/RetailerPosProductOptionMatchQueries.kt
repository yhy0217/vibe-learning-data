package com.faire.pos

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_POS_RETAILER_LINK
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.shop_integration.ProductOptionMatchEvent

internal object RetailerPosProductOptionMatchQueries : EntityQueries<DbRetailerPosProductOptionMatch>(
    entityClass = DbRetailerPosProductOptionMatch::class.java,
) {
    fun findLinkedProductOptionTokens(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        retailerPosLinkToken: Token<RETAILER_POS_RETAILER_LINK>,
        productToken: Token<PRODUCT>,
    ): Set<Token<PRODUCT_OPTION>> {
        return session.createYawnProjectedCriteria(DbRetailerPosProductOptionMatchTable) { row ->
            addEq(row.cid.retailerToken, retailerToken)
            addEq(row.cid.retailerPosLinkToken, retailerPosLinkToken)
            addEq(row.cid.productToken, productToken)
            addEq(row.linkStatus, ProductOptionMatchEvent.LinkStatus.LINKED)
            project(row.cid.productOptionToken)
        }.set()
    }
}
