package com.faire.shipments.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.bpsToRate
import com.faire.common.rateToPercentage
import com.faire.common.roundToTwoDecimalPoints
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.coerceAtLeast
import com.faire.core.money.coerceAtMost
import com.faire.core.money.compareTo
import com.faire.core.money.currencyUnit
import com.faire.core.money.div
import com.faire.core.money.minus
import com.faire.core.money.plus
import com.faire.core.money.sumByFaireMoney
import com.faire.core.money.times
import com.faire.money.MoneyChanger
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShipmentPricingPolicyType
import com.faire.proto.data.ShipmentPricingPolicyType.MARGIN_PRICING_POLICY
import com.faire.proto.data.ShipmentPricingPolicyType.SHIPMENT_PRICING_POLICY_TYPE_UNKNOWN
import com.faire.proto.data.ShipmentPricingPolicyType.USER_FUNDED_SHIPPING_PRICING_POLICY
import com.faire.proto.data.ShipmentPricingPolicyType.VOLUME_PRICING_POLICY
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.data.ShippingRate.ShippingDuration
import com.faire.proto.shipping.ShipWithFairePassedOnDiscount
import com.faire.settings.Settings
import com.faire.settings.ShipWithFaireSetting.SHIP_WITH_FAIRE_PASSED_ON_DISCOUNT_BPS_BRAND_OVERRIDE
import com.faire.settings.ShipWithFaireSetting.SHIP_WITH_FAIRE_PASSED_ON_DISCOUNT_BPS_BY_CARRIER_SERVICE
import com.faire.shipments.DbShipWithFaireMarginDiscount
import com.faire.shipments.ShipWithFaireMarginDiscountQueries
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.purchase.OrderShippingContext
import com.faire.shipments.service.RealShippingRateAdjuster.Companion.SWF_MARGIN_ADJUSTMENT_RATE
import com.faire.shipments.shipping_rates.data.ShippingRateOrder
import com.faire.shipments.shipping_rates.data.ShippingRateResultData.ShippingRateData
import com.faire.shipments.shipping_rates.data.getFaireAdjustedCost
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
internal class RealShippingRateAdjuster @Inject constructor(
    private val moneyChanger: MoneyChanger,
    private val dbShipWithFaireMarginDiscountFactory: DbShipWithFaireMarginDiscount.Factory,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val settings: Settings,
) : ShippingRateAdjuster {

    override fun adjustRatesForOrder(
        brandToken: Token<BRAND>,
        order: ShippingRateOrder,
        currencyUnit: CurrencyUnit,
        currencyConversionDateTime: DateTime?,
        shipmentPricingPolicyType: ShipmentPricingPolicyType,
        userFundedShippingMarginBps: Double?,
    ): ShippingRateOrder {
        val discountedMarginRate = transactor.callReplicaReadOnly { session ->
            ShipWithFaireMarginDiscountQueries.findShipWithFaireMarginDiscount(
                session = session,
                apiVendor = order.apiVendor,
                apiVendorOrderId = order.apiVendorOrderId,
                provider = order.carrier,
                service = order.service,
            )?.discountedMarginRate
        }

        if (discountedMarginRate != null) {
            val marginPercent = discountedMarginRate.rateToPercentage().roundToTwoDecimalPoints()
            logger.info("Discounting shipping margin to $marginPercent% for order ${order.apiVendorOrderId}")
        }

        val faireAdjustedCostWithUserFundedShippingPricingPolicy by lazy {
            val selectedRates = order.shippableParcels.map { it.selectedRate }
            val totalFaireNonAdjustedCost = selectedRates.sumByFaireMoney(currencyUnit) { shippingRate ->
                convertMoneyToCurrency(shippingRate.faireNonAdjustedCost, currencyUnit, currencyConversionDateTime)
            }
            getAdjustedCostWithUserFundedShippingPricingPolicy(
                shippingRateData = selectedRates,
                faireNonAdjustedCost = totalFaireNonAdjustedCost,
                brandToken = brandToken,
                currencyUnit = currencyUnit,
                currencyConversionDateTime = currencyConversionDateTime,
                userFundedShippingMarginBps = userFundedShippingMarginBps,
            ).div(order.shippableParcels.size)
        }

        val adjustedParcels = order.shippableParcels.map { shippableParcel ->
            val adjustedCost = if (discountedMarginRate != null) {
                getAdjustedCost(
                    shippingRateData = shippableParcel.selectedRate,
                    currency = currencyUnit,
                    currencyConversionDateTime = currencyConversionDateTime,
                    marginRate = discountedMarginRate,
                )
            } else {
                faireAdjustedCostWithUserFundedShippingPricingPolicy
            }

            val adjustedShippingRate = when (shipmentPricingPolicyType) {
                USER_FUNDED_SHIPPING_PRICING_POLICY,
                -> shippableParcel.selectedRate.copy(faireAdjustedCostWithUserFundedShippingPricingPolicy = adjustedCost)
                MARGIN_PRICING_POLICY,
                VOLUME_PRICING_POLICY,
                SHIPMENT_PRICING_POLICY_TYPE_UNKNOWN,
                -> shippableParcel.selectedRate
            }
            shippableParcel.copy(selectedRate = adjustedShippingRate)
        }
        return order.copy(shippableParcels = adjustedParcels)
    }

    override fun adjustAndMergeRates(
        orderContext: OrderShippingContext,
        rates: List<ShippingRateData>,
        userFundedShippingMarginBps: Double?,
    ): ShippingRateData {
        // These are for investigating ApiV2 vs ApiV3 rates.
        val totalListCost = rates.asSequence()
            .mapNotNull { it.listCost }
            .sumByFaireMoney { it }
        val totalRetailCost = rates.asSequence()
            .mapNotNull { it.retailCost }
            .sumByFaireMoney { it }
        val totalCost = rates.asSequence()
            .map { it.faireNonAdjustedCost }
            .sumByFaireMoney { it }
        val totalUninflatedCost = rates.asSequence()
            .map { it.faireNonAdjustedUnInflatedCost }
            .sumByFaireMoney { it }

        val totalFaireAdjustedCostWithUserFundedShippingPricingPolicy = getAdjustedCostWithUserFundedShippingPricingPolicy(
            shippingRateData = rates,
            faireNonAdjustedCost = totalCost,
            brandToken = orderContext.shipperInformation.userIdentifier.toToken(),
            currencyUnit = orderContext.currency,
            currencyConversionDateTime = orderContext.currencyConversionDateTime,
            userFundedShippingMarginBps = userFundedShippingMarginBps,
        )

        val minDays = rates.asSequence()
            .filter { it.deliveryDays != null }
            .minOfOrNull { it.deliveryDays!! }
        val maxDays = rates.asSequence()
            .filter { it.deliveryDays != null }
            .maxOfOrNull { it.deliveryDays!! }
        val shippingDuration = if (minDays != null && maxDays != null) {
            ShippingDuration(
                fromDays = minDays,
                toDays = maxDays,
            )
        } else {
            null
        }
        return ShippingRateData(
            faireNonAdjustedCost = totalCost,
            faireAdjustedCostWithUserFundedShippingPricingPolicy =
            totalFaireAdjustedCostWithUserFundedShippingPricingPolicy,
            listCost = totalListCost,
            retailCost = totalRetailCost,
            faireNonAdjustedUnInflatedCost = totalUninflatedCost,
            apiVendor = ShippingApiVendor.EASYPOST,
            apiVendorOrderId = rates.first().apiVendorOrderId,
            apiVendorParcelId = null,
            apiVendorRateId = null,
            serviceName = rates.first().serviceName,
            carrierName = rates.first().carrierName,
            carrierAccountId = rates.first().carrierAccountId,
            shippingDuration = shippingDuration,
            deliveryDays = null,
        )
    }

    /**
     * Find the negotiable rate with the lowest cost to Faire. If it doesn't also have the lowest Faire adjusted cost,
     * adjust its Faire adjusted cost to be equal its cost to Faire plus [SWF_MARGIN_ADJUSTMENT_RATE] of the
     * difference between its cost and the next best rate's Faire adjusted cost. This adjusted price should never
     * exceed its original Faire adjusted cost.
     *
     * See [Documentation](https://www.notion.so/faire/SwF-pricing-b815933c38bc488c8ad0fd930fc3bc52) for details.
     */
    override fun adjustLowestNegotiableRate(
        orderContext: OrderShippingContext,
        rates: List<ShippingRateData>,
        recordAdjustment: Boolean,
        shipmentPricingPolicyType: ShipmentPricingPolicyType,
    ): List<ShippingRateData> {
        val convertedRates = rates.map { rate ->
            rate.copy(
                faireNonAdjustedCost = convertMoneyToCurrency(
                    amount = rate.faireNonAdjustedCost,
                    toCurrencyUnit = orderContext.currency,
                    currencyConversionDateTime = orderContext.currencyConversionDateTime,
                ),
            )
        }
        val bestNegotiableRates =
            getBestNegotiableRates(convertedRates, shipmentPricingPolicyType)
        if (bestNegotiableRates.isEmpty()) {
            return rates
        }

        val bestNegotiableRateCost = bestNegotiableRates.first().faireNonAdjustedCost
        val bestNegotiableRateFaireAdjustedCost = bestNegotiableRates.first()
            .getFaireAdjustedCost(shipmentPricingPolicyType)!!

        val nextBestRate = convertedRates
            .asSequence()
            .filterNot { it in bestNegotiableRates }
            .filter { rate ->
                rate.getFaireAdjustedCost(shipmentPricingPolicyType)?.let {
                    it > bestNegotiableRateCost && it <= bestNegotiableRateFaireAdjustedCost
                } == true
            }
            .minByOrNull { rate ->
                rate.getFaireAdjustedCost(shipmentPricingPolicyType)!!.amountCents!!
            } ?: return rates

        val (ratesToModify, otherRates) = convertedRates.partition { it in bestNegotiableRates }
        val modifiedRates = ratesToModify.map { rate ->
            val costDifference =
                nextBestRate.getFaireAdjustedCost(shipmentPricingPolicyType)!! -
                    rate.faireNonAdjustedCost
            val originalFaireAdjustedCost = rate.getFaireAdjustedCost(shipmentPricingPolicyType)!!
            val updatedCost = (rate.faireNonAdjustedCost + (costDifference * SWF_MARGIN_ADJUSTMENT_RATE))
                .coerceAtMost(rate.getFaireAdjustedCost(shipmentPricingPolicyType)!!)

            when (shipmentPricingPolicyType) {
                USER_FUNDED_SHIPPING_PRICING_POLICY -> {
                    rate.copy(faireAdjustedCostWithUserFundedShippingPricingPolicy = updatedCost) to originalFaireAdjustedCost
                }
                MARGIN_PRICING_POLICY,
                VOLUME_PRICING_POLICY,
                SHIPMENT_PRICING_POLICY_TYPE_UNKNOWN,
                -> rate to originalFaireAdjustedCost
            }
        }

        if (recordAdjustment) {
            transactor.callPrimary { session ->
                for ((rate, originalFaireAdjustedCost) in modifiedRates) {
                    val discountedMarginMinor =
                        rate.getFaireAdjustedCost(shipmentPricingPolicyType)!!.amountCents!! -
                            rate.faireNonAdjustedCost.amountCents!!

                    dbShipWithFaireMarginDiscountFactory.createOrUpdate(
                        session = session,
                        apiVendor = rate.apiVendor,
                        apiVendorOrderId = rate.apiVendorOrderId!!,
                        provider = rate.carrierName,
                        service = rate.serviceName,
                        costMinor = rate.faireNonAdjustedCost.amountCents!!,
                        listCostMinor = convertMoneyToCurrency(
                            amount = rate.listCost!!,
                            toCurrencyUnit = orderContext.currency,
                            currencyConversionDateTime = orderContext.currencyConversionDateTime,
                        ).amountCents!!,
                        originalMarginMinor = originalFaireAdjustedCost.amountCents!! - rate.faireNonAdjustedCost.amountCents!!,
                        discountedMarginMinor = discountedMarginMinor,
                        currencyUnit = orderContext.currency,
                    )
                }
            }
        }

        return modifiedRates.map { it.first } + otherRates
    }

    override fun convertMoneyToCurrency(
        amount: FaireMoney,
        toCurrencyUnit: CurrencyUnit,
        currencyConversionDateTime: DateTime?,
    ): FaireMoney {
        if (amount.currencyUnit() == toCurrencyUnit) {
            return amount
        }

        val convertedAmount = currencyConversionDateTime?.let { date ->
            moneyChanger.getHistoricalRate(amount.currencyUnit(), toCurrencyUnit, date)
                ?.let { rate -> moneyChanger.convertWithRate(amount, rate) }
        } ?: moneyChanger.convert(amount, toCurrencyUnit)

        return convertedAmount
    }

    private fun getAdjustedCost(
        shippingRateData: ShippingRateData,
        currency: CurrencyUnit,
        currencyConversionDateTime: DateTime?,
        marginRate: Double,
    ): FaireMoney {
        val adjustedCost = getAdjustedCost(shippingRateData, currencyConversionDateTime, marginRate)
        return convertMoneyToCurrency(adjustedCost, currency, currencyConversionDateTime)
    }

    private fun getAdjustedCost(
        shippingRateData: ShippingRateData,
        currencyConversionDateTime: DateTime?,
        marginRate: Double,
    ): FaireMoney {
        val costWithoutMargin = costWithoutMargin(shippingRateData)
        if (costWithoutMargin != null) return costWithoutMargin

        /** we now need the list cost (typically local currency) in the same currency as the cost (typically USD)
         * for calculations
         * **/
        val shippingCost = convertMoneyToCurrency(
            amount = shippingRateData.faireNonAdjustedCost,
            toCurrencyUnit = shippingRateData.listCost!!.currencyUnit(),
            currencyConversionDateTime = currencyConversionDateTime,
        )

        // We noticed that occasionally list_rate is lower than rate from EasyPost.
        val discount = (shippingRateData.listCost!! - shippingCost).coerceAtLeast(0)
        return (discount * marginRate) + shippingCost
    }

    private fun getQualifiesForFullDiscount(shippingRateData: ShippingRateData): Boolean {
        val isFedEx = shippingRateData.carrierName == "FEDEX"
        return isFedEx && shippingRateData.serviceName in FEDEX_SERVICES_WITH_FULL_DISCOUNT
    }

    private fun logRateMessage(shippingRateData: ShippingRateData, message: String) {
        logger.info(
            "${shippingRateData.carrierName} ${shippingRateData.serviceName} $message " +
                "[shipmentId=${shippingRateData.apiVendorParcelId}]" +
                "[rateId=${shippingRateData.apiVendorRateId}]",
        )
    }

    /**
     * Returns the negotiable rate(s) with the lowest cost to Faire from the list of [rates].
     * This will typically be a single rate, but may include multiple rates if they have equal costs.
     */
    private fun getBestNegotiableRates(
        rates: List<ShippingRateData>,
        shipmentPricingPolicyType: ShipmentPricingPolicyType,
    ): Set<ShippingRateData> {
        val negotiableRates = rates.filter { rate ->
            val faireAdjustedCost = rate.getFaireAdjustedCost(shipmentPricingPolicyType)
            faireAdjustedCost != null && faireAdjustedCost > rate.faireNonAdjustedCost
        }

        val bestNegotiableRate = negotiableRates.minWithOrNull(
            compareBy<ShippingRateData> { it.faireNonAdjustedCost.amountCents }
                .thenByDescending { rate ->
                    rate.getFaireAdjustedCost(shipmentPricingPolicyType)!!.amountCents
                },
        ) ?: return setOf()

        // Ensures we return the best negotiable rate and all rates tied with the same cost and faireAdjustedCost.
        return negotiableRates
            .filter { shippingRate ->
                val isNegotiatedCostEqual = shippingRate.faireNonAdjustedCost == bestNegotiableRate.faireNonAdjustedCost
                val isFaireAdjustedCostEqual =
                    shippingRate.getFaireAdjustedCost(shipmentPricingPolicyType) ==
                        bestNegotiableRate.getFaireAdjustedCost(shipmentPricingPolicyType)
                isNegotiatedCostEqual && isFaireAdjustedCostEqual
            }
            .toSet()
    }

    private fun costWithoutMargin(shippingRateData: ShippingRateData): FaireMoney? {
        val isUsps = shippingRateData.carrierName == "USPS"
        // UPS DAP rates are pre-discounted by UPS at the source and surface under a distinct
        // carrier name ("UPSDAPPLATFORM"), so Faire's margin must not be added on top.
        val isUpsDap = shippingRateData.carrierName == ShipmentCarrier.UPS_DAP.easyPostName
        return when {
            shippingRateData.listCost == null -> {
                logRateMessage(shippingRateData, "List rate was empty. Using actual rate.")
                shippingRateData.faireNonAdjustedCost
            }
            shippingRateData.listCost != null && isUsps -> {
                logRateMessage(shippingRateData, "Using USPS rate.")
                shippingRateData.faireNonAdjustedCost
            }
            isUpsDap -> {
                logRateMessage(shippingRateData, "Using UPS DAP rate.")
                shippingRateData.faireNonAdjustedCost
            }
            getQualifiesForFullDiscount(shippingRateData) -> {
                logRateMessage(shippingRateData, "Qualifies for full discount.")
                shippingRateData.faireNonAdjustedCost
            }
            else -> null
        }
    }

    private fun getAdjustedCostWithUserFundedShippingPricingPolicy(
        shippingRateData: List<ShippingRateData>,
        faireNonAdjustedCost: FaireMoney,
        brandToken: Token<BRAND>,
        currencyUnit: CurrencyUnit,
        currencyConversionDateTime: DateTime?,
        userFundedShippingMarginBps: Double?,
    ): FaireMoney {
        // If any of the shipping rates do not qualify for margin, return the sum of the costs without margin
        val allCostsWithoutMargin = shippingRateData.map { costWithoutMargin(it) }
        val totalCostWithoutMargin = if (allCostsWithoutMargin.any { it == null }) {
            null
        } else {
            allCostsWithoutMargin.sumByFaireMoney(currencyUnit) {
                convertMoneyToCurrency(it!!, currencyUnit, currencyConversionDateTime)
            }
        }
        val qualifiesForMargin = totalCostWithoutMargin == null
        if (!qualifiesForMargin) return totalCostWithoutMargin

        // If there are any overrides for the brand, use that margin instead
        val passedOnDiscountBrandOverride = settings.get(brandToken, SHIP_WITH_FAIRE_PASSED_ON_DISCOUNT_BPS_BRAND_OVERRIDE)
        if (passedOnDiscountBrandOverride != null) {
            return getAdjustedCostWithBrandOverride(
                passedOnDiscountBrandOverrideRate = passedOnDiscountBrandOverride.bpsToRate(),
                shippingRateData = shippingRateData,
                currencyUnit = currencyUnit,
                currencyConversionDateTime = currencyConversionDateTime,
            )
        }

        // If there are any overrides for the carrier account, use that margin instead
        val passedOnDiscountByCarrierService = settings.get(SHIP_WITH_FAIRE_PASSED_ON_DISCOUNT_BPS_BY_CARRIER_SERVICE)
        val anyShippingRateHasMarginOverride = anyShippingRateHasMarginOverride(
            shippingRateData = shippingRateData,
            passedOnDiscountByCarrierService = passedOnDiscountByCarrierService,
        )
        if (anyShippingRateHasMarginOverride) {
            return getAdjustedCostWithCarrierServiceOverride(
                shippingRateData = shippingRateData,
                passedOnDiscountByCarrierService = passedOnDiscountByCarrierService,
                currencyUnit = currencyUnit,
                currencyConversionDateTime = currencyConversionDateTime,
            )
        }

        val faireAdjustedCost = userFundedShippingMarginBps?.let { faireNonAdjustedCost.times(1.0 + it) } ?: faireNonAdjustedCost

        return convertMoneyToCurrency(faireAdjustedCost, currencyUnit, currencyConversionDateTime)
    }

    private fun getAdjustedCostWithBrandOverride(
        passedOnDiscountBrandOverrideRate: Double,
        shippingRateData: List<ShippingRateData>,
        currencyUnit: CurrencyUnit,
        currencyConversionDateTime: DateTime?,
    ): FaireMoney {
        val marginRate = 1.0 - passedOnDiscountBrandOverrideRate
        return shippingRateData.sumByFaireMoney(currencyUnit) {
            getAdjustedCost(it, currencyUnit, currencyConversionDateTime, marginRate)
        }
    }

    private fun getAdjustedCostWithCarrierServiceOverride(
        shippingRateData: List<ShippingRateData>,
        passedOnDiscountByCarrierService: List<ShipWithFairePassedOnDiscount>,
        currencyUnit: CurrencyUnit,
        currencyConversionDateTime: DateTime?,
    ): FaireMoney {
        return shippingRateData.sumByFaireMoney(currencyUnit) { shippingRate ->
            val passedOnDiscountForCarrierService = passedOnDiscountByCarrierService
                .firstOrNull {
                    it.vendor == ShippingApiVendor.EASYPOST && it.vendorCarrierAccountId == shippingRate.carrierAccountId
                }
            val passedOnDiscount = passedOnDiscountForCarrierService?.servicePassedOnDiscountBps[shippingRate.serviceName]
                ?: passedOnDiscountForCarrierService?.allOthersPassedOnDiscountBps
                ?: 0L
            val marginRate = 1.0 - passedOnDiscount.bpsToRate()

            getAdjustedCost(shippingRate, currencyUnit, currencyConversionDateTime, marginRate)
        }
    }

    private fun anyShippingRateHasMarginOverride(
        shippingRateData: List<ShippingRateData>,
        passedOnDiscountByCarrierService: List<ShipWithFairePassedOnDiscount>,
    ): Boolean {
        return shippingRateData.any { shippingRate ->
            val carrierAccountId = shippingRate.carrierAccountId
            val service = shippingRate.serviceName

            // Get the passed on discount for the carrier service matching the carrier account
            val passedOnDiscount = passedOnDiscountByCarrierService
                .firstOrNull { it.vendor == ShippingApiVendor.EASYPOST && it.vendorCarrierAccountId == carrierAccountId }

            // If there is an override for a specific carrier service or just for the carrier account entirely, return true
            (
                passedOnDiscount?.servicePassedOnDiscountBps?.get(service)
                    ?: passedOnDiscount?.allOthersPassedOnDiscountBps
                ) != null
        }
    }

    companion object {
        private val FEDEX_SERVICES_WITH_FULL_DISCOUNT = setOf(
            "INTERNATIONAL_ECONOMY",
            "INTERNATIONAL_PRIORITY",
            "FEDEX_INTERNATIONAL_CONNECT_PLUS",
        )
        const val SWF_MARGIN_ADJUSTMENT_RATE = 0.9
    }
}
