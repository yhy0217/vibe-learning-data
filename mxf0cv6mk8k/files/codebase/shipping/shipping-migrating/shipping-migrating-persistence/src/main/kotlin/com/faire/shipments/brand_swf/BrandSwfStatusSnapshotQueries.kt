package com.faire.shipments.brand_swf

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

/**
 * Queries for [DbBrandSwfStatusSnapshot].
 */
object BrandSwfStatusSnapshotQueries {
    fun findByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): DbBrandSwfStatusSnapshot? {
        return session.createYawnCriteria(DbBrandSwfStatusSnapshotTable) { snapshots ->
            addEq(snapshots.brandToken, brandToken)
        }.uniqueResult()
    }
}
