package com.faire.shipments.service

import com.faire.address.Country
import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.common.isTokenOf
import com.faire.api.requireRequest
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.bpsToRate
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.compareTo
import com.faire.core.money.currencyUnit
import com.faire.core.money.moneyOf
import com.faire.core.money.plus
import com.faire.core.money.times
import com.faire.proto.data.Address
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShipmentPricingPolicyType
import com.faire.proto.data.ShipmentPricingPolicyType.MARGIN_PRICING_POLICY
import com.faire.proto.data.ShipmentPricingPolicyType.SHIPMENT_PRICING_POLICY_TYPE_UNKNOWN
import com.faire.proto.data.ShipmentPricingPolicyType.USER_FUNDED_SHIPPING_PRICING_POLICY
import com.faire.proto.data.ShipmentPricingPolicyType.VOLUME_PRICING_POLICY
import com.faire.proto.easypost.EasyPostUserType.PARENT_USER
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.CarrierMessage
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.api.GetShipWithFaireShippingRatesResponse
import com.faire.settings.Settings
import com.faire.settings.ShipWithFaireSetting.SHIP_WITH_FAIRE_USER_FUNDED_SHIPPING_PRICING_POLICY_MARGIN_BPS
import com.faire.shipments.CoreShipmentSetting
import com.faire.shipments.CoreShipmentSetting.ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207
import com.faire.shipments.CustomsInfoRequirement
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentCarrier.DHL_EXPRESS
import com.faire.shipments.ShipmentCarrier.UPS
import com.faire.shipments.addresses.data.ValidatedAddresses
import com.faire.shipments.carriers.CarrierMessageService
import com.faire.shipments.carriers.CarrierMessageType
import com.faire.shipments.getCustomsInfoRequirementForShippingDestination
import com.faire.shipments.producers.CarrierRatesGraph
import com.faire.shipments.purchase.DutiesBillTo
import com.faire.shipments.purchase.GetShippingRatesRequest
import com.faire.shipments.purchase.OrderShippingContext
import com.faire.shipments.purchase.ShipmentPurchaserInformation
import com.faire.shipments.purchase.ShipmentReceiverInformation
import com.faire.shipments.rates.GetSwfRatesForReportingRequest
import com.faire.shipments.ship_with_faire.ShipWithFaireRateFilterer
import com.faire.shipments.ship_with_faire.ShipWithFaireRateSorter
import com.faire.shipments.ship_with_faire.ShipWithFaireVisualsSetter
import com.faire.shipments.shipping_rates.data.CarrierServiceFilterData
import com.faire.shipments.shipping_rates.data.CustomsItemData
import com.faire.shipments.shipping_rates.data.ShippingRateResultData
import com.faire.shipments.shipping_rates.data.ShippingRateResultData.ShippingRateData
import com.faire.shipments.shipping_rates.data.getFaireAdjustedCost
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import com.faire.shipments.purchase.ShippingPreferences as ShippingPreferencesData

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class RealShipmentService @Inject constructor(
    private val carrierMessageService: CarrierMessageService,
    private val settings: Settings,
    private val shipWithFaireRateFilterer: ShipWithFaireRateFilterer,
    private val shipWithFaireRateSorter: ShipWithFaireRateSorter,
    private val shipWithFaireVisualsSetter: ShipWithFaireVisualsSetter,
    private val shippingOptionsService: ShippingOptionsService,
    private val shippingRateAdjuster: ShippingRateAdjuster,
    private val shippingRateService: ShippingRateService,
    private val carrierRatesGraph: CarrierRatesGraph,
) : ShipmentService {
    override fun getShipWithFaireShippingRateEstimatesForCheckout(
        request: GetSwfRatesForReportingRequest,
    ): GetShipWithFaireShippingRatesResponse {
        val brandToken = request.brandToken
        val parcels = request.parcels
        val validatedAddresses = request.validatedAddresses
        val retailerToken = request.retailerToken
        val shouldFilter = request.shouldFilter
        val brandCurrency = request.brandCurrency
        val isInternal = request.isInternal
        val customsItems = getCustomsItemsForCheckout(
            shipFromAddress = validatedAddresses.fromAddress.address,
            shipToAddress = validatedAddresses.toAddress.address,
        )

        val orderContext = OrderShippingContext(
            externalReference = brandToken.id,
            currency = brandCurrency,
            shipperInformation = ShipmentPurchaserInformation(
                userIdentifier = brandToken.id,
                eori = validatedAddresses.fromAddress.eori,
                vat = validatedAddresses.fromAddress.vat,
                contactEmail = null,
                contactName = null,
            ),
            receiverInformation = ShipmentReceiverInformation(
                userIdentifier = retailerToken.id,
                emailAddress = null,
                eori = validatedAddresses.toAddress.eori,
                vat = validatedAddresses.toAddress.vat,
            ),
        )

        val shippingRateResult = shippingRateService.getShippingRates(
            validatedAddresses = validatedAddresses,
            customsItemData = customsItems,
            parcels = parcels,
            brandCurrency = brandCurrency,
            invoiceNumber = brandToken.id,
            shippingPreferences = ShippingPreferencesData(signatureRequired = false),
            brandToken = brandToken,
            orderContext = orderContext,
            userType = PARENT_USER,
        )

        val shipmentPricingPolicyType = getShipmentPricingPolicyType()

        // TODO(llawson) We will refactor checkout estimates after getShipWithFaireShippingRatesResponse
        // For checkout, we assume that the retailer is paying for shipping when estimating rates
        val userFundedShippingMarginBps = settings.get(
            setting = SHIP_WITH_FAIRE_USER_FUNDED_SHIPPING_PRICING_POLICY_MARGIN_BPS,
            identifier = brandToken,
        ).bpsToRate()

        val shippingRates = getShippingRates(
            orderContext = orderContext,
            parcels = parcels,
            shippingRateResultData = shippingRateResult,
            recordAdjustment = false,
            shipmentPricingPolicyType = shipmentPricingPolicyType,
            userFundedShippingMarginBps = userFundedShippingMarginBps,
        )

        val carrierMessages = carrierMessageService.handleCarrierMessages(
            carrierMessages = shippingRateResult.carrierMessages,
            carriersWithRates = getCarriersWithRates(shippingRates),
            fromAddress = validatedAddresses.fromAddress,
            toAddress = validatedAddresses.toAddress,
            parcels = parcels,
            brandToken = brandToken,
        )

        val carrierServiceFilterData = shipWithFaireRateFilterer.createCarrierServiceFilterData(
            validatedAddresses = validatedAddresses,
            customsItemData = customsItems,
            brandOrderContainsFoodAndBeverageProducts = false, // We don't have a brand order here, so we assume false
        )

        val finalRates = if (shouldFilter) {
            val shipWithFaireOption = shippingOptionsService.getShipWithFaireOption(
                brandToken = brandToken,
                validatedAddresses = validatedAddresses,
                isInternalShipment = isInternal,
                parcels = parcels,
                hasRegularUpsRates = shippingRates.hasRegularUpsRates(),
            )
            val filteredRates = shipWithFaireRateFilterer.filter(
                brandToken = brandToken,
                rates = shippingRates,
                availableCarriers = shipWithFaireOption.availableCarriers,
                carrierMessages = carrierMessages,
                currencyConversionDateTime = null,
                shipmentPricingPolicyType = shipmentPricingPolicyType,
                carrierServiceFilterData = carrierServiceFilterData,
            )

            shipWithFaireRateSorter.sort(filteredRates, shipmentPricingPolicyType)
        } else {
            shippingRates
        }

        if (finalRates.isEmpty()) {
            logger.warn("SwF rates are empty for retailer: $retailerToken with parcels: $parcels")
        }

        return GetShipWithFaireShippingRatesResponse(
            rates = finalRates.map { it.toProto(shipmentPricingPolicyType) },
            messages = carrierMessages.withUpsDapErrorMessage(shippingRateResult),
        )
    }

    override fun getShipWithFaireShippingRatesResponse(
        request: GetShippingRatesRequest,
        shouldFilter: Boolean,
    ): GetShipWithFaireShippingRatesResponse {
        val validatedAddresses = request.validatedAddresses
        val customsItems = request.customsItems
        val containsAlcohol = request.contentInfo.containsAlcohol
        val shipperInformation = request.orderContext.shipperInformation
        val userFundedShippingMarginBps = getUserFundedShippingMarginBps(
            isFreeShipping = request.orderContext.isFreeShipping,
            brandToken = shipperInformation.userIdentifier.toToken(),
        )

        val brandToken = shipperInformation.userIdentifier.let { token ->
            if (token.isTokenOf(TokenType.BRAND)) {
                token.toToken<BRAND>()
            } else {
                throw badRequest("Expected a brand token but got: $token. Only brands should be using this endpoint.")
            }
        }
        val parcels = request.parcels
        val shippingPreferences = request.shippingPreferences
        val enabledUpsDap = settings.get(brandToken, ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207)
        val brandContactEmail = if (enabledUpsDap) shipperInformation.contactEmail else null
        val brandContactName = if (enabledUpsDap) shipperInformation.contactName else null
        val dutiesTaxesAndFeesBilledToFaire =
            request.pricingConfig.dutiesTaxesAndFeesBilledTo == DutiesBillTo.FAIRE

        requireRequest(!settings.get(brandToken, CoreShipmentSetting.SWF_DENYLIST)) {
            "This brand is on the SwF denylist - they may not use SwF"
        }

        val shippingRateResult = getBrandOrderShippingRates(
            validatedAddresses = validatedAddresses,
            parcels = parcels,
            shippingPreferences = shippingPreferences,
            customsItemData = customsItems,
            containsAlcohol = containsAlcohol,
            brandContactEmail = brandContactEmail,
            brandContactName = brandContactName,
            dutiesTaxesAndFeesBilledToFaire = dutiesTaxesAndFeesBilledToFaire,
            enableUpsDap = enabledUpsDap,
            orderContext = request.orderContext,
        )

        for (message in shippingRateResult.carrierMessages) {
            logger.info(
                message = "SwF carrier messages[${request.orderContext.externalReference}]: $message",
                metadata = mapOf("externalReference" to request.orderContext.externalReference),
            )
        }

        val shipmentPricingPolicyType = getShipmentPricingPolicyType()

        // TODO (virat) combine this with the logic in getFinalShippingRates
        var shippingRates = getShippingRates(
            orderContext = request.orderContext,
            parcels = parcels,
            shippingRateResultData = shippingRateResult,
            recordAdjustment = true,
            shipmentPricingPolicyType = shipmentPricingPolicyType,
            userFundedShippingMarginBps = userFundedShippingMarginBps,
        )

        val carrierMessages = carrierMessageService.handleCarrierMessages(
            carrierMessages = shippingRateResult.carrierMessages,
            carriersWithRates = getCarriersWithRates(shippingRates),
            fromAddress = validatedAddresses.fromAddress,
            toAddress = validatedAddresses.toAddress,
            parcels = parcels,
            brandToken = brandToken,
        )

        val carrierServiceFilterData = shipWithFaireRateFilterer.createCarrierServiceFilterData(
            validatedAddresses = validatedAddresses,
            customsItemData = customsItems,
            brandOrderContainsFoodAndBeverageProducts = request.contentInfo.containsFoodAndBeverageProducts,
        )

        shippingRates = getFinalShippingRates(
            brandToken = brandToken,
            currencyConversionDateTime = request.orderContext.currencyConversionDateTime,
            carrierMessages = carrierMessages,
            shippingRateData = shippingRates,
            shouldFilter = shouldFilter,
            shipmentPricingPolicyType = shipmentPricingPolicyType,
            carrierServiceFilterData = carrierServiceFilterData,
            isInternalShipment = request.isInternalShipment,
            validatedAddresses = validatedAddresses,
            parcels = parcels,
        )

        shippingRates = maybeAnnotateWithReasonRequired(
            shippingRateData = shippingRates,
            shipmentPricingPolicyType = shipmentPricingPolicyType,
        )

        if (shippingRates.isEmpty()) {
            logger.warn(
                "SwF rates are empty for brand: [$brandToken]",
                mapOf("brandToken" to brandToken),
            )
        }

        val ratesWithVisuals = shipWithFaireVisualsSetter.setVisuals(
            rates = shippingRates,
            brandToken = brandToken,
            validatedAddresses = validatedAddresses,
            shipmentPricingPolicyType = shipmentPricingPolicyType,
        )

        return GetShipWithFaireShippingRatesResponse(
            rates = ratesWithVisuals.map { it.toProto(shipmentPricingPolicyType) },
            messages = carrierMessages.withUpsDapErrorMessage(shippingRateResult),
        )
    }

    private fun List<CarrierMessage>.withUpsDapErrorMessage(
        shippingRateResult: ShippingRateResultData,
    ): List<CarrierMessage> {
        val upsDapErrorMessage = shippingRateResult.upsDapErrorMessage ?: return this

        return this + CarrierMessage(
            carrierName = UPS.easyPostName.lowercase(),
            message = upsDapErrorMessage,
            type = CarrierMessageType.UPS_DAP_INVALID_ADDRESS.name,
        )
    }

    /**
     * Returns the shipment pricing policy type for the given brand order. Currently, the only pricing policy is
     * USER_FUNDED_SHIPPING_PRICING_POLICY. Given some criteria, we can support multiple pricing policies in the future.
     */
    override fun getShipmentPricingPolicyType(): ShipmentPricingPolicyType {
        return USER_FUNDED_SHIPPING_PRICING_POLICY
    }

    override fun getUserFundedShippingMarginBps(
        isFreeShipping: Boolean,
        brandToken: Token<BRAND>,
    ): Double? {
        if (isFreeShipping) return null
        return settings.get(
            setting = SHIP_WITH_FAIRE_USER_FUNDED_SHIPPING_PRICING_POLICY_MARGIN_BPS,
            identifier = brandToken,
        ).bpsToRate()
    }

    private fun getBrandOrderShippingRates(
        validatedAddresses: ValidatedAddresses,
        parcels: List<Parcel>,
        shippingPreferences: ShippingPreferencesData,
        customsItemData: List<CustomsItemData>,
        containsAlcohol: Boolean,
        brandContactEmail: String?,
        brandContactName: String?,
        dutiesTaxesAndFeesBilledToFaire: Boolean,
        enableUpsDap: Boolean,
        orderContext: OrderShippingContext,
    ): ShippingRateResultData {
        val brandToken: Token<BRAND> = orderContext.shipperInformation.userIdentifier.toToken()
        return if (dutiesTaxesAndFeesBilledToFaire || enableUpsDap) {
            // Makes parallel calls with different DTFs billing accounts for each carrier, or with a UPS DAP child user
            carrierRatesGraph.produces(
                input = CarrierRatesGraph.Input(
                    validatedAddresses = validatedAddresses,
                    customsItemData = customsItemData,
                    parcels = parcels,
                    brandCurrency = orderContext.currency,
                    invoiceNumber = orderContext.invoiceNumber,
                    shippingPreferences = shippingPreferences,
                    containsAlcohol = containsAlcohol,
                    brandToken = brandToken,
                    orderContext = orderContext,
                    brandContactEmail = brandContactEmail,
                    brandContactName = brandContactName,
                    dutiesTaxesAndFeesBilledToFaire = dutiesTaxesAndFeesBilledToFaire,
                    enableUpsDap = enableUpsDap,
                ),
            ).shippingRateResultData
        } else {
            shippingRateService.getShippingRates(
                validatedAddresses = validatedAddresses,
                customsItemData = customsItemData,
                isReturn = false,
                parcels = parcels,
                shippingPreferences = shippingPreferences,
                brandCurrency = orderContext.currency,
                invoiceNumber = orderContext.invoiceNumber,
                containsAlcohol = containsAlcohol,
                brandToken = brandToken,
                orderContext = orderContext,
                userType = PARENT_USER,
            )
        }
    }

    private fun getShippingRates(
        orderContext: OrderShippingContext,
        parcels: List<Parcel>,
        shippingRateResultData: ShippingRateResultData,
        recordAdjustment: Boolean,
        shipmentPricingPolicyType: ShipmentPricingPolicyType,
        userFundedShippingMarginBps: Double?,
    ): List<ShippingRateData> {
        val faireAdjustedShippingRates = shippingRateResultData.shippingRatesData
            .flatMap { it.second }
            .run { shipWithFaireRateFilterer.filterSupportedCurrencies(rates = this) }
            .run { combineRatesByCarrierService(rates = this) }
            .filter { carrierServiceToRates ->
                hasValidParcelCount(
                    rates = carrierServiceToRates.value,
                    parcelCount = parcels.size,
                )
            }
            .values
            .map { rates ->
                shippingRateAdjuster.adjustAndMergeRates(
                    orderContext = orderContext,
                    rates = rates,
                    userFundedShippingMarginBps = userFundedShippingMarginBps,
                )
            }

        val faireAdjustedLowestNegotiableRateWithUserFundedShippingPricingPolicy by lazy {
            shippingRateAdjuster.adjustLowestNegotiableRate(
                orderContext = orderContext,
                rates = faireAdjustedShippingRates,
                recordAdjustment = recordAdjustment && shipmentPricingPolicyType == USER_FUNDED_SHIPPING_PRICING_POLICY,
                shipmentPricingPolicyType = shipmentPricingPolicyType,
            )
        }

        return when (shipmentPricingPolicyType) {
            USER_FUNDED_SHIPPING_PRICING_POLICY -> faireAdjustedLowestNegotiableRateWithUserFundedShippingPricingPolicy
            MARGIN_PRICING_POLICY, VOLUME_PRICING_POLICY, SHIPMENT_PRICING_POLICY_TYPE_UNKNOWN -> listOf()
        }
    }

    private fun getFinalShippingRates(
        brandToken: Token<BRAND>,
        currencyConversionDateTime: DateTime?,
        carrierMessages: List<CarrierMessage>,
        shippingRateData: List<ShippingRateData>,
        shouldFilter: Boolean,
        shipmentPricingPolicyType: ShipmentPricingPolicyType,
        carrierServiceFilterData: CarrierServiceFilterData,
        isInternalShipment: Boolean,
        validatedAddresses: ValidatedAddresses,
        parcels: List<Parcel>,
    ): List<ShippingRateData> {
        return if (shouldFilter) {
            val shipWithFaireOption = shippingOptionsService.getShipWithFaireOption(
                brandToken = brandToken,
                validatedAddresses = validatedAddresses,
                isInternalShipment = isInternalShipment,
                parcels = parcels,
                hasRegularUpsRates = shippingRateData.hasRegularUpsRates(),
            )
            val filteredRates = shipWithFaireRateFilterer.filter(
                brandToken = brandToken,
                rates = shippingRateData,
                availableCarriers = shipWithFaireOption.availableCarriers,
                carrierMessages = carrierMessages,
                currencyConversionDateTime = currencyConversionDateTime,
                shipmentPricingPolicyType = shipmentPricingPolicyType,
                carrierServiceFilterData = carrierServiceFilterData,
            )

            shipWithFaireRateSorter.sort(filteredRates, shipmentPricingPolicyType)
        } else {
            shippingRateData
        }
    }

    private fun List<ShippingRateData>.hasRegularUpsRates(): Boolean {
        return any { rate -> ShipmentCarrier.fromEasyPostString(rate.carrierName) == UPS }
    }

    private fun maybeAnnotateWithReasonRequired(
        shippingRateData: List<ShippingRateData>,
        shipmentPricingPolicyType: ShipmentPricingPolicyType,
    ): List<ShippingRateData> {
        // TODO(noah): merge this with minRateByGroundCarrier
        val cheapestRatePerCarrier = shippingRateData
            .filter { it.getFaireAdjustedCost(shipmentPricingPolicyType)?.amountCents != null }
            .groupBy { it.carrierName }
            .mapValues { (_, rates) ->
                rates.sortedWith(
                    // lowest price
                    compareBy<ShippingRateData> { it.getFaireAdjustedCost(shipmentPricingPolicyType)!!.amountCents }
                        .thenBy { it.deliveryDays ?: 0 } // lowest delivery days
                        .thenBy { it.serviceName }, // the smallest lexicographically service name
                ).first()
            }
        // If a rate is not the cheapest for its carrier, mark it as reason required
        return shippingRateData.map { shippingRate ->
            val cheapestRateForCarrier = cheapestRatePerCarrier[shippingRate.carrierName]
            val cheapestCost = cheapestRateForCarrier?.getFaireAdjustedCost(shipmentPricingPolicyType)
            val currentCost = shippingRate.getFaireAdjustedCost(shipmentPricingPolicyType)
            if (currentCost == null || cheapestCost == null) {
                return@map shippingRate
            }
            // We only block rates that are more than $5 and 10% more expensive than the cheapest rate
            val tooExpensiveBasedOnAmount = currentCost > cheapestCost.plus(moneyOf(500, cheapestCost.currencyUnit()))
            val tooExpensiveBasedOnPercent = currentCost > cheapestCost.times(1.1)
            if (tooExpensiveBasedOnAmount && tooExpensiveBasedOnPercent) {
                shippingRate.copy(
                    reasonRequired = true,
                )
            } else {
                shippingRate
            }
        }
    }

    private fun getCarriersWithRates(rates: List<ShippingRateData>): Set<String> {
        return rates
            .asSequence()
            .map { it.carrierName }
            .distinct()
            .toSet()
    }

    private fun combineRatesByCarrierService(
        rates: List<ShippingRateData>,
    ): Map<Pair<String, String>, List<ShippingRateData>> {
        return rates.groupBy { it.carrierAccountId to it.serviceName }
    }

    private fun hasValidParcelCount(
        rates: List<ShippingRateData>,
        parcelCount: Int,
    ): Boolean {
        // Ensure that the service is available to all parcels.
        // Except for DHL and DPDUK since they return the whole rate in 1 shipment.
        val carrierName = rates.first().carrierName
        return rates.size == parcelCount
            || carrierName.isEqualToCarrier(DHL_EXPRESS.easyPostName)
    }

    private fun getCustomsItemsForCheckout(
        shipFromAddress: Address,
        shipToAddress: Address,
    ): List<CustomsItemData> {
        val customsInfoRequirement = getCustomsInfoRequirementForShippingDestination(
            fromCountry = Country.fromIsoCode(shipFromAddress.country)!!,
            fromPostalCode = shipFromAddress.postalCode,
            toCountry = Country.fromIsoCode(shipToAddress.country)!!,
            toPostalCode = shipToAddress.postalCode,
        )

        return if (customsInfoRequirement is CustomsInfoRequirement.NotRequired) {
            // CustomsItem not required
            listOf()
        } else {
            // For Checkout, we only need to provide fake values for the CustomsItem fields.
            listOf(
                CustomsItemData(
                    description = "customs_item_description",
                    quantity = 1,
                    value = FaireMoney(1),
                    weight = Weight(1.0, MassUnit.OUNCES),
                    itemIdentifier = "1",
                    originCountry = shipFromAddress.iso3CountryCode!!,
                    hsTariffNumber = "1",
                ),
            )
        }
    }
}
