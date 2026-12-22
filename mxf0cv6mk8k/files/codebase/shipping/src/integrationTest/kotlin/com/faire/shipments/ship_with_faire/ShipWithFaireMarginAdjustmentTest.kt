package com.faire.shipments.ship_with_faire

import com.faire.address.AddressFixtures
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.bpsToRate
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.currencyUnit
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.money.plus
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShipmentPricingPolicyType.USER_FUNDED_SHIPPING_PRICING_POLICY
import com.faire.proto.data.ShippingRate
import com.faire.proto.easypost.EasyPostUserType.PARENT_USER
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.api.UpsDapTermsState
import com.faire.shipments.ShipWithFaireTestHelper
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.service.ShippingRateAdjuster
import com.faire.shipments.service.ShippingRateService
import com.faire.shipments.shipping_rates.data.BuyShippingRateData
import com.faire.shipments.shipping_rates.data.ShippingRateOrder
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.ups_dap.service.UpsDapCarrierAccountService
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import com.faire.vendor.easypost.FakeEasyPostServiceApi.EasyPostShippingRate
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val USER_FUNDED_SHIPPING_MARGIN_BPS = 50_00L.bpsToRate()

/**
 * Tests for Ship With Faire margin adjustments. When the lowest negotiable shipping rate is not the lowest rate after
 * we've applied our margins, we will adjust the margins down to beat the next best adjusted shipping rate. We will
 * never adjust a margin to be negative (i.e. charge less than we're paying for shipping).
 *
 * Pure-math adjustment cases live as unit tests on RealShippingRateAdjuster.adjustLowestNegotiableRate in
 * shipping-migrating; this class keeps the flows whose failure mode is money movement or whose assertions span the
 * buy-flow adjustment.
 *
 * See more details [here](https://www.notion.so/faire/Fix-SwF-margin-c940f47868c949caac6ac32033ddce4a).
 */
@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class ShipWithFaireMarginAdjustmentTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var easyPostServiceApi: FakeEasyPostServiceApi

    @Inject
    private lateinit var shipWithFaireTestHelper: ShipWithFaireTestHelper

    @Inject
    private lateinit var shippingRateAdjuster: ShippingRateAdjuster

    @Inject
    private lateinit var shippingRateService: ShippingRateService

    @Inject
    private lateinit var upsDapCarrierAccountService: UpsDapCarrierAccountService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shippingBrandSeeder: ShippingBrandSeeder

    @Inject
    private lateinit var shippingAddressSeeder: ShippingAddressSeeder

    private val brandToken = Token.generate<BRAND>()
    private val originAddressToken = Token.generate<ADDRESS>()

    @BeforeEach
    fun setup() {
        shippingBrandSeeder.create(token = brandToken)
        shippingAddressSeeder.create(originAddressToken)
        upsDapCarrierAccountService.createCarrierAccount(
            brandToken = brandToken,
            addressToken = originAddressToken,
            brandEmailAddress = "brand@example.com",
            userFullName = "Test Brand",
        )
    }

    @Test
    fun `No margin adjustment is applied if brand user does not select the adjusted shipping rate`() {
        val shippingRates = listOf(
            EasyPostShippingRate("UPS", rate = 10_00L, listRate = 14_00L, retailRate = 10_00L, currencyUnit = USD),
            EasyPostShippingRate("Acme", rate = 12_00L, listRate = 15_00L, retailRate = 20_00L, currencyUnit = USD),
            // We don't charge margin for USPS
            EasyPostShippingRate("USPS", rate = 11_00L, listRate = 15_00L, retailRate = 18_00L, currencyUnit = USD),
        )
        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val adjustedShippingRates = getShipWithFaireShippingRates()
        with(adjustedShippingRates) {
            assertThat(single { it.carrierName == "UPS" }.cost).isEqualToUSD(10_90L)
            // $12.00 * 1.5 margin = $18.00
            assertThat(single { it.carrierName == "Acme" }.cost).isEqualToUSD(18_00L)
            assertThat(single { it.carrierName == "USPS" }.cost).isEqualToUSD(shippingRates[2].rate)
        }

        // Brand selected the non-adjusted shipping cost and is charged full margin
        assertOnShippingCostPurchase(adjustedShippingRates.single { it.carrierName == "Acme" })
    }

    @Test
    fun `Shipping, handling and signature costs are not affected by margin adjustments`() {
        val shippingRates = listOf(
            EasyPostShippingRate("UPS", rate = 10_00L, listRate = 14_00L, retailRate = 10_00L, currencyUnit = USD),
            EasyPostShippingRate("FedEx", rate = 12_00L, listRate = 15_00L, retailRate = 20_00L, currencyUnit = USD),
            // We don't charge margin for USPS
            EasyPostShippingRate("USPS", rate = 11_00L, listRate = 15_00L, retailRate = 18_00L, currencyUnit = USD),
        )
        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val adjustedShippingRates = getShipWithFaireShippingRates()
        with(adjustedShippingRates) {
            assertThat(single { it.carrierName == "UPS" }.cost).isEqualToUSD(10_90L)
            // $12.00 * 1.5 margin = $18.00
            assertThat(single { it.carrierName == "FedEx" }.cost).isEqualToUSD(18_00L)
            assertThat(single { it.carrierName == "USPS" }.cost).isEqualToUSD(shippingRates[2].rate)
        }

        // Brand selected the adjusted shipping cost and includes S&H and signature costs
        assertOnShippingCostPurchase(
            shippingRate = adjustedShippingRates.single { it.carrierName == "UPS" },
            shippingAndHandlingCost = moneyOf(10_00, USD),
            signatureCost = moneyOf(2_50, USD),
        )
    }

    @Test
    fun `Discounted margin rate is preserved if shipping costs increase between order creation and buying shipping`() {
        val shippingRates = listOf(
            EasyPostShippingRate("UPS", rate = 10_00L, listRate = 20_00L, retailRate = 30_00L, currencyUnit = USD),
            // We don't charge margin for USPS
            EasyPostShippingRate("USPS", rate = 11_00L, listRate = 15_00L, retailRate = 18_00L, currencyUnit = USD),
        )
        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val adjustedShippingRates = getShipWithFaireShippingRates()
        with(adjustedShippingRates) {
            /*
             * Originally calculated at $15 with pricing policy, then adjusted to:
             * $10.00 + (0.9 * ($11.00 - $10.00)) = $10.90
             *
             * Original margin = $5 / $10 = 50%, discounted margin = $0.90 / $10 = 9%
             */
            assertThat(single { it.carrierName == "UPS" }.cost).isEqualToUSD(10_90L)
            assertThat(single { it.carrierName == "USPS" }.cost).isEqualToUSD(11_00L)
        }

        val updatedShippingRates = listOf(
            EasyPostShippingRate("UPS", rate = 11_00L, listRate = 17_00L, retailRate = 31_00L, currencyUnit = USD),
            EasyPostShippingRate("USPS", rate = 12_00, listRate = 22_00L, retailRate = 23_00L, currencyUnit = USD),
        )
        easyPostServiceApi.setEasypostShippingRates(updatedShippingRates)

        val selectedShippingRate = adjustedShippingRates.single { it.carrierName == "UPS" }
        // The discounted margin of 9% is applied to the new price:
        // $11.00 + (0.09 * ($17.00 - $11.00)) = $11.54
        val expectedShippingCost = moneyOf(11_54, USD)
        val adjustedOrder = buyAdjustedShippingRate(selectedShippingRate)
        with(adjustedOrder.shippableParcels.single().selectedRate) {
            assertThat(carrierName).isEqualTo(selectedShippingRate.carrierName)
            assertThat(serviceName).isEqualTo(selectedShippingRate.serviceName)
            assertThat(faireAdjustedCostWithUserFundedShippingPricingPolicy).isEqualTo(expectedShippingCost)
        }
        assertThat(adjustedOrder.shippingAndHandlingCost).isNull()
        assertThat(adjustedOrder.shippableParcels.single().signatureCost).isNull()

        // Discounted rate is preserved on the adjusted buy order
        val shippingCost = adjustedOrder.shippableParcels.single()
            .selectedRate.faireAdjustedCostWithUserFundedShippingPricingPolicy
        assertThat(shippingCost).isEqualTo(expectedShippingCost)
    }

    private fun getShipWithFaireShippingRates(): List<ShippingRate> =
        shipWithFaireTestHelper.getShipWithFaireShippingRates(
            brandToken = brandToken,
            parcels = listOf(regularParcel),
            fromAddress = usFromAddress,
            toAddress = retailerToAddress,
        ).rates

    private fun assertOnShippingCostPurchase(
        shippingRate: ShippingRate,
        shippingAndHandlingCost: FaireMoney? = null,
        signatureCost: FaireMoney? = null,
    ) {
        acceptUpsDapTerms()

        val adjustedOrder = buyAdjustedShippingRate(
            shippingRate = shippingRate,
            shippingAndHandlingCost = shippingAndHandlingCost,
            signatureCost = signatureCost,
        )
        with(adjustedOrder.shippableParcels.single().selectedRate) {
            assertThat(carrierName).isEqualTo(shippingRate.carrierName)
            assertThat(serviceName).isEqualTo(shippingRate.serviceName)
            assertThat(faireAdjustedCostWithUserFundedShippingPricingPolicy).isEqualTo(shippingRate.cost)
        }
        assertThat(adjustedOrder.shippingAndHandlingCost).isEqualTo(shippingAndHandlingCost)
        assertThat(adjustedOrder.shippableParcels.single().signatureCost).isEqualTo(signatureCost)

        val totalCost = shippingRate.cost!! +
            (shippingAndHandlingCost ?: moneyOf(0, shippingRate.cost!!.currencyUnit()))

        val shippingCost = adjustedOrder.shippableParcels.single()
            .selectedRate.faireAdjustedCostWithUserFundedShippingPricingPolicy!! +
            (
                adjustedOrder.shippingAndHandlingCost
                    ?: moneyOf(
                        0,
                        adjustedOrder.shippableParcels.single()
                            .selectedRate.faireAdjustedCostWithUserFundedShippingPricingPolicy!!.currencyUnit(),
                    )
                )
        assertThat(shippingCost).isEqualTo(totalCost)
    }

    private fun buyAdjustedShippingRate(
        shippingRate: ShippingRate,
        shippingAndHandlingCost: FaireMoney? = null,
        signatureCost: FaireMoney? = null,
    ): ShippingRateOrder {
        val order = shippingRateService.buyShippingRate(
            buyShippingRateData = BuyShippingRateData(
                apiVendor = shippingRate.apiVendor!!,
                apiVendorOrderId = shippingRate.apiVendorOrderId,
                apiVendorParcelId = null,
                apiVendorRateId = null,
                serviceName = shippingRate.serviceName!!,
                carrierName = shippingRate.carrierName!!,
                shippingAndHandlingCost = shippingAndHandlingCost,
                userType = PARENT_USER,
            ),
            brandToken = brandToken,
        )
        val orderWithSignatureCost = order.copy(
            shippableParcels = order.shippableParcels.map { shippableParcel ->
                shippableParcel.copy(signatureCost = signatureCost)
            },
        )
        return shippingRateAdjuster.adjustRatesForOrder(
            brandToken = brandToken,
            order = orderWithSignatureCost,
            currencyUnit = USD,
            currencyConversionDateTime = null,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
            userFundedShippingMarginBps = USER_FUNDED_SHIPPING_MARGIN_BPS,
        )
    }

    private fun acceptUpsDapTerms() {
        val carrierAccount = upsDapCarrierAccountService.acceptTermsForBrandShippingAddressCarrierAccount(
            brandToken = brandToken,
            addressToken = originAddressToken,
        )
        assertThat(carrierAccount.termsState).isEqualTo(UpsDapTermsState.ACCEPTED)
    }

    private val usFromAddress = ExpandedAddress(
        address = AddressFixtures.USA_ADDRESS_NEW_YORK.copy(token = originAddressToken.id),
        company = "Test",
        email = null,
        phoneNumber = null,
    )

    private val retailerToAddress = ExpandedAddress(
        address = AddressFixtures.USA_ADDRESS_BOSTON,
        company = "Test",
        email = null,
        phoneNumber = null,
    )

    private val regularParcel = Parcel(
        dimension = Dimension(length = 12.0, width = 12.0, height = 12.0, unit = DistanceUnit.INCHES),
        weight = Weight(weightValue = 50.0, weightUnit = MassUnit.POUNDS),
    )
}
