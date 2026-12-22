// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.event.PublishableEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product.references.DbProductReferenceById
import com.faire.product.references.ProductReferenceQueries
import com.faire.products.ProductSwatchDismissedEvent
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.annotations.Immutable
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity(name = "product_swatch_promotion_banner_dismissed")
@Table(name = "product_swatch_promotion_banner_dismissed")
@TagProductArea(ProductArea.SWATCHES)
@Immutable
class DbProductSwatchPromotionBannerDismissed : DbTimestampedEntity, PublishableEntity<ProductSwatchDismissedEvent> {
    internal constructor(product: DbProductReferenceById) : super() {
        this.product = product
    }

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbProductSwatchPromotionBannerDismissed>
        protected set

    @Column(name = "product_id", updatable = false, nullable = false, insertable = false)
    lateinit var productId: Id<DbBackendProduct>
        protected set

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", updatable = false, nullable = false, insertable = true)
    lateinit var product: DbProductReferenceById
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

    override fun getEvent(wireAdapter: WireAdapter): ProductSwatchDismissedEvent {
        return ProductSwatchDismissedEvent(
            productToken = product.token,
            version = version,
            dismissedAt = createdAt,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(session: WriteSession, productToken: Token<PRODUCT>) {
            session.save(
                DbProductSwatchPromotionBannerDismissed(
                    product = ProductReferenceQueries.singleByTokenForId(session, productToken),
                ),
            )
        }
    }
}
