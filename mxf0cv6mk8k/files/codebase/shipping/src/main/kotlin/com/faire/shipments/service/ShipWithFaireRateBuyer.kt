package com.faire.shipments.service

import com.faire.api.requireRequest
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.coerceAtLeast
import com.faire.core.money.compareTo
import com.faire.core.money.currencyUnit
import com.faire.core.money.div
import com.faire.core.money.min
import com.faire.core.money.minus
import com.faire.core.money.moneyOf
import com.faire.core.money.plus
import com.faire.core.money.sumByFaireMoney
import com.faire.core.protos.ShipmentVendorFacadeMapper
import com.faire.interceptors.BrandOrderTokenScope
import com.faire.money.MoneyChanger
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.data.CurrencyConversionRate
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Shipment
import com.faire.proto.data.Shipment.FulfillmentMethod.SHIP_WITH_FAIRE
import com.faire.proto.data.Shipment.PostageAccount
import com.faire.proto.data.ShipmentPricingPolicyType
import com.faire.proto.data.ShippingRate
import com.faire.proto.easypost.EasyPostShipment.Options.DeliveryConfirmation
import com.faire.proto.easypost.EasyPostUserType
import com.faire.proto.easypost.EasyPostUserType.CHILD_USER
import com.faire.proto.easypost.EasyPostUserType.PARENT_USER
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207
import com.faire.shipments.backend_views.ShippingAddressQueries
import com.faire.shipments.brand_orders.BrandOrderConversionRates
import com.faire.shipments.factory.DbShipmentFactory
import com.faire.shipments.factory.toEasyPostSourceShipment
import com.faire.shipments.metrics.SwfShippingCostMetric
import com.faire.shipments.metrics.SwfShippingReachedCapMetric
import com.faire.shipments.rates.BuySwfRateRequest
import com.faire.shipments.rates.BuySwfRateResult
import com.faire.shipments.shipping_rates.data.ShippableParcel
import com.faire.shipments.shipping_rates.data.ShippingRateOrder
import com.faire.shipments.shipping_rates.data.getFaireAdjustedCost
import com.faire.shipments.shipping_rates.data.getShippingLabelCost
import com.faire.shipments.shipping_rates.data.toPurchasedParcel
import com.faire.shipping.proto.CreateShipmentsRpcRequest
import com.faire.shipping.proto.ShipmentToCreate
import com.faire.shipping.ups_dap.service.UpsDapCarrierAccountService
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShipWithFaireRateBuyer @Inject constructor(
    private val brandOrderTokenScope: BrandOrderTokenScope,
    private val dbShipmentFactory: DbShipmentFactory,
    private val moneyChanger: MoneyChanger,
    private val settings: Settings,
    private val shipmentService: ShipmentService,
    private val shippingRateAdjuster: ShippingRateAdjuster,
    private val shippingRateService: ShippingRateService,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val upsDapCarrierAccountService: UpsDapCarrierAccountService,
    private val wireAdapter: WireAdapter,
) {
    /**
     * Purchases the EasyPost label, adjusts rates for pricing policy, builds Shipment protos,
     * distributes costs across parcels, and persists one [com.faire.shipments.ShipmentEvent] row per
     * parcel.  The returned [BuySwfRateResult] carries the adjusted [ShippingRateOrder] and the
     * tokens of the newly-created shipment entities so the caller can finalize the brand-order
     * side-effects separately.
     */
    fun buyShipWithFaireRateAndAdjust(request: BuySwfRateRequest): BuySwfRateResult {
        return brandOrderTokenScope.withBrandOrderToken(request.primaryBrandOrderToken) {
            val userType = request.buyData.userType
                .takeUnless { it == EasyPostUserType.EASY_POST_USER_TYPE_UNKNOWN }
                ?: resolveUserType(request)
            val order = shippingRateService.buyShippingRate(
                buyShippingRateData = request.buyData.copy(userType = userType),
                brandToken = request.brandToken,
            )
            requireRequest(order.shippableParcels.isNotEmpty()) { "Missing shipments" }
            val pricingPolicyType = shipmentService.getShipmentPricingPolicyType()
            val userFundedShippingMarginBps = shipmentService.getUserFundedShippingMarginBps(
                isFreeShipping = request.isFreeShipping,
                brandToken = request.brandToken,
            )
            val adjustedOrder = shippingRateAdjuster.adjustRatesForOrder(
                brandToken = request.brandToken,
                order = order,
                currencyUnit = request.brandCurrency,
                currencyConversionDateTime = request.currencyConversionDateTime,
                shipmentPricingPolicyType = pricingPolicyType,
                userFundedShippingMarginBps = userFundedShippingMarginBps,
            )

            val retailerPricing = computeRetailerPricing(
                adjustedOrder = adjustedOrder,
                pricingPolicyType = pricingPolicyType,
                request = request,
            )
            val cappedRetailerPrice = retailerPricing.cappedRetailerPrice

            val faireCostConversionRates = adjustedOrder.shippableParcels.associateWith { shippableParcel ->
                getFaireCostConversionRate(
                    shippableParcel = shippableParcel,
                    pricingPolicyType = pricingPolicyType,
                    brandOrderCreatedAtDateTime = request.currencyConversionDateTime,
                )
            }

            val shipmentEvents = transactor.callPrimary { session ->
                val shipmentsWithCosts = buildShipmentsWithDistributedCosts(
                    adjustedOrder = adjustedOrder,
                    pricingPolicyType = pricingPolicyType,
                    brandCurrency = request.brandCurrency,
                    isPickupRequested = request.isPickupRequested,
                    isSignatureRequired = request.isSignatureRequired,
                    shippingLabelPrintingPreference = request.shippingLabelPrintingPreference,
                    isEligibleForPackagingAndHandlingCost = request.isEligibleForPackagingAndHandlingCost,
                    cappedRetailerPrice = cappedRetailerPrice,
                    faireCostConversionRates = faireCostConversionRates,
                )

                val createRequest = CreateShipmentsRpcRequest(
                    brandOwnerToken = request.brandToken.id,
                    retailerCurrency = request.retailerCurrency.code,
                    brandCurrency = request.brandCurrency.code,
                    originAddressToken = request.originAddressToken?.id,
                    destinationAddressToken = request.destinationAddressToken.id,
                    shipments = shipmentsWithCosts.map { shipment ->
                        toShipmentToCreate(shipment, request.conversionRates)
                    },
                )
                dbShipmentFactory.createShipments(session, createRequest)
            }

            BuySwfRateResult(
                shipmentEvents = shipmentEvents,
                carrier = adjustedOrder.carrier,
                service = adjustedOrder.service,
                shippingLabelCost = adjustedOrder.getShippingLabelCost(pricingPolicyType),
                uncappedRetailerCostInRetailerCurrency = retailerPricing.uncappedRetailerCost,
                purchasedParcels = adjustedOrder.shippableParcels.map { shippableParcel ->
                    shippableParcel.toPurchasedParcel(
                        signatureRequired = request.isSignatureRequired,
                        weightUnit = MassUnit.OUNCES,
                        distanceUnit = DistanceUnit.INCHES,
                    )
                },
            )
        }
    }

    private fun resolveUserType(request: BuySwfRateRequest): EasyPostUserType {
        if (!settings.get(request.brandToken, ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207)) {
            return PARENT_USER
        }
        val (fromAddress, toAddress) = transactor.callReplicaReadOnly { session ->
            val from = request.originAddressToken
                ?.let { ShippingAddressQueries.findByTokenOrNull(session, it) }
                ?.let { wireAdapter.toWire(it) }
            val to = ShippingAddressQueries.findByTokenOrNull(session, request.destinationAddressToken)
                ?.let { wireAdapter.toWire(it) }
            from to to
        }
        val isUpsDapCarrierAccount = upsDapCarrierAccountService.isUpsDapCarrier(
            brandToken = request.brandToken,
            fromAddress = fromAddress,
            toAddress = toAddress,
            shippingRate = ShippingRate(carrierName = request.buyData.carrierName),
        )
        return if (isUpsDapCarrierAccount) CHILD_USER else PARENT_USER
    }

    private fun toShipmentToCreate(
        shipment: Shipment,
        conversionRates: BrandOrderConversionRates,
    ): ShipmentToCreate = ShipmentToCreate(
        fulfillmentMethod = shipment.fulfillmentMethod,
        isShipWithFaire = shipment.isShipWithFaire,
        trackingCode = shipment.trackingCode,
        provider = shipment.provider,
        brandProvidedShippingProviderName = shipment.brandProvidedShippingProviderName,
        service = shipment.service,
        deliveryEtaAt = shipment.deliveryEtaAt,
        inTransitAt = shipment.inTransitAt,
        deliveredAt = shipment.deliveredAt,
        returnedAt = shipment.returnedAt,
        shippingLabelPrintingPreference = shipment.shippingLabelPrintingPreference,
        handDelivered = shipment.handDelivered,
        pickupRequested = shipment.pickupRequested,
        vendorReference = shipment.vendorReference,
        measurements = ShipmentVendorFacadeMapper.resolvedEasyPostParcel(shipment)?.getMeasurements(),
        coveredCostShownToBrand = shipment.coveredCostShownToBrand,
        brandPrice = shipment.brandPrice,
        packagingAndHandlingCost = shipment.packagingAndHandlingCost,
        faireCostInBrandCurrency = shipment.faireCostInBrandCurrency,
        faireCostInUsd = shipment.faireCostInBrandCurrency?.let {
            moneyChanger.convertWithRate(it, conversionRates.brandToUsd)
        },
        easyPostTracker = ShipmentVendorFacadeMapper.resolvedEasyPostTracker(shipment),
        shippingLabelUrl = shipment.shippingLabelUrl,
        deliveryConfirmation = ShipmentVendorFacadeMapper.resolvedEasyPostDeliveryConfirmation(shipment),
        incoterm = ShipmentVendorFacadeMapper.resolvedEasyPostIncoterm(shipment),
        easyPostOriginalRetailRate = shipment.easyPostOriginalRetailRate,
        easyPostOriginalListRate = shipment.easyPostOriginalListRate,
        easyPostOriginalRate = shipment.easyPostOriginalRate,
        easyPostInflatedRate = shipment.easyPostInflatedRate,
        easyPostSourceShipment = shipment.toEasyPostSourceShipment(),
    )

    private fun computeRetailerPricing(
        adjustedOrder: ShippingRateOrder,
        pricingPolicyType: ShipmentPricingPolicyType,
        request: BuySwfRateRequest,
    ): RetailerPricing {
        if (request.isFreeShipping) {
            val free = moneyOf(0L, request.retailerCurrency)
            return RetailerPricing(cappedRetailerPrice = free, uncappedRetailerCost = free)
        }
        val totalLabelCost = adjustedOrder.shippableParcels
            .sumByFaireMoney(request.brandCurrency) { it.getFaireAdjustedCost(pricingPolicyType)!! }
        val shippingAndHandlingCost = if (request.isEligibleForPackagingAndHandlingCost) {
            adjustedOrder.shippingAndHandlingCost ?: moneyOf(0L, request.brandCurrency)
        } else {
            moneyOf(0L, request.brandCurrency)
        }
        val totalCostBrandCurrency = totalLabelCost + shippingAndHandlingCost
        val totalCostRetailerCurrency = request.conversionRates.brandToRetailer?.let {
            moneyChanger.convertWithRate(totalCostBrandCurrency, it)
        } ?: totalCostBrandCurrency
        recordShipmentPriceMetrics(totalCostRetailerCurrency, request.shippingCostCapRetailerCurrency)
        return RetailerPricing(
            cappedRetailerPrice = min(request.shippingCostCapRetailerCurrency, totalCostRetailerCurrency)
                .coerceAtLeast(0L),
            uncappedRetailerCost = totalCostRetailerCurrency,
        )
    }

    private data class RetailerPricing(
        val cappedRetailerPrice: FaireMoney,
        val uncappedRetailerCost: FaireMoney,
    )

    private fun recordShipmentPriceMetrics(
        retailerCostRetailerCurrency: FaireMoney,
        capCostRetailerCurrency: FaireMoney,
    ) {
        if (retailerCostRetailerCurrency >= capCostRetailerCurrency) {
            SwfShippingReachedCapMetric.increment()
        }
        val retailerCostUsdCents = moneyChanger.convert(retailerCostRetailerCurrency, USD).amountCents!!
        SwfShippingCostMetric.record(retailerCostUsdCents)
    }

    private fun buildShipmentsWithDistributedCosts(
        adjustedOrder: ShippingRateOrder,
        pricingPolicyType: ShipmentPricingPolicyType,
        brandCurrency: CurrencyUnit,
        isPickupRequested: Boolean,
        isSignatureRequired: Boolean,
        shippingLabelPrintingPreference: Shipment.ShippingLabelPrintingPreference?,
        isEligibleForPackagingAndHandlingCost: Boolean,
        cappedRetailerPrice: FaireMoney,
        faireCostConversionRates: Map<ShippableParcel, CurrencyConversionRate?>,
    ): List<Shipment> {
        val preprocessed = adjustedOrder.shippableParcels.map { shippableParcel ->
            buildShipmentProto(
                shippableParcel = shippableParcel,
                shippingRateOrder = adjustedOrder,
                pricingPolicyType = pricingPolicyType,
                isPickupRequested = isPickupRequested,
                isSignatureRequired = isSignatureRequired,
                shippingLabelPrintingPreference = shippingLabelPrintingPreference,
                faireCostConversionRate = faireCostConversionRates.getValue(shippableParcel),
            )
        }

        return distributeShipmentCosts(
            shipments = preprocessed,
            adjustedOrder = adjustedOrder,
            pricingPolicyType = pricingPolicyType,
            brandCurrency = brandCurrency,
            isEligibleForPackagingAndHandlingCost = isEligibleForPackagingAndHandlingCost,
            cappedRetailerPrice = cappedRetailerPrice,
        )
    }

    private fun buildShipmentProto(
        shippableParcel: ShippableParcel,
        shippingRateOrder: ShippingRateOrder,
        pricingPolicyType: ShipmentPricingPolicyType,
        isPickupRequested: Boolean,
        isSignatureRequired: Boolean,
        shippingLabelPrintingPreference: Shipment.ShippingLabelPrintingPreference?,
        faireCostConversionRate: CurrencyConversionRate?,
    ): Shipment {
        val adjustedRate = shippableParcel.getFaireAdjustedCost(pricingPolicyType)

        logger.info(
            "Building SwF shipment for brand" +
                " carrier: ${shippingRateOrder.carrier}" +
                " service: ${shippingRateOrder.service}" +
                " order_id: ${shippingRateOrder.apiVendorOrderId}" +
                " rate: ${shippableParcel.faireNonAdjustedCost}" +
                " adjusted rate: $adjustedRate" +
                " list_rate: ${shippableParcel.listCost}" +
                " uninflated_rate: ${shippableParcel.faireNonAdjustedUnInflatedCost}" +
                " tracking code: ${shippableParcel.trackingCode}" +
                " reference: ${shippableParcel.reference}",
        )

        val deliveryConfirmation = if (isSignatureRequired) {
            DeliveryConfirmation.SIGNATURE
        } else {
            shippableParcel.easyPostDeliveryConfirmation
        }

        val easyPostParcel = shippableParcel.parcel.toEasyPostParcel()
        val easyPostInflatedRate = if (shippableParcel.faireNonAdjustedCost != shippableParcel.faireNonAdjustedUnInflatedCost) {
            shippableParcel.faireNonAdjustedCost
        } else {
            null
        }

        val uninflatedCost = shippableParcel.faireNonAdjustedUnInflatedCost
        val faireCostInBrandCurrency = faireCostConversionRate?.let {
            moneyChanger.convertWithRate(uninflatedCost, it)
        } ?: uninflatedCost

        return ShipmentVendorFacadeMapper.withDualWrittenVendorFields(
            Shipment(
                easyPostShipmentId = shippableParcel.apiVendorParcelId,
                vendorReference = shippableParcel.reference,
                shippingLabelUrl = shippableParcel.shippingLabelUrl,
                provider = shippingRateOrder.carrier,
                service = shippingRateOrder.service,
                trackingCode = shippableParcel.trackingCode,
                shipmentParcel = ShipmentVendorFacadeMapper.toShipmentParcel(easyPostParcel),
                shipmentTracker = shippableParcel.easyPostTracker?.let { ShipmentVendorFacadeMapper.toShipmentTracker(it) },
                easyPostForms = shippableParcel.easyPostForms,
                shipmentCustomsInfo = shippableParcel.easyPostCustomsInfo?.let { ShipmentVendorFacadeMapper.toShipmentCustomsInfo(it) },
                postageAccount = PostageAccount.POSTAGE_ACCOUNT_FAIRE,
                faireCostInBrandCurrency = faireCostInBrandCurrency,
                deliveryConfirmationType = deliveryConfirmation?.let { ShipmentVendorFacadeMapper.toDeliveryConfirmation(it) },
                incotermType = shippableParcel.easyPostIncoterm?.let { ShipmentVendorFacadeMapper.toIncoterm(it) },
                shippingLabelPrintingPreference = shippingLabelPrintingPreference,
                isShipWithFaire = true,
                fulfillmentMethod = SHIP_WITH_FAIRE,
                pickupRequested = isPickupRequested,
                easyPostOrderId = shippingRateOrder.apiVendorOrderId,
                easyPostOriginalRetailRate = shippableParcel.retailCost,
                easyPostOriginalListRate = shippableParcel.listCost,
                easyPostOriginalRate = shippableParcel.faireNonAdjustedUnInflatedCost,
                easyPostInflatedRate = easyPostInflatedRate,
            ),
        )
    }

    private fun getFaireCostConversionRate(
        shippableParcel: ShippableParcel,
        pricingPolicyType: ShipmentPricingPolicyType,
        brandOrderCreatedAtDateTime: DateTime?,
    ): CurrencyConversionRate? {
        val uninflatedCost = shippableParcel.faireNonAdjustedUnInflatedCost
        val adjustedCost = shippableParcel.getFaireAdjustedCost(pricingPolicyType) ?: return null
        val targetCurrency = adjustedCost.currencyUnit()
        if (uninflatedCost.currencyUnit() == targetCurrency) return null
        // Try the historical FX rate at the brand order's creation time first,
        // then fall back to the current rate if no historical rate is available.
        val historicalRate = brandOrderCreatedAtDateTime?.let {
            moneyChanger.getHistoricalRate(uninflatedCost.currencyUnit(), targetCurrency, it)
        }
        return historicalRate ?: moneyChanger.getRate(uninflatedCost.currencyUnit(), targetCurrency)
    }

    private fun distributeShipmentCosts(
        shipments: List<Shipment>,
        adjustedOrder: ShippingRateOrder,
        pricingPolicyType: ShipmentPricingPolicyType,
        brandCurrency: CurrencyUnit,
        isEligibleForPackagingAndHandlingCost: Boolean,
        cappedRetailerPrice: FaireMoney,
    ): List<Shipment> {
        val totalLabelCost = adjustedOrder.shippableParcels
            .sumByFaireMoney(brandCurrency) { it.getFaireAdjustedCost(pricingPolicyType)!! }
        val shippingAndHandlingCost = if (isEligibleForPackagingAndHandlingCost) {
            adjustedOrder.shippingAndHandlingCost ?: moneyOf(0L, brandCurrency)
        } else {
            moneyOf(0L, brandCurrency)
        }
        val totalCost = totalLabelCost + shippingAndHandlingCost

        var remainingTotalCost = totalCost
        var remainingOutgoingCost = shippingAndHandlingCost
        var remainingHandlingCost = shippingAndHandlingCost
        var remainingCappedRetailerPrice = cappedRetailerPrice

        return shipments.mapIndexed { i, shipment ->
            val divisor = shipments.size - i
            val calculatedTotalCost = remainingTotalCost / divisor
            val calculatedOutgoingCost = remainingOutgoingCost / divisor
            val calculatedHandlingCost = remainingHandlingCost / divisor
            val calculatedCappedRetailerPrice = remainingCappedRetailerPrice / divisor

            remainingTotalCost -= calculatedTotalCost
            remainingOutgoingCost -= calculatedOutgoingCost
            remainingHandlingCost -= calculatedHandlingCost
            remainingCappedRetailerPrice -= calculatedCappedRetailerPrice

            val coveredCostShownToBrand = calculatedTotalCost

            shipment.copy(
                brandPrice = calculatedOutgoingCost,
                packagingAndHandlingCost = calculatedHandlingCost,
                retailerPrice = calculatedCappedRetailerPrice.coerceAtLeast(0L),
                coveredCostShownToBrand = coveredCostShownToBrand,
            )
        }
    }
}
