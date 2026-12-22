package com.faire.catalogs.inventory.api

import com.faire.common.Token
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.persistence.DbEntity

/**
 * `ProductChangeHistoryLogHibernateListener` casts entities to this to record the inventory location of a change.
 */
interface DbEntityWithInventoryLocationToken : DbEntity {
    val associatedInventoryLocationToken: Token<INVENTORY_LOCATION>
}
