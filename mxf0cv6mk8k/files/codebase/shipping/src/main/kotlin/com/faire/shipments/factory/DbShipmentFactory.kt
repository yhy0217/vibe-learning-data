package com.faire.shipments.factory

import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toCurrencyUnit
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.currencyUnit
import com.faire.core.money.moneyOf
import com.faire.core.time.Clock
import com.faire.money.MoneyChanger
import com.faire.persistence.WriteSession
import com.faire.proto.data.DutyPayer
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Shipment
import com.faire.proto.data.Shipment.FulfillmentMethod.AUTO_REIMBURSEMENT
import com.faire.proto.data.Shipment.FulfillmentMethod.FULFILLED_BY_FAIRE
import com.faire.proto.data.Shipment.FulfillmentMethod.FULFILLMENT_METHOD_UNKNOWN
import com.faire.proto.data.Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN
import com.faire.proto.data.Shipment.FulfillmentMethod.SHIP_WITH_FAIRE
import com.faire.proto.data.Shipment.FulfillmentMethod.THIRD_PARTY_BILLING
import com.faire.proto.easypost.EasyPostShipment.Options.Incoterms
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentEvent
import com.faire.shipments.brand_orders.BrandOrderConversionRates
import com.faire.shipments.factory.ShipmentEntityWriter.ShipmentUpdateResult
import com.faire.shipments.jobs.isFulfilledByBrand
import com.faire.shipping.proto.CreateShipmentsRpcRequest
import com.faire.shipping.proto.ShipmentToCreate
import com.faire.shipping.proto.UpdateShipmentsRpcRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.USD

@Singleton
@TagProductArea(ProductArea.SHIPPING)
class DbShipmentFactory @Inject internal constructor(
    private val shipmentEntityWriter: ShipmentEntityWriter,
    private val clock: Clock,
    private val moneyChanger: MoneyChanger,
) {
    /**
     * Creates each shipment in [request], demuxing per-shipment by [ShipmentToCreate.fulfillmentMethod]
     * into the appropriate write path.
     */
    /**
     * Applies each shipment update in [request] via [shipmentEntityWriter]. Each entry identifies
     * the target shipment by token and carries only the fields to apply.
     */
    internal fun updateShipments(
        session: WriteSession,
        request: UpdateShipmentsRpcRequest,
    ): List<ShipmentUpdateResult> = request.shipments.map { shipment ->
        shipmentEntityWriter.updateShipment(session, shipment)
    }

    fun createShipments(
        session: WriteSession,
        request: CreateShipmentsRpcRequest,
    ): List<ShipmentEvent> = request.shipments.map { shipment ->
        when (shipment.fulfillmentMethod) {
            THIRD_PARTY_BILLING -> createForThirdPartyFulfillment(session, request, shipment)
            AUTO_REIMBURSEMENT -> createForAutoReimbursement(session, request, shipment)
            FULFILLMENT_METHOD_UNKNOWN,
            SHIP_WITH_FAIRE,
            SHIP_ON_YOUR_OWN,
            FULFILLED_BY_FAIRE,
            null,
            -> createShipmentDefault(session, request, shipment)
        }
    }

    // TODO(llawson): createForThirdPartyFulfillment and createForAutoReimbursement diverge from createShipment
    // in only a few flat fields each — once both flows have shipped on the new path, evaluate
    // collapsing all three into createShipment with the discriminator-driven branches inline.
    private fun createForThirdPartyFulfillment(
        session: WriteSession,
        request: CreateShipmentsRpcRequest,
        shipment: ShipmentToCreate,
    ): ShipmentEvent {
        val trackingCode = checkNotNull(shipment.trackingCode) {
            "Must have a tracking code for third party fulfillment"
        }
        val shipmentCarrier = checkNotNull(ShipmentCarrier.carrierFromString(shipment.provider)) {
            "Must have a valid carrier for third party fulfillment"
        }

        return shipmentEntityWriter.createShipment(
            session = session,
            request = ShipmentEntityWriteRequest(
                provider = shipmentCarrier,
                trackingCode = trackingCode,
                trackingCodeUpdatedAt = clock.currentDateTime(),
                easyPostTracker = shipment.easyPostTracker,
                isShipWithFaire = true,
                labelPurchasedBy = Shipment.LabelPurchasedBy.FAIRE,
                fulfillmentMethod = THIRD_PARTY_BILLING,
                palletCount = shipment.palletCount,
                shipmentType = shipment.resolvedShipmentType(),
                retailerCurrency = request.requireRetailerCurrency(),
                brandCurrency = request.requireBrandCurrency(),
                brandOwnerToken = request.requireBrandOwnerToken(),
                originAddressToken = request.originAddressTokenAsToken(),
                destinationAddressToken = request.requireDestinationAddressToken(),
                coveredCostShownToBrand = shipment.coveredCostShownToBrand,
                reportedBrandCost = null,
                packagingAndHandlingBrandCost = shipment.packagingAndHandlingCost,
            ),
        )
    }

    fun createForReturn(
        session: WriteSession,
        shipment: Shipment,
        retailerToken: Token<RETAILER>,
        retailerCurrency: CurrencyUnit,
        faireCostInUsd: FaireMoney? = null,
    ): ShipmentEvent {
        val coveredCost = shipment.costCents?.let { moneyOf(it, USD) } ?: moneyOf(0L, USD)
        return shipmentEntityWriter.createShipment(
            session = session,
            request = ShipmentEntityWriteRequest(
                provider = ShipmentCarrier.fromClientString(shipment.provider),
                fulfillmentMethod = SHIP_ON_YOUR_OWN,
                labelPurchasedBy = Shipment.LabelPurchasedBy.FAIRE,
                brandProvidedShippingProviderName = shipment.brandProvidedShippingProviderName,
                trackingCode = shipment.trackingCode,
                trackingCodeUpdatedAt = clock.currentDateTime(),
                deliveryEtaAt = shipment.deliveryEtaAt?.let { DateTimes.fromMillis(it) },
                deliveredAt = shipment.deliveredAt?.let { DateTimes.fromMillis(it) },
                returnedAt = shipment.returnedAt?.let { DateTimes.fromMillis(it) },
                shippingLabelUrl = shipment.shippingLabelUrl,
                easyPostSourceShipment = shipment.toEasyPostSourceShipment(),
                easyPostTracker = shipment.easyPostTracker,
                shippingLabelPrintingPreference = shipment.shippingLabelPrintingPreference,
                handDelivered = shipment.handDelivered ?: false,
                incoterm = shipment.incoterm,
                palletCount = shipment.palletCount,
                isShipWithFaire = false,
                retailerCurrency = retailerCurrency,
                brandCurrency = USD,
                retailerOwnerToken = retailerToken,
                destinationAddressToken = null,
                coveredCostShownToBrand = coveredCost,
                reportedBrandCost = moneyOf(0L, USD),
                // Return orders are denominated in USD, so brand cost == USD cost.
                faireBrandCost = faireCostInUsd,
                faireUsdCost = faireCostInUsd,
            ),
        )
    }

    private fun createShipmentDefault(
        session: WriteSession,
        request: CreateShipmentsRpcRequest,
        shipment: ShipmentToCreate,
    ): ShipmentEvent {
        val brandCurrency = request.requireBrandCurrency()
        val inTransitAt = shipment.inTransitAt?.let { DateTimes.fromMillis(it) }
        val (shipmentPurchaser, fulfillmentMethod) = getPurchaserAndFulfillmentMethod(shipment)

        val dutyPayer = when (shipment.incoterm) {
            Incoterms.DDP -> DutyPayer.DUTY_PAYER_FAIRE
            Incoterms.DDU, Incoterms.DAP -> DutyPayer.DUTY_PAYER_RETAILER
            Incoterms.INCOTERMS_UNKNOWN, null -> null
        }

        val brandPrice = shipment.brandPrice
        val reportedBrandCost = if (fulfillmentMethod.isFulfilledByBrand()) {
            if (brandPrice != null) {
                require(brandPrice.currencyUnit() == brandCurrency)
                brandPrice
            } else {
                moneyOf(0L, brandCurrency)
            }
        } else {
            null
        }

        return shipmentEntityWriter.createShipment(
            session = session,
            request = ShipmentEntityWriteRequest(
                provider = ShipmentCarrier.carrierFromString(shipment.provider),
                brandProvidedShippingProviderName = shipment.brandProvidedShippingProviderName,
                service = shipment.service,
                trackingCode = shipment.trackingCode,
                trackingCodeUpdatedAt = clock.currentDateTime(),
                deliveryEtaAt = shipment.deliveryEtaAt?.let { DateTimes.fromMillis(it) },
                inTransitAt = inTransitAt,
                inTransitDetectedAt = if (inTransitAt != null) clock.currentDateTime() else null,
                deliveredAt = shipment.deliveredAt?.let { DateTimes.fromMillis(it) },
                returnedAt = shipment.returnedAt?.let { DateTimes.fromMillis(it) },
                shippingLabelUrl = shipment.shippingLabelUrl,
                easyPostSourceShipment = shipment.easyPostSourceShipment,
                easyPostTracker = shipment.easyPostTracker,
                deliveryConfirmation = shipment.deliveryConfirmation,
                incoterm = shipment.incoterm,
                shippingLabelPrintingPreference = shipment.shippingLabelPrintingPreference,
                handDelivered = shipment.handDelivered ?: false,
                pickupRequested = shipment.pickupRequested ?: false,
                isShipWithFaire = shipment.isShipWithFaire ?: false,
                labelPurchasedBy = shipmentPurchaser,
                fulfillmentMethod = fulfillmentMethod,
                palletCount = shipment.palletCount,
                shipmentType = shipment.resolvedShipmentType(),
                retailerCurrency = request.requireRetailerCurrency(),
                brandCurrency = brandCurrency,
                easyPostOriginalRetailRateCents = shipment.easyPostOriginalRetailRate?.amountCents,
                easyPostOriginalListRateCents = shipment.easyPostOriginalListRate?.amountCents,
                easyPostOriginalRateCents = shipment.easyPostOriginalRate?.amountCents,
                easyPostInflatedRateCents = shipment.easyPostInflatedRate?.amountCents,
                vendorReference = shipment.vendorReference,
                dutyPayer = dutyPayer,
                brandOwnerToken = request.requireBrandOwnerToken(),
                originAddressToken = request.originAddressTokenAsToken(),
                destinationAddressToken = request.requireDestinationAddressToken(),
                measurements = shipment.measurements,
                coveredCostShownToBrand = shipment.coveredCostShownToBrand,
                reportedBrandCost = reportedBrandCost,
                packagingAndHandlingBrandCost = shipment.packagingAndHandlingCost,
                faireBrandCost = shipment.faireCostInBrandCurrency,
                faireUsdCost = shipment.faireCostInUsd,
            ),
        )
    }

    private fun getPurchaserAndFulfillmentMethod(
        shipment: ShipmentToCreate,
    ): Pair<Shipment.LabelPurchasedBy, Shipment.FulfillmentMethod> {
        return if (shipment.fulfillmentMethod == FULFILLED_BY_FAIRE) {
            Shipment.LabelPurchasedBy.FAIRE to FULFILLED_BY_FAIRE
        } else if (shipment.isShipWithFaire == true) {
            Shipment.LabelPurchasedBy.FAIRE to SHIP_WITH_FAIRE
        } else {
            Shipment.LabelPurchasedBy.BRAND to SHIP_ON_YOUR_OWN
        }
    }

    fun createForBuyback(
        session: WriteSession,
        shipment: Shipment,
        conversionRates: BrandOrderConversionRates,
        brandToken: Token<BRAND>,
        brandCurrency: CurrencyUnit,
    ): ShipmentEvent {
        checkNotNull(shipment.easyPostShipmentId) {
            "Maker buyback return can't create a shipment entity without an EasyPost shipment ID"
        }

        val coveredAndReportedCost = shipment.costCents?.let { moneyOf(it, brandCurrency) }
            ?: moneyOf(0L, brandCurrency)

        val faireCostInBrandCurrency = shipment.faireCostInBrandCurrency
        val faireCostInUsd = faireCostInBrandCurrency?.let {
            moneyChanger.convertWithRate(it, conversionRates.brandToUsd)
        }

        return shipmentEntityWriter.createShipment(
            session = session,
            request = ShipmentEntityWriteRequest(
                provider = ShipmentCarrier.fromClientString(shipment.provider),
                fulfillmentMethod = SHIP_ON_YOUR_OWN,
                labelPurchasedBy = Shipment.LabelPurchasedBy.FAIRE,
                brandProvidedShippingProviderName = shipment.brandProvidedShippingProviderName,
                service = shipment.service,
                trackingCode = shipment.trackingCode,
                trackingCodeUpdatedAt = clock.currentDateTime(),
                shippingLabelUrl = shipment.shippingLabelUrl,
                easyPostSourceShipment = shipment.toEasyPostSourceShipment(),
                easyPostTracker = shipment.easyPostTracker,
                deliveryConfirmation = shipment.deliveryConfirmation,
                incoterm = shipment.incoterm,
                palletCount = shipment.palletCount,
                shippingLabelPrintingPreference = shipment.shippingLabelPrintingPreference,
                handDelivered = false,
                isShipWithFaire = false,
                easyPostEstimatedRetailRateCents = shipment.easyPostEstimatedRetailRate?.amountCents,
                easyPostOriginalRetailRateCents = shipment.easyPostOriginalRetailRate?.amountCents,
                easyPostOriginalListRateCents = shipment.easyPostOriginalListRate?.amountCents,
                easyPostOriginalRateCents = shipment.easyPostOriginalRate?.amountCents,
                easyPostInflatedRateCents = shipment.easyPostInflatedRate?.amountCents,
                retailerCurrency = USD,
                brandCurrency = brandCurrency,
                brandOwnerToken = brandToken,
                destinationAddressToken = null,
                coveredCostShownToBrand = coveredAndReportedCost,
                reportedBrandCost = coveredAndReportedCost,
                faireBrandCost = faireCostInBrandCurrency,
                faireUsdCost = faireCostInUsd,
            ),
        )
    }

    private fun createForAutoReimbursement(
        session: WriteSession,
        request: CreateShipmentsRpcRequest,
        shipment: ShipmentToCreate,
    ): ShipmentEvent {
        val brandCurrency = request.requireBrandCurrency()
        val brandPrice = shipment.brandPrice
        val reportedBrandCost = if (brandPrice != null) {
            require(brandPrice.currencyUnit() == brandCurrency)
            brandPrice
        } else {
            moneyOf(0L, brandCurrency)
        }

        return shipmentEntityWriter.createShipment(
            session = session,
            request = ShipmentEntityWriteRequest(
                provider = ShipmentCarrier.carrierFromString(shipment.provider),
                trackingCode = shipment.trackingCode,
                trackingCodeUpdatedAt = clock.currentDateTime(),
                easyPostTracker = shipment.easyPostTracker,
                isShipWithFaire = false,
                labelPurchasedBy = Shipment.LabelPurchasedBy.BRAND,
                fulfillmentMethod = AUTO_REIMBURSEMENT,
                palletCount = shipment.palletCount,
                shipmentType = shipment.resolvedShipmentType(),
                retailerCurrency = request.requireRetailerCurrency(),
                brandCurrency = brandCurrency,
                brandOwnerToken = request.requireBrandOwnerToken(),
                originAddressToken = request.originAddressTokenAsToken(),
                destinationAddressToken = request.requireDestinationAddressToken(),
                coveredCostShownToBrand = shipment.coveredCostShownToBrand,
                reportedBrandCost = reportedBrandCost,
                packagingAndHandlingBrandCost = shipment.packagingAndHandlingCost,
            ),
        )
    }
}

private fun CreateShipmentsRpcRequest.requireBrandOwnerToken(): Token<BRAND> =
    checkNotNull(brandOwnerToken) { "brandOwnerToken is required" }.toToken()

private fun CreateShipmentsRpcRequest.requireRetailerCurrency(): CurrencyUnit =
    checkNotNull(retailerCurrency?.toCurrencyUnit()) { "retailerCurrency is required" }

private fun CreateShipmentsRpcRequest.requireBrandCurrency(): CurrencyUnit =
    checkNotNull(brandCurrency?.toCurrencyUnit()) { "brandCurrency is required" }

private fun CreateShipmentsRpcRequest.originAddressTokenAsToken(): Token<ADDRESS>? =
    originAddressToken?.toToken()

private fun CreateShipmentsRpcRequest.requireDestinationAddressToken(): Token<ADDRESS> =
    checkNotNull(destinationAddressToken) { "destinationAddressToken is required" }.toToken()

private fun ShipmentToCreate.resolvedShipmentType(): Shipment.ShipmentType =
    shipmentType?.takeUnless { it == Shipment.ShipmentType.SHIPMENT_TYPE_UNKNOWN } ?: Shipment.ShipmentType.PARCEL
