// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.event.PublishableEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.products.ProductRelativePositionEvent
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

/**
 * Represents a product's relative position in the brand shop page.
 *
 * This entity is maintained separately from [DbProduct] for several reasons:
 * 1. It has no semantic link to the core Product entity
 * 2. It's updated through dedicated endpoints independent of Product updates
 * 3. It's exclusively used as a read-only data source for search operations
 *
 * Note: While this data is logically part of the search domain, it currently resides
 * in the monolith because the search service does not support write APIs at the time
 * of implementation.
 */
@TagProductArea(ProductArea.CUSTOM_ARRANGEMENT)
@Entity(name = "product_relative_positions")
@Table(name = "product_relative_positions")
@LoggedEntity
@YawnEntity
class DbProductRelativePosition :
    DbTimestampedEntity,
    PublishableEntity<ProductRelativePositionEvent> {
    internal constructor(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        makerRelativePosition: Long,
    ) : super() {
        id = Id.generate()
        this.brandToken = brandToken
        this.productToken = productToken
        this.makerRelativePosition = makerRelativePosition
    }

    @javax.persistence.Id
    override lateinit var id: Id<DbProductRelativePosition>
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

    @Column(name = "product_token", nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false)
    var makerRelativePosition: Long = 0

    override fun getEvent(wireAdapter: WireAdapter): ProductRelativePositionEvent {
        return ProductRelativePositionEvent(
            productToken = productToken,
            brandToken = brandToken,
            version = version,
            makerRelativePosition = makerRelativePosition,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            brandToken: Token<BRAND>,
            productToken: Token<PRODUCT>,
            makerRelativePosition: Long,
        ): DbProductRelativePosition {
            return session.save(
                DbProductRelativePosition(
                    brandToken = brandToken,
                    productToken = productToken,
                    makerRelativePosition = makerRelativePosition,
                ),
            )
        }
    }
}
