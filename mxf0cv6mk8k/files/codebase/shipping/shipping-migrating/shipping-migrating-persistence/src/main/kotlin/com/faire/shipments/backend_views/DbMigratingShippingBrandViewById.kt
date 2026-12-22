package com.faire.shipments.backend_views

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadOnlyEntity
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EntityListeners
import javax.persistence.Table

/**
 * Id-keyed mapping of `brands` used for Hibernate joins on the monolith MySQL database during
 * the interim phase of shipping service extraction.
 *
 * CRDB `brands` has no `id` column; token-keyed reads use [DbMigratingShippingBrandView].
 */
@EntityListeners(ReadOnlyEntity::class)
@YawnEntity
@Entity(name = "migrating_shipping_brands_view_by_id")
@Table(name = "brands")
@TagProductArea(ProductArea.SHIPPING)
class DbMigratingShippingBrandViewById :
    DbEntity,
    DbExposedEntity<TokenType.BRAND>,
    SerializableForHibernateBugHHH7668 {

    @javax.persistence.Id
    override lateinit var id: Id<DbMigratingShippingBrandViewById>

    @Column(nullable = false, updatable = false, insertable = false)
    override lateinit var token: Token<TokenType.BRAND>
}
