// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.persistence.EntityQueries
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object ProductSwatchPromotionBannerDismissedQueries :
    EntityQueries<DbProductSwatchPromotionBannerDismissed>(DbProductSwatchPromotionBannerDismissed::class.java) {
    fun dismissed(session: ReadSession, productId: Id<DbBackendProduct>): Boolean {
        return session.createYawnCriteria(DbProductSwatchPromotionBannerDismissedTable) { dismissed ->
            addEq(dismissed.productId, productId)
        }.exists()
    }
}
