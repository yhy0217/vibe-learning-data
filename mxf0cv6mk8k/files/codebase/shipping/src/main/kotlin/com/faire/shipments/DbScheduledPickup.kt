package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.SCHEDULED_PICKUP
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.CerGerPublishableEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.SHIPPING
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.ScheduledPickup
import com.faire.proto.easypost.EasyPostPickup
import com.faire.proto.shipping.ScheduledPickupShipment.PickupState
import com.faire.proto.shipping.api.ShipmentPickupLocation.PickupPoint
import com.faire.shipments.backend_views.DbMigratingShippingAddressView
import com.faire.shipments.backend_views.DbMigratingShippingBrandView
import com.faire.shipments.backend_views.DbMonolithReplicatedShipment
import com.faire.shipments.backend_views.DbScheduledPickupReplicationView
import com.faire.shipments.backend_views.DbShippingRetailerView
import com.faire.shipments.backend_views.ShippingAddressQueries
import com.faire.shipments.events.DbShippingMigratingReplicatedEntity
import com.faire.shipping.migrations.infra.ScheduledPickupShippingDbMigrationConfiguration.OwnerTokenedScheduledPickupMigratingEntity
import com.faire.users.DbShippingAddressView
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity(name = "scheduled_pickups")
@Table(name = "scheduled_pickups")
@TagProductArea(SHIPPING)
class DbScheduledPickup :
    DbScheduledPickupReplicationView,
    DbExposedEntity<SCHEDULED_PICKUP>,
    Wireable<ScheduledPickup>,
    CerGerPublishableEntity<ScheduledPickupEvent>,
    DbShippingMigratingReplicatedEntity<ScheduledPickupEvent>,
    OwnerTokenedScheduledPickupMigratingEntity {
    private constructor(
        easyPostId: String?,
        status: EasyPostPickup.Status?,
        state: PickupState,
        costCents: Long?,
        currency: CurrencyUnit,
        earliestLocalPickupAt: String?,
        latestLocalPickupAt: String?,
        earliestPickupAt: DateTime?,
        latestPickupAt: DateTime?,
        cutoffPickupAt: String?,
        address: DbShippingAddressView,
        addressToken: Token<ADDRESS>,
        pickupPoint: PickupPoint?,
        brandToken: Token<BRAND>?,
        shipmentToken: Token<SHIPMENT>?,
        apiResponse: String?,
        timeZone: DateTimeZone?,
        retailerToken: Token<RETAILER>?,
        vendorPickupId: String?,
        vendorName: String?,
    ) : super() {
        this.id = Id.generate()
        this.token = Token.generate()
        this.easyPostId = easyPostId
        this.status = status
        this.state = state
        this.costCents = costCents
        this.currency = currency
        this.earliestLocalPickupAt = earliestLocalPickupAt
        this.latestLocalPickupAt = latestLocalPickupAt
        this.earliestPickupAt = earliestPickupAt
        this.latestPickupAt = latestPickupAt
        this.cutoffPickupAt = cutoffPickupAt
        this.address = address
        this.addressToken = addressToken
        this.pickupPoint = pickupPoint
        this.brandToken = brandToken
        this.shipmentToken = shipmentToken
        this.apiResponse = apiResponse
        this.timeZone = timeZone
        this.retailerToken = retailerToken
        this.vendorPickupId = vendorPickupId
        this.vendorName = vendorName
    }

    private constructor(
        dbExistingPickup: DbScheduledPickup,
        shipmentToken: Token<SHIPMENT>?,
    ) : this(
        easyPostId = dbExistingPickup.easyPostId,
        status = EasyPostPickup.Status.scheduled,
        state = PickupState.SCHEDULED,
        costCents = 0L,
        currency = CurrencyUnit.USD,
        earliestLocalPickupAt = dbExistingPickup.earliestLocalPickupAt,
        latestLocalPickupAt = dbExistingPickup.latestLocalPickupAt,
        earliestPickupAt = null,
        latestPickupAt = null,
        cutoffPickupAt = dbExistingPickup.cutoffPickupAt,
        address = dbExistingPickup.address,
        addressToken = dbExistingPickup.addressToken,
        pickupPoint = null,
        brandToken = null,
        shipmentToken = shipmentToken,
        apiResponse = dbExistingPickup.apiResponse,
        timeZone = null,
        retailerToken = dbExistingPickup.retailerToken,
        vendorPickupId = null,
        vendorName = null,
    )

    override fun ownerToken(): Token<*>? = retailerToken ?: brandToken

    @Transient
    override var sourceVersion: Long = 0

    @Transient
    override var wasReplicated: Boolean = false

    override fun sync(event: ScheduledPickupEvent) = Unit

    override fun initialize(session: WriteSession, event: ScheduledPickupEvent): Unit =
        error("Replication not implemented for ${{this::class.simpleName}}")

    @javax.persistence.Id
    override lateinit var id: Id<DbScheduledPickup>

    @Column
    @Version
    override var version: Long = 0

    /** The address where the pickup should take place.  */
    @ManyToOne(fetch = FetchType.LAZY, targetEntity = DbMigratingShippingAddressView::class)
    @JoinColumn(name = "address_token", insertable = false, updatable = false)
    lateinit var address: DbShippingAddressView

    @Column(name = "address_token", nullable = false)
    lateinit var addressToken: Token<ADDRESS>

    @Column
    var shipmentToken: Token<SHIPMENT>? = null

    @Column
    var retailerToken: Token<RETAILER>? = null

    @Column
    var brandToken: Token<BRAND>? = null

    @Column
    var easyPostShipmentId: String? = null

    // Join table for shipments, used in SwF pickups
    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "scheduled_pickup_id")
    var scheduledPickupShipments: MutableList<DbScheduledPickupShipment> = mutableListOf()

    fun cancel() {
        state = PickupState.CANCELLED
    }

    override fun toWire(wireAdapter: WireAdapter): ScheduledPickup {
        return ScheduledPickup(
            // Dual-write until admin warehouse return-order UI reads pickupStatus instead of status.
            status = status,
            pickupStatus = status?.let { ScheduledPickup.PickupStatus.fromValue(it.value) },
            token = token.id,
            easyPostId = easyPostId,
            costCents = costCents,
            currency = currency.code,
            earliestLocalPickupAt = earliestLocalPickupAt,
            latestLocalPickupAt = latestLocalPickupAt,
            earliestPickupAt = earliestPickupAt?.millis,
            latestPickupAt = latestPickupAt?.millis,
            cutoffPickupAt = cutoffPickupAt,
            apiResponse = apiResponse,
            address = wireAdapter.toWire(address),
            timeZone = if (timeZone != null) timeZone.toString() else null,
            vendorPickupId = vendorPickupId,
            vendorName = vendorName,
            version = version,
        )
    }

    override fun getEvent(wireAdapter: WireAdapter): ScheduledPickupEvent {
        return ScheduledPickupEvent(
            token = token,
            version = version,
            state = state,
            addressToken = addressToken,
            currency = currency.code,
            status = status,
            vendorName = vendorName,
            vendorPickupId = vendorPickupId,
            easyPostId = easyPostId,
            costCents = costCents,
            earliestLocalPickupAt = earliestLocalPickupAt,
            latestLocalPickupAt = latestLocalPickupAt,
            cutoffPickupAt = cutoffPickupAt,
            earliestPickupAt = earliestPickupAt,
            latestPickupAt = latestPickupAt,
            timeZone = timeZone?.id,
            pickupPoint = pickupPoint,
            apiResponse = apiResponse,
            retailerToken = retailerToken,
            brandToken = brandToken,
            shipmentToken = shipmentToken,
            createdAt = createdAt,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            costCents: Long?,
            currency: CurrencyUnit,
            earliestPickupAt: DateTime?,
            latestPickupAt: DateTime?,
            dbAddress: DbShippingAddressView,
            vendorPickupId: String?,
            vendorName: String,
            state: PickupState = PickupState.SCHEDULED,
            pickupPoint: PickupPoint? = null,
            timeZone: DateTimeZone? = null,
            apiResponse: String? = null,
            easyPostId: String? = null,
            cutoffPickupAt: String? = null,
            dbRetailer: DbShippingRetailerView? = null,
            dbShipment: DbMonolithReplicatedShipment? = null,
            earliestLocalPickupAt: String? = null,
            latestLocalPickupAt: String? = null,
            status: EasyPostPickup.Status? = null,
            dbBrand: DbMigratingShippingBrandView? = null,
        ): DbScheduledPickup {
            return session.save(
                DbScheduledPickup(
                    easyPostId = easyPostId,
                    status = status,
                    state = state,
                    costCents = costCents,
                    currency = currency,
                    earliestLocalPickupAt = earliestLocalPickupAt,
                    latestLocalPickupAt = latestLocalPickupAt,
                    earliestPickupAt = earliestPickupAt,
                    latestPickupAt = latestPickupAt,
                    cutoffPickupAt = cutoffPickupAt,
                    address = ShippingAddressQueries.findByToken(session, dbAddress.token),
                    addressToken = dbAddress.token,
                    pickupPoint = pickupPoint,
                    brandToken = dbBrand?.token,
                    shipmentToken = dbShipment?.token,
                    apiResponse = apiResponse,
                    timeZone = timeZone,
                    retailerToken = dbRetailer?.token,
                    vendorPickupId = vendorPickupId,
                    vendorName = vendorName,
                ),
            )
        }

        fun createForNewReturnOrder(
            session: WriteSession,
            dbExistingPickup: DbScheduledPickup,
            dbShipment: DbMonolithReplicatedShipment?,
        ): DbScheduledPickup {
            return session.save(
                DbScheduledPickup(
                    dbExistingPickup = dbExistingPickup,
                    shipmentToken = dbShipment?.token,
                ),
            )
        }
    }
}
