package com.faire.shipments.backend_views

import com.faire.common.TokenType.BRAND
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id

interface DbShippingBrandReplicatedView :
    DbEntity, DbExposedEntity<BRAND> {
    override val id: Id<out DbShippingBrandReplicatedView>

    val name: String
}
