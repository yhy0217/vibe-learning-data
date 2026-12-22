package com.faire.catalogs.persistence.entities

import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.persistence.entities.ProductInventoryStatusTransitionReason
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_INVENTORY_STATUS_TRANSITION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

private const val EXPIRES_AFTER_DAYS = 30

@YawnEntity
@TagProductArea(ProductArea.INVENTORY)
@Entity
@Table(name = "product_inventory_status_transitions")
class DbProductInventoryStatusTransition internal constructor() :
    DbTimestampedEntity(),
    DbExposedEntity<PRODUCT_INVENTORY_STATUS_TRANSITION> {

    @Transient
    override val id: Id<DbProductInventoryStatusTransition> = Id.of(0)

    @javax.persistence.Id
    @Column(nullable = false, updatable = false)
    override lateinit var token: Token<PRODUCT_INVENTORY_STATUS_TRANSITION>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(nullable = false, updatable = false)
    @Enumerated(EnumType.STRING)
    lateinit var fromStatus: ProductInventoryStatus
        protected set

    @Column(nullable = false, updatable = false)
    @Enumerated(EnumType.STRING)
    lateinit var toStatus: ProductInventoryStatus
        protected set

    @Column
    var notifiedAt: DateTime? = null
        protected set

    @Column
    var digestToken: String? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var reason: ProductInventoryStatusTransitionReason? = null
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var expiresAt: DateTime
        protected set

    constructor(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        fromStatus: ProductInventoryStatus,
        toStatus: ProductInventoryStatus,
        now: DateTime,
    ) : this() {
        this.token = Token.generate()
        this.brandToken = brandToken
        this.productToken = productToken
        this.fromStatus = fromStatus
        this.toStatus = toStatus
        this.expiresAt = now.plusDays(EXPIRES_AFTER_DAYS)
    }

    fun markNotified(notifiedAt: DateTime, digestToken: String, reason: ProductInventoryStatusTransitionReason) {
        this.notifiedAt = notifiedAt
        this.digestToken = digestToken
        this.reason = reason
    }
}
