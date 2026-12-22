package com.faire.shop_integration.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatchTable
import com.faire.shop_integration.link.brand.DbBrandLink
import misk.exceptions.NotFoundException

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal object FaireBrandOrderQueries {

    fun findByToken(
        session: ReadSession,
        token: Token<BRAND_ORDER>,
    ): DbFaireBrandOrder {
        return findByTokenOrNull(session, token) ?: throw NotFoundException(token.id)
    }

    fun findByTokenOrNull(
        session: ReadSession,
        token: Token<BRAND_ORDER>,
    ): DbFaireBrandOrder? {
        return session.createYawnCriteria(DbFaireBrandOrderTable) { orders ->
            addEq(orders.token, token)
        }.uniqueResult()
    }

    fun findUnsyncedTokensByFaireOptionToken(
        session: ReadSession,
        faireOptionToken: Token<PRODUCT_OPTION>,
    ): List<Token<BRAND_ORDER>> {
        return session.createYawnProjectedCriteria(DbFaireBrandOrderMatchTable) { matches ->
            val brandOrders = join(matches.brand_order)
            val items = join(brandOrders.items)
            addIsNull(matches.pos_order.foreignKey)
            addEq(items.product_option_token, faireOptionToken)
            project(brandOrders.token)
        }.list()
    }

    fun findOrderIdsByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): Set<Id<DbFaireBrandOrder>> {
        return session.createYawnProjectedCriteria(DbFaireBrandOrderTable) { orders ->
            addEq(orders.brand_token, brandToken)
            orderAsc(orders.id)
            project(orders.id)
        }.set()
    }

    fun findOrderIdsWithMatchForBrandLink(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
    ): Set<Id<DbFaireBrandOrder>> {
        return session.createYawnProjectedCriteria(DbFaireBrandOrderMatchTable) { matches ->
            addEq(matches.brand_link, brandLinkId)
            orderAsc(matches.id)
            project(matches.brand_order.foreignKey)
        }.set()
    }
}
