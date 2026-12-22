package com.faire.shipments.backend_views

import com.faire.common.Token
import com.faire.common.TokenType.SCHEDULED_PICKUP
import com.faire.common.enumValueOrNull
import com.faire.core.money.moneyOf
import com.faire.payments.payout_view.ScheduledPickupPayoutView
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.proto.easypost.EasyPostPickup
import com.faire.proto.shipping.ScheduledPickupShipment.PickupState
import com.faire.proto.shipping.api.ShipmentPickupCarrier
import com.faire.proto.shipping.api.ShipmentPickupLocation.PickupPoint
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import javax.persistence.Column
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.MappedSuperclass

@MappedSuperclass
abstract class DbScheduledPickupReplicationView : DbTimestampedEntity(), DbEntity, DbExposedEntity<SCHEDULED_PICKUP> {
    @Column
    override lateinit var token: Token<SCHEDULED_PICKUP>

    @Column
    @Enumerated(EnumType.STRING)
    @Deprecated("use state instead")
    var status: EasyPostPickup.Status? = null

    @Column(name = "pickup_state")
    @Enumerated(EnumType.STRING)
    lateinit var state: PickupState
        protected set

    @Column
    @Deprecated("use vendorPickupId instead")
    var easyPostId: String? = null

    @Column
    var vendorName: String? = null

    @Column
    @Deprecated("use UTC-based latestPickupAt instead")
    var latestLocalPickupAt: String? = null

    @Column
    var cutoffPickupAt: String? = null

    @Column(name = "pickup_point")
    @Enumerated(EnumType.STRING)
    var pickupPoint: PickupPoint? = null
        protected set

    @Column
    @Deprecated("use UTC-based earliestPickupAt instead")
    var earliestLocalPickupAt: String? = null

    @Column
    var earliestPickupAt: DateTime? = null

    @Column
    var latestPickupAt: DateTime? = null

    @Column
    var timeZone: DateTimeZone? = null
        protected set

    @Column
    var apiResponse: String? = null

    @Column
    var costCents: Long? = null
        protected set

    @Column(nullable = false)
    var currency: CurrencyUnit = CurrencyUnit.USD

    @Column
    var vendorPickupId: String? = null

    fun getPickupVendorName(): String? {
        return when (enumValueOrNull<ShipmentPickupCarrier>(vendorName)) {
            ShipmentPickupCarrier.DHLEXPRESS -> "DHL"
            ShipmentPickupCarrier.FEDEX -> "FedEx"
            ShipmentPickupCarrier.UPS,
            ShipmentPickupCarrier.SHIPMENT_PICKUP_CARRIER_UNKNOWN,
            null,
            -> vendorName
        }
    }

    fun getPrettyVendorPickupId(): String? {
        val carrier = enumValueOrNull<ShipmentPickupCarrier>(vendorName)
        return if (carrier == ShipmentPickupCarrier.FEDEX && vendorPickupId?.contains("|") == true) {
            // FedEx Express pickups have a `location` complementing the confirmation number
            val ids = vendorPickupId!!.split("|")
            "${ids.first()} (location: ${ids.getOrNull(1)})"
        } else {
            vendorPickupId
        }
    }

    fun toPayoutView(): ScheduledPickupPayoutView? {
        return if (costCents != null) {
            ScheduledPickupPayoutView(
                scheduledPickupCost = moneyOf(costCents!!, currency),
                scheduledPickupCreatedAt = createdAt,
                scheduledPickupToken = token,
            )
        } else {
            null
        }
    }
}
