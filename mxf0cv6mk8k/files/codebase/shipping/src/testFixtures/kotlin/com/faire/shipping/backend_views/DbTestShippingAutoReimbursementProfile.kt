package com.faire.shipping.backend_views

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.shipments.AutoReimbursementProfileEvent
import com.faire.shipping.persistence.entities.DbShippingAutoReimbursementProfileBase
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * MySQL-schema fixture for the monolith's `auto_reimbursement_profiles` table, used by shipping's MySQL-backed tests.
 *
 * Shares its column layout with [com.faire.shipping.persistence.entities.DbShippingAutoReimbursementProfile] via
 * [DbShippingAutoReimbursementProfileBase]. Unlike the other replicated tables, both versions key on `brand_token`,
 * because neither schema has an `id` column; this one exists separately because only the CockroachDB table carries
 * `source_version`, and only one writable entity per table may be bound in a given application. Rows are seeded by
 * consuming [AutoReimbursementProfileEvent] ([ShippingAutoReimbursementProfileSeeder]) rather than inserting
 * directly.
 */
@YawnEntity
@Entity(name = "test_shipping_auto_reimbursement_profiles_view")
@Table(name = "auto_reimbursement_profiles")
@TagProductArea(ProductArea.SHIPPING)
class DbTestShippingAutoReimbursementProfile internal constructor() :
    DbShippingAutoReimbursementProfileBase(),
    DbExposedEntity<BRAND>,
    DbReplicatedEntity<AutoReimbursementProfileEvent>,
    SerializableForHibernateBugHHH7668 {

    @Transient
    override val id: Id<DbTestShippingAutoReimbursementProfile> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @javax.persistence.Id
    @Column(name = "brand_token", updatable = false)
    override lateinit var token: Token<BRAND>
        protected set

    @Transient
    override var sourceVersion: Long = 0

    override fun sync(event: AutoReimbursementProfileEvent) {
        token = event.token
        applyProfileFields(state = event.state)
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: AutoReimbursementProfileEvent) = Unit
}
