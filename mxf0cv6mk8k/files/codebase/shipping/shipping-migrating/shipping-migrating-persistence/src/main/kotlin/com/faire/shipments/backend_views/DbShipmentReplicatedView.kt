package com.faire.shipments.backend_views

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.stripToAlphaNumeric
import com.faire.common.toToken
import com.faire.core.money.currencyUnit
import com.faire.core.money.moneyOf
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.ReadSession
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Shipment
import com.faire.proto.data.Shipment.TrackingStatus
import com.faire.proto.data.ShipmentState
import com.faire.proto.easypost.EasyPostShipment
import com.faire.proto.easypost.EasyPostTracker
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentTrackingStates
import com.faire.shipments.backend_views.DbShipmentReplicatedView.Companion.ShipmentOwningEntityType.OWNING_ENTITY_TYPE_UNKNOWN
import com.faire.shipments.canBeCancelled
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.MappedSuperclass
import javax.persistence.Version

@MappedSuperclass
abstract class DbShipmentReplicatedView :
    DbTimestampedEntity(),
    DbExposedEntity<TokenType.SHIPMENT> {

    fun ownerToken(): Token<*>? = brandOwnerToken() ?: retailerOwnerToken()

    @Column
    @Version
    var version: Long = 0

    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<TokenType.SHIPMENT>

    @Column
    var vendorReference: String? = null

    /**
     * What fulfillment flow was used to purchase this shipment. Used to determine state transitions, and what information
     * is required for shipment creation.
     */
    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var fulfillmentMethod = Shipment.FulfillmentMethod.FULFILLMENT_METHOD_UNKNOWN

    @Column
    var palletCount: Int? = null

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var shipmentType = Shipment.ShipmentType.PARCEL

    @Column
    var handDelivered = false

    @Column
    var brandCurrency: CurrencyUnit? = null
        protected set

    @Column
    var retailerCurrency: CurrencyUnit = USD
        protected set

    @Column
    var coveredCostShownBrandMinor: Long = 0

    @Column
    var easyPostEstimatedRetailRateCents: Long? = null

    @Column
    var faireCostCents: Long? = null
        set(value) {
            field = value
            easyPostEstimatedRetailRateCents = value
        }

    @Column
    var faireCostBrandMinor: Long? = null

    /**
     * SoYo/Auto-reimbursement: the amount that the brand reported it spent on the shipment
     * Other: null
     *
     * Currency: brandCurrency
     */
    @Column
    var reportedCostBrandMinor: Long? = null

    /**
     * the shippingAndHandlingCost reported by the brand,
     * Currency: brandCurrency.
     */
    @Column
    var packagingAndHandlingFeeBrandMinor: Long? = null

    /**
     * Do not use this directly; it's just a backing field. Use [valueOfGoods] instead.
     * The value of goods in this shipment in minor units of its [valueOfGoodsCurrency] (e.g. cents for USD).
     */
    @Column
    var valueOfGoodsMinor: Long? = null
        protected set

    /**
     * Do not use this directly; it's just a backing field. Use [valueOfGoods] instead.
     * The currency of the value of goods in this shipment.
     */
    @Column
    var valueOfGoodsCurrency: CurrencyUnit? = null
        protected set

    /**
     * The total value of the goods in this shipment.
     */
    var valueOfGoods: FaireMoney?
        get() {
            val value = valueOfGoodsMinor ?: return null
            val currency = valueOfGoodsCurrency ?: return null

            return moneyOf(value, currency)
        }
        set(value) {
            valueOfGoodsMinor = value?.amountCents
            valueOfGoodsCurrency = if (value?.currency == null) {
                null
            } else {
                value.currencyUnit()
            }
        }

    @Column
    var easyPostShipmentId: String? = null

    @Column
    var easyPostTrackerId: String? = null
        protected set

    abstract val easyPostTracker: EasyPostTracker?

    @Column
    var trackingCode: String? = null
        protected set(value) {
            field = value?.stripToAlphaNumeric()
        }

    @Column
    var normalizedTrackingCode: String? = null
        protected set

    @Column
    var shippingLabelUrl: String? = null

    @Column
    @Enumerated(EnumType.STRING)
    var provider: ShipmentCarrier? = null

    @Column
    @Enumerated(EnumType.STRING)
    var incoterm: EasyPostShipment.Options.Incoterms? = null

    @Column
    @Enumerated(EnumType.STRING)
    var shippingLabelPrintingPreference: Shipment.ShippingLabelPrintingPreference? = null

    @Column
    var brandProvidedShippingProviderName: String? = null

    @Column
    var service: String? = null

    @Column
    var isShipWithFaire: Boolean = false

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var labelPurchasedBy: Shipment.LabelPurchasedBy = Shipment.LabelPurchasedBy.LABEL_PURCHASED_BY_UNKNOWN

    @Column
    var originAddressToken: Token<ADDRESS>? = null
        protected set

    @Column
    var destinationAddressToken: Token<ADDRESS>? = null
        protected set

    @Column
    var trackerCreationFailedAt: DateTime? = null

    @Column
    @Enumerated(EnumType.STRING)
    var state: ShipmentState.State = ShipmentState.State.NEW

    @Column
    var deliveryEtaAt: DateTime? = null

    @Column
    @Enumerated(EnumType.STRING)
    var trackingStatus: Shipment.TrackingStatus? = null

    /**
     * The time when this shipment became "in transit". This time is provided by EasyPost and is often incorrect due to
     * them sometimes reporting it in local time and sometimes UTC.
     */
    @Column
    var inTransitAt: DateTime? = null
        protected set

    @Column
    var deliveredAt: DateTime? = null

    @Column
    open var cancelledAt: DateTime? = null

    @Column
    var trackingCodeUpdatedAt: DateTime? = null
        protected set(value) {
            if (this.trackingCode != null) {
                field = value
            }
        }

    @Column
    var failedAt: DateTime? = null

    @Column
    var returnedAt: DateTime? = null

    /**
     * Whether the tracking code is associated to other shipments. Populated by carrier-specific
     * track APIs (e.g. UPS Track for UPS, FedEx Track for FedEx). `null` means we have not yet
     * been able to determine this for the tracking code.
     */
    @Column
    var trackingCodeHasAssociatedShipments: Boolean? = null

    /**
     * Controls whether we should send email reminders for this shipment. Flipped via the admin
     * "set send reminders" endpoint.
     */
    @Column
    var sendReminders: Boolean = true

    @Column
    private var owningEntityIdentifier: String? = null

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    private var owningEntityType: ShipmentOwningEntityType = OWNING_ENTITY_TYPE_UNKNOWN

    final fun setOwningEntity(ownerToken: Token<*>) {
        this.owningEntityType = when (ownerToken.type()) {
            BRAND -> ShipmentOwningEntityType.BRAND
            RETAILER -> ShipmentOwningEntityType.RETAILER
            else -> { throw IllegalArgumentException("Invalid owner identifier") }
        }
        this.owningEntityIdentifier = ownerToken.id
    }

    fun retailerOwnerToken(): Token<RETAILER>? {
        return if (owningEntityType == ShipmentOwningEntityType.RETAILER) {
            owningEntityIdentifier?.toToken()
        } else {
            null
        }
    }

    fun brandOwnerToken(): Token<BRAND>? {
        return if (owningEntityType == ShipmentOwningEntityType.BRAND) {
            owningEntityIdentifier?.toToken()
        } else {
            null
        }
    }

    companion object {
        val VALID_SHIPMENT_TRACKING_STATES = ShipmentTrackingStates.VALID_SHIPMENT_TRACKING_STATES

        fun EasyPostTracker.Status.mapToTrackingStatus(): TrackingStatus {
            return when (this) {
                EasyPostTracker.Status.unknown -> TrackingStatus.UNKNOWN
                EasyPostTracker.Status.pre_transit -> TrackingStatus.PRE_TRANSIT
                EasyPostTracker.Status.in_transit -> TrackingStatus.IN_TRANSIT
                EasyPostTracker.Status.out_for_delivery -> TrackingStatus.OUT_FOR_DELIVERY
                EasyPostTracker.Status.delivered -> TrackingStatus.DELIVERED
                EasyPostTracker.Status.available_for_pickup -> TrackingStatus.AVAILABLE_FOR_PICKUP
                EasyPostTracker.Status.return_to_sender -> TrackingStatus.RETURN_TO_SENDER
                EasyPostTracker.Status.failure -> TrackingStatus.FAILURE
                EasyPostTracker.Status.cancelled -> TrackingStatus.CANCELLED
                EasyPostTracker.Status.error -> TrackingStatus.ERROR
            }
        }

        fun DbShipmentReplicatedView.getOriginCountry(session: ReadSession): ISO3166Alpha3? {
            return originAddressToken?.let { addressToken ->
                ShippingAddressQueries.findByTokenOrNull(session, addressToken)?.country?.iso3166alpha3
            }
        }

        fun DbShipmentReplicatedView.getDestinationCountry(session: ReadSession): ISO3166Alpha3? {
            return destinationAddressToken?.let { addressToken ->
                ShippingAddressQueries.findByTokenOrNull(session, addressToken)?.country?.iso3166alpha3
            }
        }

        enum class ShipmentOwningEntityType {
            OWNING_ENTITY_TYPE_UNKNOWN,
            RETAILER,
            BRAND,
            ;

            fun ownerToken(identifier: String?): Token<*>? {
                return when (this) {
                    BRAND -> identifier?.toToken<TokenType.BRAND>()
                    RETAILER -> identifier?.toToken<TokenType.RETAILER>()
                    OWNING_ENTITY_TYPE_UNKNOWN -> null
                }
            }
        }
    }

    /**
     * Whether this shipment may still be cancelled.
     *
     * Cancellation normally stops once the shipment has reached [ShipmentState.State.IN_TRANSIT] or later. A shipment
     * whose carrier never scanned the label can still be advanced by cost finalization, leaving it past `IN_TRANSIT`
     * with no [inTransitAt]; [allowShipmentsThatNeverShipped] lets an operator cancel that cohort while shipments that
     * physically moved, and anything already delivered or returned, stay uncancellable.
     */
    fun canBeCancelled(allowShipmentsThatNeverShipped: Boolean): Boolean = state.canBeCancelled(
        inTransitAt = inTransitAt,
        allowShipmentsThatNeverShipped = allowShipmentsThatNeverShipped,
    )
}
