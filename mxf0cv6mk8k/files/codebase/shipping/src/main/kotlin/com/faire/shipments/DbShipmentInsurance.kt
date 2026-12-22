package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT_INSURANCE
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.CerGerPublishableEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.FaireMoney
import com.faire.proto.shipping.ShipmentInsurance
import com.faire.shipments.events.DbShippingMigratingReplicatedEntity
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration.UnkeyedShipmentMigratingEntity
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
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
@Entity(name = "shipment_insurances")
@Table(name = "shipment_insurances")
@TagProductArea(ProductArea.SHIPPING)
class DbShipmentInsurance :
    DbTimestampedEntity,
    Wireable<ShipmentInsurance>,
    DbExposedEntity<SHIPMENT_INSURANCE>,
    CerGerPublishableEntity<ShipmentInsuranceEvent>,
    DbShippingMigratingReplicatedEntity<ShipmentInsuranceEvent>,
    UnkeyedShipmentMigratingEntity {
    private constructor(
        status: ShipmentInsurance.Status,
        provider: ShipmentInsurance.Provider,
        costMinor: Long,
        costCurrency: CurrencyUnit,
        shipment: DbShippingShipment,
    ) : super() {
        this.id = Id.generate()
        this.token = Token.generate()
        this.status = status
        this.provider = provider
        this.costMinor = costMinor
        this.costCurrency = costCurrency
        this.shipment = shipment
    }

    @javax.persistence.Id
    override lateinit var id: Id<DbShipmentInsurance>

    @Column
    @Version
    override var version: Long = 0
        protected set(value) {
            field = value
            sourceVersion = value + 1
        }

    @Transient
    override var sourceVersion: Long = 0

    @Transient
    override var wasReplicated: Boolean = false

    override fun sync(event: ShipmentInsuranceEvent) = Unit

    override fun initialize(session: WriteSession, event: ShipmentInsuranceEvent): Unit =
        error("Replication not implemented for ${this::class.simpleName}")

    @Column(nullable = false)
    override lateinit var token: Token<SHIPMENT_INSURANCE>
        protected set

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn
    lateinit var shipment: DbShippingShipment
        protected set

    @Column(name = "status")
    @Enumerated(EnumType.STRING)
    lateinit var status: ShipmentInsurance.Status

    @Column(name = "cost_minor")
    var costMinor: Long = 0

    @Column(name = "cost_currency")
    lateinit var costCurrency: CurrencyUnit

    @Column(name = "provider")
    @Enumerated(EnumType.STRING)
    lateinit var provider: ShipmentInsurance.Provider

    val cost: FaireMoney?
        get() = moneyOf(costMinor, costCurrency)

    override fun toWire(wireAdapter: WireAdapter): ShipmentInsurance {
        return ShipmentInsurance(
            status = status,
            costMinor = costMinor,
            costCurrency = costCurrency.toString(),
            shipmentVendorReference = shipment.vendorReference,
        )
    }

    override fun getEvent(wireAdapter: WireAdapter): ShipmentInsuranceEvent {
        return ShipmentInsuranceEvent(
            token = token,
            version = version,
            shipmentToken = shipment.token,
            status = status,
            provider = provider,
            costMinor = costMinor,
            costCurrency = costCurrency.code,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            status: ShipmentInsurance.Status,
            provider: ShipmentInsurance.Provider,
            costMinor: Long,
            costCurrency: CurrencyUnit,
            shipment: DbShippingShipment,
        ): DbShipmentInsurance {
            return session.save(
                DbShipmentInsurance(
                    status = status,
                    provider = provider,
                    costMinor = costMinor,
                    costCurrency = costCurrency,
                    shipment = shipment,
                ),
            )
        }
    }
}
