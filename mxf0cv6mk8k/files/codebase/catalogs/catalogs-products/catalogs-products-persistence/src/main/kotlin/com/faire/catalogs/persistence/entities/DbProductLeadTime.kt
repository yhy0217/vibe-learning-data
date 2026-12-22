package com.faire.catalogs.persistence.entities

import com.faire.catalogs.products.ProductLeadTimeEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.event.PublishableEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version
import javax.persistence.Id as JpaId

/**
 * Product-level lead-time override bounds.
 *
 * Active overrides are stored as rows with [deleted] = false. Clearing an override soft-deletes the
 * row so change history remains queryable while normal read paths continue to behave as though no
 * override exists.
 *
 * The entity carries an application-generated numeric [id] primary key (with a unique index on
 * [productToken] preserving the 1:1 relationship with a product) so that it can be annotated
 * [LoggedEntity]: the Entity Change Log keys its records by the numeric entity id, so a stable,
 * per-row id is required for full per-column change history to be reconstructible. Replication
 * still keys on [productToken], so the event/consumers are unaffected by the id.
 */
@YawnEntity
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
@Entity
@Table(name = "product_lead_time")
@LoggedEntity
class DbProductLeadTime :
    DbTimestampedEntity,
    PublishableEntity<ProductLeadTimeEvent> {

    @JpaId
    override lateinit var id: Id<DbProductLeadTime>
        protected set

    @Column(name = "product_token", updatable = false, nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

    @Column(name = "lower_bound_lead_time_days", nullable = true)
    var lowerBoundLeadTimeDays: Long? = null
        internal set

    @Column(name = "upper_bound_lead_time_days", nullable = true)
    var upperBoundLeadTimeDays: Long? = null
        internal set

    @Column
    var deleted: Boolean = false
        protected set

    internal constructor(
        productToken: Token<PRODUCT>,
        lowerBoundLeadTimeDays: Long?,
        upperBoundLeadTimeDays: Long?,
    ) : super() {
        updateBounds(
            lowerBoundLeadTimeDays = lowerBoundLeadTimeDays,
            upperBoundLeadTimeDays = upperBoundLeadTimeDays,
        )
        this.id = Id.generate()
        this.productToken = productToken
    }

    fun updateBounds(
        lowerBoundLeadTimeDays: Long?,
        upperBoundLeadTimeDays: Long?,
    ) {
        check(!deleted) { "Cannot update bounds on a deleted lead-time row; call undelete() first" }
        require(lowerBoundLeadTimeDays != null || upperBoundLeadTimeDays != null) {
            "At least one lead-time bound must be set"
        }
        this.lowerBoundLeadTimeDays = lowerBoundLeadTimeDays
        this.upperBoundLeadTimeDays = upperBoundLeadTimeDays
    }

    fun delete() {
        deleted = true
    }

    fun undelete() {
        deleted = false
    }

    override fun getEvent(wireAdapter: WireAdapter): ProductLeadTimeEvent {
        return ProductLeadTimeEvent(
            version = version,
            productToken = productToken,
            deleted = deleted,
            lowerBoundLeadTimeDays = lowerBoundLeadTimeDays,
            upperBoundLeadTimeDays = upperBoundLeadTimeDays,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            productToken: Token<PRODUCT>,
            lowerBoundLeadTimeDays: Long? = null,
            upperBoundLeadTimeDays: Long? = null,
        ): DbProductLeadTime {
            return session.save(
                DbProductLeadTime(
                    productToken = productToken,
                    lowerBoundLeadTimeDays = lowerBoundLeadTimeDays,
                    upperBoundLeadTimeDays = upperBoundLeadTimeDays,
                ),
            )
        }
    }
}
