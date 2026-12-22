package com.faire.carts.persistence

import com.faire.catalogs.products.ProductOptionPurchasabilityTrackingEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Replicated tracking record for product option purchasability changes from catalogs service.
 */
@YawnEntity
@LoggedEntity
@Entity
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
@Table(name = "product_option_purchasability_tracking")
class DbProductOptionPurchasabilityTracking protected constructor() :
    DbTimestampedEntity(), DbReplicatedEntity<ProductOptionPurchasabilityTrackingEvent> {

    @Transient
    override val id: Id<DbProductOptionPurchasabilityTracking> = Id.of(0)

    @javax.persistence.Id
    @Column(name = "product_option_token", updatable = false, nullable = false)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    var lastBecameUnpurchasableAt: DateTime? = null
        protected set

    @Column
    var lastBecamePurchasableAt: DateTime? = null
        protected set

    override fun sync(event: ProductOptionPurchasabilityTrackingEvent) {
        productOptionToken = event.productOptionToken
        sourceVersion = event.version
        lastBecameUnpurchasableAt = event.lastBecameUnpurchasableAt
        lastBecamePurchasableAt = event.lastBecamePurchasableAt
    }

    override fun initialize(session: WriteSession, event: ProductOptionPurchasabilityTrackingEvent) = Unit
}
