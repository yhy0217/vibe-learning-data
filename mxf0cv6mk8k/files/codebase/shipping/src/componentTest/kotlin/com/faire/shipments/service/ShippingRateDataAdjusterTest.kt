package com.faire.shipments.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.bpsToRate
import com.faire.common.toToken
import com.faire.core.env.FakeEnvModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.currencyUnit
import com.faire.core.money.moneyOf
import com.faire.money.ConversionRateRetriever
import com.faire.money.FakeConversionRateRetriever
import com.faire.money.TestMoneyChangerModule
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FakeTransactor
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShipmentPricingPolicyType.USER_FUNDED_SHIPPING_PRICING_POLICY
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.ShipWithFairePassedOnDiscount
import com.faire.settings.DefaultSettingsModule
import com.faire.settings.SettingsMutator
import com.faire.settings.ShipWithFaireSetting
import com.faire.settings.ShipWithFaireSetting.SHIP_WITH_FAIRE_PASSED_ON_DISCOUNT_BPS_BRAND_OVERRIDE
import com.faire.shipments.shipping_rates.data.ShippableParcel
import com.faire.shipments.shipping_rates.data.ShippingRateOrder
import com.faire.shipments.shipping_rates.data.ShippingRateResultData.ShippingRateData
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

@MiskTest(startService = false)
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingRateDataAdjusterTest {

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeEnvModule)
            install(DefaultSettingsModule())
            install(TestMoneyChangerModule)

            bind<ConversionRateRetriever>().to<FakeConversionRateRetriever>()

            val transactor = object : Transactor by FakeTransactor {
                override fun <T> callReplicaReadOnly(block: KReadOnlySessionCall<T>): T {
                    @Suppress("UNCHECKED_CAST")
                    return null as T
                }
            }
            bind<Transactor>().toInstance(transactor)
            bind<Transactor>().annotatedWith(CrdbDefaultCustom::class.java).to<Transactor>()
            bind<ShippingRateAdjuster>().to<RealShippingRateAdjuster>()
        }
    }

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shippingRateAdjuster: ShippingRateAdjuster

    private fun setup(testParam: TestParam) {
        settingsMutator.writeSingleValue(
            ShipWithFaireSetting.SHIP_WITH_FAIRE_PASSED_ON_DISCOUNT_BPS_BY_CARRIER_SERVICE,
            listOf(
                ShipWithFairePassedOnDiscount(
                    vendorCarrierAccountId = "fedex_account_id",
                    vendor = ShippingApiVendor.EASYPOST,
                    servicePassedOnDiscountBps = mapOf("FEDEX_GROUND" to 50_00L),
                    allOthersPassedOnDiscountBps = testParam.allOtherDiscountBps,
                ),
            ),
        )

        settingsMutator.writeConfiguration(SHIP_WITH_FAIRE_PASSED_ON_DISCOUNT_BPS_BRAND_OVERRIDE) {
            segments {
                testSegment("no-margin") { directValue { 100_00L } }
                default { directValue { null } }
            }
        }
        settingsMutator.override(
            identifier = "b_withOverride".toToken(),
            setting = SHIP_WITH_FAIRE_PASSED_ON_DISCOUNT_BPS_BRAND_OVERRIDE,
            overrideBucketName = "no-margin",
        )
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("data")
    fun `adjust shipping rate`(testParam: TestParam) {
        setup(testParam)

        val shippingRateData = ShippingRateData(
            faireNonAdjustedCost = testParam.rate,
            faireAdjustedCostWithUserFundedShippingPricingPolicy = null,
            listCost = testParam.listRate,
            retailCost = null,
            faireNonAdjustedUnInflatedCost = testParam.rate,
            apiVendor = ShippingApiVendor.EASYPOST,
            apiVendorOrderId = "order_id",
            apiVendorParcelId = "shipment_id",
            apiVendorRateId = "rate_id",
            serviceName = testParam.service ?: "",
            carrierName = testParam.carrier,
            carrierAccountId = testParam.carrierAccountId ?: "",
            shippingDuration = null,
            deliveryDays = null,
        )

        val adjustedCost = shippingRateAdjuster.adjustRatesForOrder(
            brandToken = testParam.brandToken,
            order = ShippingRateOrder(
                apiVendor = ShippingApiVendor.EASYPOST,
                apiVendorOrderId = "",
                carrier = testParam.carrier,
                service = testParam.service ?: "",
                shippableParcels = listOf(
                    ShippableParcel(
                        parcel = Parcel(),
                        selectedRate = shippingRateData,
                        trackingCode = "",
                        shippingLabelUrl = "",
                        commercialInvoiceUrl = null,
                        signatureCost = null,
                        reference = null,
                        easyPostShipment = null,
                    ),
                ),
                shippingAndHandlingCost = null,
                options = mapOf(),
            ),
            currencyUnit = testParam.rate.currencyUnit(),
            currencyConversionDateTime = null,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
            userFundedShippingMarginBps = 70_00L.bpsToRate(),
        ).shippableParcels.single().selectedRate.faireAdjustedCostWithUserFundedShippingPricingPolicy
        assertThat(adjustedCost).isEqualTo(testParam.expectedRate)
    }

    companion object {
        private fun usd(cents: Long): FaireMoney {
            return moneyOf(cents, USD)
        }

        data class TestParam(
            val brandToken: Token<BRAND> = "b_noOverride".toToken(),
            val carrier: String,
            val service: String? = null,
            val carrierAccountId: String? = null,
            val allOtherDiscountBps: Long? = null,
            val rate: FaireMoney,
            val listRate: FaireMoney? = null,
            val expectedRate: FaireMoney,
        ) {
            override fun toString(): String {
                return "$carrier($carrierAccountId) $service from $rate to $expectedRate"
            }
        }

        @JvmStatic
        fun data(): List<TestParam> {
            return listOf(
                // USPS uses always uses rate without adjustment if list rate is available
                TestParam(
                    carrier = "USPS",
                    allOtherDiscountBps = 90_00L,
                    rate = usd(500),
                    listRate = usd(1000),
                    expectedRate = usd(500),
                ),
                // USPS uses rate if list rate is not available
                TestParam(
                    carrier = "USPS",
                    allOtherDiscountBps = 90_00L,
                    rate = usd(500),
                    listRate = null,
                    expectedRate = usd(500),
                ),
                // When no list rate, always use default rate
                TestParam(carrier = "USPS", rate = usd(500), expectedRate = usd(500)),
                // FedEx INTERNATIONAL_ECONOMY does not have markup
                TestParam(
                    carrier = "FEDEX",
                    service = "INTERNATIONAL_ECONOMY",
                    allOtherDiscountBps = 90_00L,
                    rate = usd(1000),
                    listRate = usd(2000),
                    expectedRate = usd(1000),
                ),
                // FedEx INTERNATIONAL_PRIORITY does not have markup
                TestParam(
                    carrier = "FEDEX",
                    service = "INTERNATIONAL_PRIORITY",
                    allOtherDiscountBps = 90_00L,
                    rate = usd(1000),
                    listRate = usd(2000),
                    expectedRate = usd(1000),
                ),
                // FedEx FEDEX_INTERNATIONAL_CONNECT_PLUS does not have markup
                TestParam(
                    carrier = "FEDEX",
                    service = "FEDEX_INTERNATIONAL_CONNECT_PLUS",
                    allOtherDiscountBps = 90_00L,
                    rate = usd(1000),
                    listRate = usd(2000),
                    expectedRate = usd(1000),
                ),
                // FedEx FEDEX_GROUND should be marked up by 50% (50% passed on)
                TestParam(
                    carrier = "FEDEX",
                    service = "FEDEX_GROUND",
                    carrierAccountId = "fedex_account_id",
                    allOtherDiscountBps = 90_00L,
                    rate = usd(1000),
                    listRate = usd(2000),
                    // 10.00 + (20.00 - 10.00) * (1.00 - 0.50) = 10.00 + 5.00 = 15.00
                    expectedRate = usd(1500),
                ),
                // FedEx FEDEX_GROUND will not be marked up with brand override (100% passed on)
                TestParam(
                    // Brand override
                    brandToken = "b_withOverride".toToken(),
                    carrier = "FEDEX",
                    service = "FEDEX_GROUND",
                    carrierAccountId = "fedex_account_id",
                    allOtherDiscountBps = 90_00L,
                    rate = usd(1000),
                    listRate = usd(2000),
                    expectedRate = usd(1000),
                ),
                // FedEx FEDEX_90_OFF should be marked up 10% (90% passed on)
                TestParam(
                    carrier = "FEDEX",
                    service = "FEDEX_90_OFF",
                    carrierAccountId = "fedex_account_id",
                    allOtherDiscountBps = 90_00L,
                    rate = usd(1000),
                    listRate = usd(2000),
                    // 10.00 + (20.00 - 10.00) * (1.00 - 0.90) = 10.00 + 1.00 = 11.00
                    expectedRate = usd(1100),
                ),
                // FedEx FEDEX_90_OFF will not be marked up with brand override (100% passed on)
                TestParam(
                    // Brand override
                    brandToken = "b_withOverride".toToken(),
                    carrier = "FEDEX",
                    service = "FEDEX_90_OFF",
                    carrierAccountId = "fedex_account_id",
                    allOtherDiscountBps = 90_00L,
                    rate = usd(1000),
                    listRate = usd(2000),
                    expectedRate = usd(1000),
                ),
                // Rate is marked up by 70%
                TestParam(
                    carrier = "Carrier",
                    allOtherDiscountBps = 90_00L,
                    rate = usd(1000),
                    listRate = usd(2000),
                    // 10.00 * (100% + 70%) = 10.00 * 1.70 = 17.00
                    expectedRate = usd(1700),
                ),
                // FedEx services other than FEDEX_GROUND should be marked up by 70%
                TestParam(
                    carrier = "FEDEX",
                    service = "FEDEX_NOT_GROUND",
                    allOtherDiscountBps = null,
                    rate = usd(1000),
                    listRate = usd(2000),
                    // 10.00 * (100% + 70%) = 10.00 * 1.70 = 17.00
                    expectedRate = usd(1700),
                ),
                // FedEx services other than FEDEX_GROUND will not be marked up with brand override (100% passed on)
                TestParam(
                    // Brand override
                    brandToken = "b_withOverride".toToken(),
                    carrier = "FEDEX",
                    service = "FEDEX_NOT_GROUND",
                    allOtherDiscountBps = null,
                    rate = usd(1000),
                    listRate = usd(2000),
                    expectedRate = usd(1000),
                ),
                // UPS DAP rates are pre-discounted by UPS, so Faire does not apply margin.
                TestParam(
                    carrier = "UPSDAPPLATFORM",
                    service = "Ground",
                    allOtherDiscountBps = 90_00L,
                    rate = usd(1000),
                    listRate = usd(2000),
                    expectedRate = usd(1000),
                ),
                // Regular UPS (non-DAP) is still marked up at the default 70%.
                TestParam(
                    carrier = "UPS",
                    service = "Ground",
                    allOtherDiscountBps = 90_00L,
                    rate = usd(1000),
                    listRate = usd(2000),
                    // 10.00 * (100% + 70%) = 17.00
                    expectedRate = usd(1700),
                ),
            )
        }
    }
}
