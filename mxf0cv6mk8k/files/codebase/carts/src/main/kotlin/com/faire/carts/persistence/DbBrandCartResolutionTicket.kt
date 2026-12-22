package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.CART)
@Entity
@IdClass(DbBrandCartResolutionTicket.PrimaryKey::class)
@Table(name = "brand_cart_resolution_tickets")
internal class DbBrandCartResolutionTicket : DbTimestampedEntity() {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbBrandCartResolutionTicket> {
        @Column(name = "brand_cart_token")
        lateinit var brandCartToken: Token<BRAND_CART>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    lateinit var brandCartToken: Token<BRAND_CART>
        protected set

    // We aren't using `id`. This exists only to play nice with `DbEntity`
    @Transient
    override val id: Id<DbBrandCartResolutionTicket> = Id.of(0)

    @Column
    @Version
    protected var version: Long = 0
}
