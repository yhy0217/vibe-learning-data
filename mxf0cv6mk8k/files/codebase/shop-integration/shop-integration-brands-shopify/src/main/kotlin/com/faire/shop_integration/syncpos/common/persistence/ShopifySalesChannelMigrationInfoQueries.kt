package com.faire.shop_integration.syncpos.common.persistence

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import org.joda.time.DateTime

@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal object ShopifySalesChannelMigrationInfoQueries {
    fun findCreatedAtByPosLinkId(
        session: ReadSession,
        posLinkId: Id<DbPosLink>,
    ): DateTime? {
        return session.createYawnProjectedCriteria(DbShopifySalesChannelMigrationInfoTable) { migrationInfos ->
            addEq(migrationInfos.posLinkId, posLinkId)
            project(migrationInfos.createdAt)
        }.uniqueResult()
    }
}
