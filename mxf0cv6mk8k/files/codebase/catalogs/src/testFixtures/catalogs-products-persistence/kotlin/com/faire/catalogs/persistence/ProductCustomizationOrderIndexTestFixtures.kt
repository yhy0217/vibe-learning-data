package com.faire.catalogs.persistence

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.persistence.WriteSession

object ProductCustomizationOrderIndexTestFixtures {
    fun tieOrderIndexes(session: WriteSession, dbProduct: DbCatalogProduct) {
        for (customization in dbProduct.getCustomizationsIncludingInactive()) {
            customization.orderIndex = 0
            session.update(customization)
        }
    }
}
