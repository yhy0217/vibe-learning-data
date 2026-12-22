package com.faire.shipments.backend_views

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadOnlyEntity
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EntityListeners
import javax.persistence.Table
import javax.persistence.Transient

@EntityListeners(ReadOnlyEntity::class)
@YawnEntity
@Entity(name = "shipping_retailers_view")
@Table(name = "retailers")
@TagProductArea(ProductArea.SHIPPING)
class DbShippingRetailerView :
    DbExposedEntity<TokenType.RETAILER>,
    SerializableForHibernateBugHHH7668 {

    @Transient
    override val id: Id<DbShippingRetailerView> = Id.of(0)

    @javax.persistence.Id
    @Column(nullable = false, updatable = false, insertable = false)
    override lateinit var token: Token<TokenType.RETAILER>
}
