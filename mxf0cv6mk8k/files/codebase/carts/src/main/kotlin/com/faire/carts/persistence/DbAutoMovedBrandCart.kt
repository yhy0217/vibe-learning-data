package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity(name = "auto_moved_brand_cart")
@Table(name = "auto_moved_brand_carts")
@TagProductArea(ProductArea.CART)
internal class DbAutoMovedBrandCart() :
    DbCompositeKeyEntity<DbAutoMovedBrandCart.AutoMovedBrandCartId, DbAutoMovedBrandCart> {
    @Embeddable
    internal data class AutoMovedBrandCartId(
        @Column(name = "retailer_token", updatable = false, nullable = false)
        var retailerToken: Token<RETAILER>,

        @Column(name = "brand_cart_token", updatable = false, nullable = false)
        var brandCartToken: Token<BRAND_CART>,

        @Transient
        override val id: Id<DbAutoMovedBrandCart> = Id.of(0),
    ) : CompositeId<DbAutoMovedBrandCart>

    @EmbeddedId
    override lateinit var cid: AutoMovedBrandCartId
        protected set

    @Version
    @Column
    var version: Long = 0
        protected set

    constructor(
        cid: AutoMovedBrandCartId,
    ) : this() {
        @Suppress("LeakingThis") // This is always safe as used here
        this.cid = cid
    }
}
