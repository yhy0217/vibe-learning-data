package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.TokenType.SHIPMENT_ISSUE
import com.faire.core.cache.WireAdapter
import com.faire.core.event.CerGerPublishableEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.shipping.api.ShipmentIssueType
import com.faire.shipments.backend_views.DbShipmentIssueReplicatedView
import com.faire.shipments.events.DbShippingMigratingReplicatedEntity
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration.UnkeyedShipmentMigratingEntity
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity(name = "shipment_issues")
@Table(name = "shipment_issues")
@TagProductArea(ProductArea.SHIPPING)
class DbShipmentIssue :
    DbTimestampedEntity,
    DbExposedEntity<SHIPMENT_ISSUE>,
    DbShipmentIssueReplicatedView,
    CerGerPublishableEntity<ShipmentIssueEvent>,
    DbShippingMigratingReplicatedEntity<ShipmentIssueEvent>,
    UnkeyedShipmentMigratingEntity {
    private constructor(
        shipmentToken: Token<SHIPMENT>,
        issueType: ShipmentIssueType,
        detectedAt: DateTime,
    ) : super() {
        this.token = Token.generate()
        this.shipmentToken = shipmentToken
        this.issueType = issueType
        this.detectedAt = detectedAt
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<SHIPMENT_ISSUE>
        protected set

    // We aren't using `id`, but the field is required by `DbExposedEntity`
    @get:Transient
    override val id: Id<DbShipmentIssue>
        get() = Id.of(0)

    @Column
    @Version
    override var version: Long = 0

    @Transient
    override var sourceVersion: Long = 0

    @Transient
    override var wasReplicated: Boolean = false

    override fun sync(event: ShipmentIssueEvent) = Unit

    override fun initialize(session: WriteSession, event: ShipmentIssueEvent): Unit =
        error("Replication not implemented for ${this::class.simpleName}")

    @Column(name = "shipment_token", nullable = false)
    override lateinit var shipmentToken: Token<SHIPMENT>
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    override lateinit var issueType: ShipmentIssueType

    @Column(nullable = false)
    override lateinit var detectedAt: DateTime

    @Column
    override var dismissedAt: DateTime? = null

    override fun getEvent(wireAdapter: WireAdapter): ShipmentIssueEvent {
        return ShipmentIssueEvent(
            token = token,
            version = version,
            shipmentToken = shipmentToken,
            issueType = issueType,
            detectedAt = detectedAt,
            dismissedAt = dismissedAt,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            shipmentToken: Token<SHIPMENT>,
            issueType: ShipmentIssueType,
            detectedAt: DateTime,
        ): DbShipmentIssue {
            return session.save(
                DbShipmentIssue(
                    shipmentToken = shipmentToken,
                    issueType = issueType,
                    detectedAt = detectedAt,
                ),
            )
        }
    }
}
