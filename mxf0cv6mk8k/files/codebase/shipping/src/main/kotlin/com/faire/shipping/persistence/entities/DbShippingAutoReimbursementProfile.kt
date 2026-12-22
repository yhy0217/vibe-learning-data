package com.faire.shipping.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.shipments.AutoReimbursementProfileEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Shipping's CockroachDB copy of the monolith's `auto_reimbursement_profiles` table, kept up to date by
 * [com.faire.shipments.event_consumers.ShippingAutoReimbursementProfileBatchReplicatedEntityEventConsumer].
 *
 * Keyed on `brand_token` (exposed as [token]) because this is a one-row-per-brand table with no separate id column;
 * the monolith remains source of truth.
 */
@YawnEntity
@TagProductArea(ProductArea.SHIPPING)
@Entity(name = "shipping_auto_reimbursement_profiles")
@Table(name = "auto_reimbursement_profiles")
class DbShippingAutoReimbursementProfile :
    DbShippingAutoReimbursementProfileBase(),
    DbExposedEntity<BRAND>,
    DbReplicatedEntity<AutoReimbursementProfileEvent> {

    @Transient
    override val id: Id<DbShippingAutoReimbursementProfile> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @javax.persistence.Id
    @Column(name = "brand_token", updatable = false)
    override lateinit var token: Token<BRAND>
        protected set

    override fun sync(event: AutoReimbursementProfileEvent) {
        token = event.token
        applyProfileFields(state = event.state)
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: AutoReimbursementProfileEvent) = Unit
}
