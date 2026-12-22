package com.faire.shipping.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.stripToAlphaNumeric
import com.faire.core.cache.WireAdapter
import com.faire.core.event.CerGerPublishableEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.currencyUnit
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializeAsJson
import com.faire.persistence.WriteSession
import com.faire.proto.data.DutyPayer
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Shipment
import com.faire.proto.easypost.EasyPostShipment
import com.faire.proto.easypost.EasyPostTracker
import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.shipments.MostValidShipmentTrackerSelector
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentEvent
import com.faire.shipments.backend_views.DbShipmentReplicatedView
import com.faire.shipments.backend_views.DbShipmentReplicatedView.Companion.mapToTrackingStatus
import com.faire.shipments.jobs.isFulfilledByBrand
import com.faire.shipments.normalizeForTrackingCodeLookup
import com.faire.shipments.toShipmentTrackingCarrier
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration.BrandOrRetailerTokenedMigratingEntity
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.annotations.Where
import org.jetbrains.annotations.VisibleForTesting
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.Table

@YawnEntity
@TagProductArea(ProductArea.SHIPPING)
@Entity
@Table(name = "shipments")
@LoggedEntity
class DbShippingShipment :
    DbShipmentReplicatedView,
    BrandOrRetailerTokenedMigratingEntity,
    CerGerPublishableEntity<ShipmentEvent> {
    @VisibleForTesting
    internal constructor() : super()

    private constructor(
        vendorReference: String?,
        dbBrandCurrency: CurrencyUnit,
        retailerCurrency: CurrencyUnit,
        trackingCode: String?,
        trackingCodeUpdatedAt: DateTime?,
        provider: ShipmentCarrier?,
        service: String?,
        easyPostTracker: EasyPostTracker?,
        isShipWithFaire: Boolean,
        fulfillmentMethod: Shipment.FulfillmentMethod,
        palletCount: Int?,
        shipmentType: Shipment.ShipmentType,
        labelPurchasedBy: Shipment.LabelPurchasedBy,
        originAddressToken: Token<ADDRESS>?,
        destinationAddressToken: Token<ADDRESS>?,
        brandProvidedShippingProviderName: String?,
        deliveryEtaAt: DateTime?,
        deliveredAt: DateTime?,
        returnedAt: DateTime?,
        handDelivered: Boolean,
        shippingLabelUrl: String?,
        shippingLabelPrintingPreference: Shipment.ShippingLabelPrintingPreference?,
        incoterm: EasyPostShipment.Options.Incoterms?,
        deliveryConfirmation: EasyPostShipment.Options.DeliveryConfirmation?,
        easyPostShipment: DbEasyPostShipment?,
        easyPostShipmentId: String?,
        easyPostOriginalRetailRateCents: Long?,
        easyPostOriginalListRateCents: Long?,
        easyPostOriginalRateCents: Long?,
        easyPostInflatedRateCents: Long?,
        inTransitAt: DateTime?,
        inTransitDetectedAt: DateTime?,
        pickupRequested: Boolean,
        dutyPayer: DutyPayer?,
        owningEntityToken: Token<*>?,
    ) : this() {
        this.id = Id.generate()
        this.token = Token.generate()
        this.vendorReference = vendorReference
        this.brandCurrency = dbBrandCurrency
        this.retailerCurrency = retailerCurrency
        this.trackingCode = trackingCode
        this.trackingCodeUpdatedAt = trackingCodeUpdatedAt
        this.provider = provider
        this.service = service
        this.easyPostTracker = easyPostTracker
        this.isShipWithFaire = isShipWithFaire
        this.fulfillmentMethod = fulfillmentMethod
        this.palletCount = palletCount
        this.shipmentType = shipmentType
        this.labelPurchasedBy = labelPurchasedBy
        this.originAddressToken = originAddressToken
        this.destinationAddressToken = destinationAddressToken
        this.brandProvidedShippingProviderName = brandProvidedShippingProviderName
        this.deliveryEtaAt = deliveryEtaAt
        this.deliveredAt = deliveredAt
        this.returnedAt = returnedAt
        this.handDelivered = handDelivered
        this.shippingLabelUrl = shippingLabelUrl
        this.shippingLabelPrintingPreference = shippingLabelPrintingPreference
        this.incoterm = incoterm
        this.deliveryConfirmation = deliveryConfirmation
        this.easyPostShipment = easyPostShipment
        this.easyPostShipmentId = easyPostShipmentId ?: this.easyPostShipmentId
        this.easyPostOriginalRetailRateCents = easyPostOriginalRetailRateCents
        this.easyPostOriginalListRateCents = easyPostOriginalListRateCents
        this.easyPostOriginalRateCents = easyPostOriginalRateCents
        this.easyPostInflatedRateCents = easyPostInflatedRateCents
        this.inTransitAt = inTransitAt
        this.inTransitDetectedAt = inTransitDetectedAt
        this.pickupRequested = pickupRequested
        this.dutyPayer = dutyPayer
        if (owningEntityToken != null) {
            setOwningEntity(owningEntityToken)
        }
    }

    @javax.persistence.Id
    override lateinit var id: Id<DbShippingShipment>

    @Column
    override var easyPostTrackerId: String? = null

    @Column
    @SerializeAsJson
    @LoggedEntity.Skip
    override var easyPostTracker: EasyPostTracker? = null
        set(value) {
            field = value
            easyPostTrackerId = value?.id
            trackingStatus = value?.status?.mapToTrackingStatus()
        }

    @Column
    override var trackingCode: String? = null
        protected set(value) {
            field = value?.stripToAlphaNumeric()
            normalizedTrackingCode = field?.normalizeForTrackingCodeLookup()
        }

    @Column
    @Enumerated(EnumType.STRING)
    override var shippingLabelPrintingPreference: Shipment.ShippingLabelPrintingPreference? = null

    @Column
    @Enumerated(EnumType.STRING)
    override var incoterm: EasyPostShipment.Options.Incoterms? = null

    @Column
    @Enumerated(EnumType.STRING)
    var deliveryConfirmation: EasyPostShipment.Options.DeliveryConfirmation? = null

    @Column
    var easyPostOriginalRetailRateCents: Long? = null

    @Column
    var easyPostOriginalListRateCents: Long? = null

    @Column
    var easyPostOriginalRateCents: Long? = null

    @Column
    var easyPostInflatedRateCents: Long? = null

    @Column
    var pickupRequested: Boolean = false

    @Column
    var returnProcessedAt: DateTime? = null

    @Column
    var isBrandProvidedTrackingCodeValid: Boolean? = null

    /**
     * The time when we detected that this shipment became "in transit".
     * There might be a delay between [inTransitAt] and [inTransitDetectedAt].
     */
    @Column
    var inTransitDetectedAt: DateTime? = null

    @Column
    @Enumerated(EnumType.STRING)
    var dutyPayer: DutyPayer? = null

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn
    var physicalMeasurements: DbShippingPhysicalMeasurements? = null

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "shipment")
    @Where(clause = "is_deleted = false")
    var shipmentTrackers: MutableList<DbShipmentTracker> = mutableListOf()
        protected set

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(
        name = "easyPostShipmentId",
        referencedColumnName = "shipmentId",
        insertable = false,
        updatable = false,
    )
    var easyPostShipmentRef: DbEasyPostShipment? = null
        protected set

    var easyPostShipment: DbEasyPostShipment?
        get() = easyPostShipmentRef
        set(value) {
            easyPostShipmentRef = value
            easyPostShipmentId = value?.shipmentId
        }

    fun updateTrackingCode(trackingCode: String?, now: DateTime) {
        this.trackingCode = trackingCode
        this.trackingCodeUpdatedAt = now
        this.easyPostTracker = null
    }

    fun updateRetailerCurrency(newRetailerCurrency: CurrencyUnit) {
        retailerCurrency = newRetailerCurrency
    }

    fun setCost(
        coveredCostShownToBrand: FaireMoney? = null,
        reportedBrandCost: FaireMoney? = null,
        packagingAndHandlingBrandCost: FaireMoney? = null,
    ): DbShippingShipment {
        if (reportedBrandCost != null) {
            require(fulfillmentMethod.isFulfilledByBrand())
            require(reportedBrandCost.currencyUnit() == brandCurrency)
            this.reportedCostBrandMinor = reportedBrandCost.amountCents
        }
        if (packagingAndHandlingBrandCost != null) {
            require(packagingAndHandlingBrandCost.currencyUnit() == brandCurrency)
            this.packagingAndHandlingFeeBrandMinor = packagingAndHandlingBrandCost.amountCents
        }
        if (coveredCostShownToBrand != null) {
            require(coveredCostShownToBrand.currencyUnit() == brandCurrency)
            this.coveredCostShownBrandMinor = coveredCostShownToBrand.amountCents!!
        }
        return this
    }

    fun setFaireCost(faireBrandCost: FaireMoney, faireUsdCost: FaireMoney) {
        require(faireBrandCost.currencyUnit() == brandCurrency)
        require(faireUsdCost.currencyUnit() == USD)
        this.faireCostBrandMinor = faireBrandCost.amountCents
        this.faireCostCents = faireUsdCost.amountCents
    }

    fun updateInTransitAt(inTransitAt: DateTime, now: DateTime) {
        this.inTransitAt = inTransitAt
        inTransitDetectedAt = now
    }

    internal fun restoreInTransit(inTransitAt: DateTime?, inTransitDetectedAt: DateTime?) {
        this.inTransitAt = inTransitAt
        this.inTransitDetectedAt = inTransitDetectedAt
    }

    fun setInTransitAt(inTransitAt: DateTime, now: DateTime) {
        if (this.inTransitAt == null || this.inTransitAt!!.isAfter(inTransitAt)) {
            updateInTransitAt(inTransitAt, now)
        }
    }

    fun setDeliveredAt(deliveredAt: DateTime, now: DateTime) {
        if (inTransitAt == null) {
            setInTransitAt(deliveredAt, now)
        }
        this.deliveredAt = deliveredAt
    }

    fun resolveBrandProvidedTrackingCarrier(
        useEasyPostTracker: Boolean = true,
    ): ShipmentTracker.ShipmentTrackingCarrier? {
        val shipmentCarrier = provider
            ?: easyPostTracker?.takeIf { useEasyPostTracker }?.let { ShipmentCarrier.carrierFromString(it.carrier) }
            ?: ShipmentCarrier.fromClientString(brandProvidedShippingProviderName)
        return shipmentCarrier?.toShipmentTrackingCarrier()
    }

    override fun getEvent(wireAdapter: WireAdapter): ShipmentEvent {
        return ShipmentEvent(
            token = token,
            version = version,
            state = state,
            inTransitAt = inTransitAt,
            deliveredAt = deliveredAt,
            deliveryEtaAt = deliveryEtaAt,
            failedAt = failedAt,
            returnedAt = returnedAt,
            owningEntityIdentifier = retailerOwnerToken() ?: brandOwnerToken(),
            originAddressToken = originAddressToken,
            destinationAddressToken = destinationAddressToken,
            easyPostShipmentId = easyPostShipmentId,
            easyPostTrackerId = easyPostTrackerId,
            easyPostTracker = easyPostTracker,
            trackingCode = trackingCode,
            normalizedTrackingCode = normalizedTrackingCode,
            shippingLabelUrl = shippingLabelUrl,
            provider = provider,
            incoterm = incoterm,
            vendorReference = vendorReference,
            shippingLabelPrintingPreference = shippingLabelPrintingPreference,
            trackingCodeHasAssociatedShipments = trackingCodeHasAssociatedShipments,
            brandProvidedShippingProviderName = brandProvidedShippingProviderName,
            service = service,
            fulfillmentMethod = fulfillmentMethod,
            palletCount = palletCount,
            shipmentType = shipmentType,
            labelPurchasedBy = labelPurchasedBy,
            handDelivered = handDelivered,
            isShipWithFaire = isShipWithFaire,
            reportedCostBrandMinor = reportedCostBrandMinor,
            packagingAndHandlingFeeBrandMinor = packagingAndHandlingFeeBrandMinor,
            brandCurrency = brandCurrency?.code,
            retailerCurrency = retailerCurrency.code,
            coveredCostShownBrandMinor = coveredCostShownBrandMinor,
            faireCostBrandMinor = faireCostBrandMinor,
            faireCostUsdMinor = faireCostCents,
            trackingStatus = trackingStatus,
            cancelledAt = cancelledAt,
            trackingCodeUpdatedAt = trackingCodeUpdatedAt,
            trackerCreationFailedAt = trackerCreationFailedAt,
            deliveryConfirmation = deliveryConfirmation,
            pickupRequested = pickupRequested,
            sendReminders = sendReminders,
            valueOfGoodsMinor = valueOfGoodsMinor,
            valueOfGoodsCurrency = valueOfGoodsCurrency?.code,
            easyPostEstimatedRetailRateCents = easyPostEstimatedRetailRateCents,
            easyPostOriginalRetailRateCents = easyPostOriginalRetailRateCents,
            easyPostOriginalListRateCents = easyPostOriginalListRateCents,
            easyPostOriginalRateCents = easyPostOriginalRateCents,
            easyPostInflatedRateCents = easyPostInflatedRateCents,
            easyPostShipment = easyPostShipment?.toEvent(),
            shipmentTracker = getMostValidLiveShipmentTracker()?.toReplicationEvent(),
        )
    }

    internal fun addShipmentTracker(dbShipmentTracker: DbShipmentTracker) {
        if (dbShipmentTracker !in shipmentTrackers) {
            shipmentTrackers.add(dbShipmentTracker)
        }
    }

    private fun getMostValidLiveShipmentTracker(): DbShipmentTracker? {
        return MostValidShipmentTrackerSelector.select(
            candidates = shipmentTrackers.filterNot { it.isDeleted },
            shipmentTrackingCode = trackingCode,
            shipmentProvider = provider,
            trackingCode = { it.trackingCode },
            status = { it.status },
            createdAt = { it.createdAt },
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            dbBrandCurrency: CurrencyUnit = USD,
            retailerCurrency: CurrencyUnit = USD,
            easyPostShipmentId: String? = null,
            vendorReference: String? = null,
            trackingCode: String? = null,
            trackingCodeUpdatedAt: DateTime? = null,
            provider: ShipmentCarrier? = null,
            service: String? = null,
            easyPostTracker: EasyPostTracker? = null,
            isShipWithFaire: Boolean = false,
            fulfillmentMethod: Shipment.FulfillmentMethod = Shipment.FulfillmentMethod.FULFILLMENT_METHOD_UNKNOWN,
            palletCount: Int? = null,
            shipmentType: Shipment.ShipmentType = Shipment.ShipmentType.PARCEL,
            labelPurchasedBy: Shipment.LabelPurchasedBy = Shipment.LabelPurchasedBy.LABEL_PURCHASED_BY_UNKNOWN,
            brandOwnerToken: Token<BRAND>? = null,
            retailerOwnerToken: Token<RETAILER>? = null,
            originAddressToken: Token<ADDRESS>? = null,
            destinationAddressToken: Token<ADDRESS>? = null,
            brandProvidedShippingProviderName: String? = null,
            deliveryEtaAt: DateTime? = null,
            deliveredAt: DateTime? = null,
            returnedAt: DateTime? = null,
            handDelivered: Boolean = false,
            shippingLabelUrl: String? = null,
            shippingLabelPrintingPreference: Shipment.ShippingLabelPrintingPreference? = null,
            incoterm: EasyPostShipment.Options.Incoterms? = null,
            deliveryConfirmation: EasyPostShipment.Options.DeliveryConfirmation? = null,
            easyPostShipment: DbEasyPostShipment? = null,
            easyPostOriginalRetailRateCents: Long? = null,
            easyPostOriginalListRateCents: Long? = null,
            easyPostOriginalRateCents: Long? = null,
            easyPostInflatedRateCents: Long? = null,
            inTransitAt: DateTime? = null,
            inTransitDetectedAt: DateTime? = null,
            pickupRequested: Boolean = false,
            dutyPayer: DutyPayer? = null,
        ): DbShippingShipment {
            check(retailerOwnerToken == null || brandOwnerToken == null)
            return session.save(
                DbShippingShipment(
                    vendorReference = vendorReference,
                    dbBrandCurrency = dbBrandCurrency,
                    retailerCurrency = retailerCurrency,
                    trackingCode = trackingCode,
                    trackingCodeUpdatedAt = trackingCodeUpdatedAt,
                    provider = provider,
                    service = service,
                    easyPostTracker = easyPostTracker,
                    isShipWithFaire = isShipWithFaire,
                    fulfillmentMethod = fulfillmentMethod,
                    palletCount = palletCount,
                    shipmentType = shipmentType,
                    labelPurchasedBy = labelPurchasedBy,
                    originAddressToken = originAddressToken,
                    destinationAddressToken = destinationAddressToken,
                    brandProvidedShippingProviderName = brandProvidedShippingProviderName,
                    deliveryEtaAt = deliveryEtaAt,
                    deliveredAt = deliveredAt,
                    returnedAt = returnedAt,
                    handDelivered = handDelivered,
                    shippingLabelUrl = shippingLabelUrl,
                    shippingLabelPrintingPreference = shippingLabelPrintingPreference,
                    incoterm = incoterm,
                    deliveryConfirmation = deliveryConfirmation,
                    easyPostShipment = easyPostShipment,
                    easyPostShipmentId = easyPostShipmentId,
                    easyPostOriginalRetailRateCents = easyPostOriginalRetailRateCents,
                    easyPostOriginalListRateCents = easyPostOriginalListRateCents,
                    easyPostOriginalRateCents = easyPostOriginalRateCents,
                    easyPostInflatedRateCents = easyPostInflatedRateCents,
                    inTransitAt = inTransitAt,
                    inTransitDetectedAt = inTransitDetectedAt,
                    pickupRequested = pickupRequested,
                    dutyPayer = dutyPayer,
                    owningEntityToken = retailerOwnerToken ?: brandOwnerToken,
                ),
            )
        }
    }
}
