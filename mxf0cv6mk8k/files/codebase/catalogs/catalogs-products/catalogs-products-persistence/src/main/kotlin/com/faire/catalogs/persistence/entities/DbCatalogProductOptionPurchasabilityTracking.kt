package com.faire.catalogs.persistence.entities

import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.products.ProductOptionPurchasabilityTrackingEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.WireAdapter
import com.faire.core.event.PublishableEntity
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

private val logger = Logger.getLogger(ProductArea.PRODUCT_PURCHASABILITY)

/**
 * Tracks purchasability changes for product options to monitor unpurchasable and purchasable events.
 */
@YawnEntity
@Entity
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
@Table(name = "product_option_purchasability_tracking")
@LoggedEntity
class DbCatalogProductOptionPurchasabilityTracking :
    DbTimestampedEntity, PublishableEntity<ProductOptionPurchasabilityTrackingEvent> {

    @get:Transient
    override val id: Id<DbCatalogProductOptionPurchasabilityTracking>
        get() = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "productOptionToken", referencedColumnName = "token", insertable = false, updatable = false)
    var productOption: DbCatalogProductOption? = null
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

    @Column
    var lastBecameUnpurchasableAt: DateTime? = null
        protected set

    @Column
    var lastBecamePurchasableAt: DateTime? = null
        protected set

    val purchasabilityStatus: PurchasabilityStatus
        get() = PurchasabilityStatus.determine(lastBecameUnpurchasableAt, lastBecamePurchasableAt)

    @Deprecated("This constructor was temporarily added to facilitate migration and will be removed later")
    internal constructor(
        productOptionToken: Token<PRODUCT_OPTION>,
        lastBecameUnpurchasableAt: DateTime?,
        lastBecamePurchasableAt: DateTime?,
    ) : super() {
        this.productOptionToken = productOptionToken
        this.lastBecameUnpurchasableAt = lastBecameUnpurchasableAt
        this.lastBecamePurchasableAt = lastBecamePurchasableAt
    }

    internal constructor(
        productOptionToken: Token<PRODUCT_OPTION>,
        lastBecameUnpurchasableAt: DateTime,
    ) : super() {
        this.productOptionToken = productOptionToken
        this.lastBecameUnpurchasableAt = lastBecameUnpurchasableAt
    }

    fun markUnpurchasable(becameUnpurchasableAt: DateTime) {
        if (lastBecameUnpurchasableAt != null && becameUnpurchasableAt < lastBecameUnpurchasableAt) {
            logger.warn(
                "New becameUnpurchasableAt $becameUnpurchasableAt is before lastBecameUnpurchasableAt $lastBecameUnpurchasableAt" +
                    " for $productOptionToken, Ignoring update",
            )
            return
        }
        lastBecameUnpurchasableAt = becameUnpurchasableAt
    }

    fun markPurchasable(becamePurchasableAt: DateTime) {
        if (lastBecamePurchasableAt != null && becamePurchasableAt < lastBecamePurchasableAt) {
            logger.warn(
                "New becamePurchasableAt $becamePurchasableAt is before lastBecamePurchasableAt $lastBecamePurchasableAt" +
                    " for $productOptionToken, Ignoring update",
            )
            return
        }
        lastBecamePurchasableAt = becamePurchasableAt
    }

    override fun getEvent(wireAdapter: WireAdapter): ProductOptionPurchasabilityTrackingEvent {
        return ProductOptionPurchasabilityTrackingEvent(
            version = version,
            productOptionToken = productOptionToken,
            lastBecameUnpurchasableAt = lastBecameUnpurchasableAt,
            lastBecamePurchasableAt = lastBecamePurchasableAt,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun createFromBackfill(
            session: WriteSession,
            productOptionToken: Token<PRODUCT_OPTION>,
            lastBecameUnpurchasableAt: DateTime?,
            lastBecamePurchasableAt: DateTime?,
        ): DbCatalogProductOptionPurchasabilityTracking {
            return session.save(
                DbCatalogProductOptionPurchasabilityTracking(
                    productOptionToken = productOptionToken,
                    lastBecameUnpurchasableAt = lastBecameUnpurchasableAt,
                    lastBecamePurchasableAt = lastBecamePurchasableAt,
                ),
            )
        }

        fun create(
            session: WriteSession,
            productOptionToken: Token<PRODUCT_OPTION>,
            lastBecameUnpurchasableAt: DateTime,
        ): DbCatalogProductOptionPurchasabilityTracking {
            return session.save(
                DbCatalogProductOptionPurchasabilityTracking(
                    productOptionToken = productOptionToken,
                    lastBecameUnpurchasableAt = lastBecameUnpurchasableAt,
                ),
            )
        }
    }
}

enum class PurchasabilityStatus {
    PURCHASABLE,
    UNPURCHASABLE,
    INVALID_STATE,
    UNDETERMINED,
    ;

    companion object {
        fun determine(lastBecameUnpurchasableAt: DateTime?, lastBecamePurchasableAt: DateTime?): PurchasabilityStatus {
            return when {
                // The entity gets created when an option becomes unpurchasable for the first time
                lastBecameUnpurchasableAt == null -> INVALID_STATE
                lastBecamePurchasableAt == null -> UNPURCHASABLE
                lastBecameUnpurchasableAt > lastBecamePurchasableAt -> UNPURCHASABLE
                lastBecamePurchasableAt > lastBecameUnpurchasableAt -> PURCHASABLE
                else -> UNDETERMINED // Both timestamps are equal - cannot determine current state
            }
        }
    }
}
