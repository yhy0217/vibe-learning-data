package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT_INSURANCE_PURCHASE_ATTEMPT
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.CerGerPublishableEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.ShipmentInsurancePurchaseAttemptStatusEnum
import com.faire.proto.shipping.ShipmentInsurancePurchaseAttempt
import com.faire.shipments.events.DbShippingMigratingReplicatedEntity
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration.UnkeyedShipmentMigratingEntity
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.annotations.Immutable
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Immutable
@Entity(name = "shipment_insurance_purchase_attempts")
@Table(name = "shipment_insurance_purchase_attempts")
@TagProductArea(ProductArea.SHIPPING)
class DbShipmentInsurancePurchaseAttempt :
    DbTimestampedEntity,
    Wireable<ShipmentInsurancePurchaseAttempt>,
    CerGerPublishableEntity<ShipmentInsurancePurchaseAttemptEvent>,
    DbShippingMigratingReplicatedEntity<ShipmentInsurancePurchaseAttemptEvent>,
    UnkeyedShipmentMigratingEntity {
    private constructor(
        status: ShipmentInsurancePurchaseAttemptStatusEnum.ShipmentInsurancePurchaseAttemptStatus?,
        shipment: DbShippingShipment,
    ) : super() {
        this.id = Id.generate()
        this.status = status
        this.shipment = shipment
        this.token = Token.generate()
    }

    @javax.persistence.Id
    override lateinit var id: Id<DbShipmentInsurancePurchaseAttempt>

    @Transient
    override var sourceVersion: Long = 0

    @Transient
    override var wasReplicated: Boolean = false

    @Column
    @Version
    override var version: Long = 0

    override fun sync(event: ShipmentInsurancePurchaseAttemptEvent) = Unit

    override fun initialize(session: WriteSession, event: ShipmentInsurancePurchaseAttemptEvent): Unit =
        error("Replication not implemented for ${this::class.simpleName}")

    @Column(nullable = false)
    lateinit var token: Token<SHIPMENT_INSURANCE_PURCHASE_ATTEMPT>
        internal set

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn
    lateinit var shipment: DbShippingShipment
        protected set

    @Column(name = "status")
    @Enumerated(EnumType.STRING)
    var status: ShipmentInsurancePurchaseAttemptStatusEnum.ShipmentInsurancePurchaseAttemptStatus? = null

    override fun toWire(wireAdapter: WireAdapter): ShipmentInsurancePurchaseAttempt =
        ShipmentInsurancePurchaseAttempt(
            status = status,
        )

    override fun getEvent(wireAdapter: WireAdapter): ShipmentInsurancePurchaseAttemptEvent =
        ShipmentInsurancePurchaseAttemptEvent(
            token = token,
            version = version,
            shipmentToken = shipment.token,
            status = status,
        )

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            status: ShipmentInsurancePurchaseAttemptStatusEnum.ShipmentInsurancePurchaseAttemptStatus? = null,
            shipment: DbShippingShipment,
        ): DbShipmentInsurancePurchaseAttempt {
            return session.save(
                DbShipmentInsurancePurchaseAttempt(
                    status = status,
                    shipment = shipment,
                ),
            )
        }
    }
}
