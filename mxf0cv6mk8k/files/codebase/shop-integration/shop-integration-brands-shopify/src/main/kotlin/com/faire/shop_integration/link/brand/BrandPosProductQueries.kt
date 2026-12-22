package com.faire.shop_integration.link.brand

import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.shopify.ShopifyProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTableDefType
import com.faire.yawn.criteria.query.YawnQueryScopeWithWhere
import com.faire.yawn.query.YawnRestrictions
import com.faire.yawn.query.YawnRestrictions.eq

internal object BrandPosProductQueries {
    fun countActiveProducts(session: ReadSession, posLinkId: Id<DbPosLink>): Long {
        return session.createYawnCriteria(DbPosProductTable) { posProducts ->
            addEq(posProducts.pos_link_id, posLinkId)
            addEq(posProducts.deleted, false)
            addEq(posProducts.published, true)
            addActiveOrUnknownStatus(posProducts)
        }.rowCount()
    }

    fun findActiveProductIds(
        session: ReadSession,
        eligibleProductIds: Set<Id<DbPosProduct>>,
    ): Set<Id<DbPosProduct>> {
        return session.createYawnProjectedCriteria(DbPosProductTable) { posProducts ->
            addIn(posProducts.id, eligibleProductIds)
            addActiveOrUnknownStatus(posProducts)
            addEq(posProducts.deleted, false)
            project(posProducts.id)
        }
            .set()
    }
}

private fun YawnQueryScopeWithWhere<DbPosProduct, DbPosProduct>.addActiveOrUnknownStatus(
    posProducts: DbPosProductTableDefType,
) {
    addOr(
        eq(posProducts.status, ShopifyProduct.Status.active.name),
        YawnRestrictions.isNull(posProducts.status),
    )
}
