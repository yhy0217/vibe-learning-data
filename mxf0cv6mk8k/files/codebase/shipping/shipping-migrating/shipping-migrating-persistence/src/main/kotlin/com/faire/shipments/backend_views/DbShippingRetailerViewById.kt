package com.faire.shipments.backend_views

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadOnlyEntity
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.retailers.DbRetailerReplicationView
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EntityListeners
import javax.persistence.Table

@EntityListeners(ReadOnlyEntity::class)
@YawnEntity
@Entity(name = "shipping_retailers_view_by_id")
@Table(name = "retailers")
@TagProductArea(ProductArea.SHIPPING)
class DbShippingRetailerViewById :
    DbRetailerReplicationView,
    DbExposedEntity<TokenType.RETAILER>,
    SerializableForHibernateBugHHH7668 {

    @javax.persistence.Id
    override lateinit var id: Id<DbShippingRetailerViewById>

    @Column(nullable = false, updatable = false, insertable = false)
    override lateinit var token: Token<TokenType.RETAILER>
}
