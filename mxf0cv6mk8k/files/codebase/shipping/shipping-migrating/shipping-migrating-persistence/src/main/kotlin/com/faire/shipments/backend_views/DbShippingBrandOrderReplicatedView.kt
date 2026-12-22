package com.faire.shipments.backend_views

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import javax.persistence.Column
import javax.persistence.MappedSuperclass

@MappedSuperclass
abstract class DbShippingBrandOrderReplicatedView :
    DbTimestampedEntity(),
    DbExposedEntity<BRAND_ORDER> {

    @Column(name = "brand_token", updatable = false, nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set
}
