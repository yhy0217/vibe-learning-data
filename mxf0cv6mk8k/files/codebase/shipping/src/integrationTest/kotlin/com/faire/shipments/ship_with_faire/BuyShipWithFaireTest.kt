package com.faire.shipments.ship_with_faire

import com.faire.address.AddressFixtures.CANADA_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS_NEW_YORK
import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.data.ShippingRate
import com.faire.proto.easypost.EasyPostAddress
import com.faire.proto.easypost.EasyPostError
import com.faire.proto.easypost.EasyPostMessage
import com.faire.proto.easypost.EasyPostParcel
import com.faire.proto.easypost.EasyPostRate
import com.faire.proto.iso3166.ISO3166Alpha3.USA
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.ShipWithFaireCarrierAccount
import com.faire.proto.shipping.api.GetShipWithFaireShippingRatesResponse
import com.faire.settings.SettingsMutator
import com.faire.settings.ShipWithFaireSetting.SHIP_WITH_FAIRE_CARRIER_ACCOUNTS
import com.faire.shipments.CoreShipmentSetting.ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207
import com.faire.shipments.ShipWithFaireTestHelper
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.rates.BuySwfRateResult
import com.faire.shipments.service.toEasyPostParcel
import com.faire.shipments.ups_dap.CoreShipmentSetting.ENABLE_UPS_FALLBACK_FROM_UPS_DAP_FOR_BLACKLISTED_ADDRESSES_260512
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.ups_dap.service.UpsDapCarrierAccountService
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import com.faire.vendor.easypost.FakeEasyPostServiceApi.EasyPostShippingRate
import com.faire.vendor.easypost.FakeUpsDapGhostAccountEasyPostServiceApi
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val UPS_DAP_GROUND_RATE_ID = "UPS_DAP_GROUND"
private const val UPS_DAP_GROUND_RATE_CENTS = 4_924L
private const val UPS_GROUND_RATE_ID = "UPS_GROUND"
private const val BRAND_EMAIL_ADDRESS = "brand@example.com"
private const val BRAND_CONTACT_NAME = "Test Brand"

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class BuyShipWithFaireTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var shipWithFaireTestHelper: ShipWithFaireTestHelper

    @Inject
    private lateinit var easyPostServiceApi: FakeEasyPostServiceApi

    @Inject
    private lateinit var upsDapGhostAccountEasyPostServiceApi: FakeUpsDapGhostAccountEasyPostServiceApi

    @Inject
    private lateinit var settingsMutator: SettingsMutator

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
    private val canadaAddressToken = Token.generate<ADDRESS>()
    private val destinationAddressToken = Token.generate<ADDRESS>()

    @BeforeEach
    fun setup() {
        shippingBrandSeeder.create(token = brandToken)
        shippingAddressSeeder.create(originAddressToken)
        shippingAddressSeeder.create(
            token = canadaAddressToken,
            city = "Vaughan",
            state = LegacyStateOrProvince.ON,
            postalCode = "L4J 7G7",
            country = Country.CAN,
        )
        shippingAddressSeeder.create(
            token = destinationAddressToken,
            name = "Retailer",
            city = "New York",
            state = LegacyStateOrProvince.NY,
            postalCode = "10011",
            country = Country.USA,
        )
    }

    @Test
    fun `sends correct EndShipper ID to EasyPost when brand has multiple addresses`() {
        easyPostServiceApi.setEasypostShippingRates(
            listOf(
                EasyPostShippingRate(
                    carrier = "UPS",
                    service = "ground",
                    rate = 12_00L,
                    listRate = 15_00L,
                    retailRate = 20_00L,
                    currencyUnit = USD,
                ),
            ),
        )

        // Buy a US-originated shipment, which should create an EndShipper for the US address.
        buyShipWithFaireRate(fromAddress = usFromAddress, shouldFilter = false)
        val americanEndShipperId = getLastEndShipperId()

        // Buy with a Canada ship-from address instead — this used to update the unique EndShipper
        // of the brand. EndShippers are now per address, so the US EndShipper must remain unchanged.
        buyShipWithFaireRate(fromAddress = canadaFromAddress, shouldFilter = false)
        val canadianEndShipperId = getLastEndShipperId()

        assertThat(canadianEndShipperId).isNotEqualTo(americanEndShipperId)

        buyShipWithFaireRate(fromAddress = usFromAddress, shouldFilter = false)

        assertThat(getLastEndShipperId()).isEqualTo(americanEndShipperId)
    }

    @Test
    fun `can quote and buy UPS DAP multi parcel shipment when EasyPost returns aggregate rates`() {
        settingsMutator.writeSingleValue(
            setting = SHIP_WITH_FAIRE_CARRIER_ACCOUNTS,
            value = listOf(
                ShipWithFaireCarrierAccount(
                    vendor = ShippingApiVendor.EASYPOST,
                    vendorCarrierAccountId = "easypost_ups_account_id",
                    carrier = ShipmentCarrier.UPS.easyPostName,
                    supportsDomesticShipments = true,
                    supportsCrossBorderShipments = true,
                    supportsInternalShipments = true,
                    allowedFromCountries = listOf(USA),
                    signatureVerificationCost = FaireMoney(amountCents = 0, currency = "USD"),
                    availableServices = listOf("Ground"),
                    presetParcels = listOf(),
                    description = "UPS USA",
                ),
            ),
        )
        settingsMutator.writeSingleValue(setting = ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207, value = true)

        val parcels = listOf(
            Parcel(
                dimension = Dimension(length = 20.0, width = 20.0, height = 25.0, unit = DistanceUnit.INCHES),
                weight = Weight(weightValue = 368.0, weightUnit = MassUnit.OUNCES),
                vendorReference = "${brandToken.id}-0",
            ),
            Parcel(
                dimension = Dimension(length = 20.0, width = 20.0, height = 25.0, unit = DistanceUnit.INCHES),
                weight = Weight(weightValue = 384.0, weightUnit = MassUnit.OUNCES),
                vendorReference = "${brandToken.id}-1",
            ),
        )
        val easyPostParcels = parcels.map { it.toEasyPostParcel() }
        val upsDapGroundRate = EasyPostRate(
            carrier = ShipmentCarrier.UPS_DAP.easyPostName,
            service = "Ground",
            rate = "49.24",
            list_rate = "87.38",
            retail_rate = "87.38",
            currency = "USD",
            list_currency = "USD",
            retail_currency = "USD",
            carrier_account_id = "ups_dap_carrier_account_id",
            id = UPS_DAP_GROUND_RATE_ID,
        )

        upsDapCarrierAccountService.createCarrierAccount(
            brandToken = brandToken,
            addressToken = originAddressToken,
            brandEmailAddress = BRAND_EMAIL_ADDRESS,
            userFullName = BRAND_CONTACT_NAME,
        )
        upsDapCarrierAccountService.acceptTermsForBrandShippingAddressCarrierAccount(
            brandToken = brandToken,
            addressToken = originAddressToken,
        )
        easyPostServiceApi.setRawEasypostShippingRates(listOf(upsDapGroundRate))
        enqueueGeneralRates(easyPostParcels)
        enqueueUpsDapAggregateRates(
            easyPostParcels = easyPostParcels,
            upsDapGroundRate = upsDapGroundRate,
        )

        val ratesResponse = getShipWithFaireShippingRates(
            parcels = parcels,
            fromAddress = usFromAddress,
            shouldFilter = true,
        )
        val upsDapRate = ratesResponse.rates.single { rate ->
            rate.carrierName == ShipmentCarrier.UPS_DAP.easyPostName && rate.serviceName == "Ground"
        }
        assertThat(upsDapRate.cost).isEqualToUSD(UPS_DAP_GROUND_RATE_CENTS)
        assertThat(ratesResponse.messages.map { it.carrierName }).doesNotContain(
            ShipmentCarrier.UPS_DAP.easyPostName.lowercase(),
        )

        val buyResponse = buyShipWithFaireRate(rate = upsDapRate)

        with(buyResponse) {
            assertThat(carrier).isEqualTo(ShipmentCarrier.UPS_DAP.easyPostName)
            assertThat(service).isEqualTo("Ground")
            assertThat(shippingLabelCost).isEqualToUSD(UPS_DAP_GROUND_RATE_CENTS)
            assertThat(purchasedParcels).hasSize(2)
        }
    }

    @Test
    fun `delayed UPS filtering shows UPS fallback when UPS DAP account creation fails`() {
        writeUpsDapFallbackCarrierAccounts()
        settingsMutator.writeSingleValue(setting = ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207, value = true)

        val rates = UpsDapFallbackRates()

        val dapSuccessRatesResponse = getRatesWithSuccessfulUpsDapAccount(rates)
        assertThat(dapSuccessRatesResponse.rates.map { it.carrierName })
            .contains(ShipmentCarrier.UPS_DAP.easyPostName, ShipmentCarrier.FEDEX.easyPostName)
        assertThat(dapSuccessRatesResponse.rates.map { it.carrierName })
            .doesNotContain(ShipmentCarrier.UPS.easyPostName)

        val dapFailureRatesResponse = getRatesWithFailedUpsDapAccountCreation(rates)
        assertThat(dapFailureRatesResponse.rates.map { it.carrierName })
            .contains(ShipmentCarrier.UPS.easyPostName, ShipmentCarrier.FEDEX.easyPostName)
        assertThat(dapFailureRatesResponse.rates.map { it.carrierName })
            .doesNotContain(ShipmentCarrier.UPS_DAP.easyPostName)
        assertThat(dapFailureRatesResponse.messages).isEmpty()
    }

    private data class UpsDapFallbackRates(
        val upsGroundRate: EasyPostRate = EasyPostRate(
            carrier = ShipmentCarrier.UPS.easyPostName,
            service = "Ground",
            rate = "49.24",
            list_rate = "87.38",
            retail_rate = "87.38",
            currency = "USD",
            list_currency = "USD",
            retail_currency = "USD",
            carrier_account_id = "easypost_ups_account_id",
            id = UPS_GROUND_RATE_ID,
        ),
        val upsDapGroundRate: EasyPostRate = EasyPostRate(
            carrier = ShipmentCarrier.UPS_DAP.easyPostName,
            service = "Ground",
            rate = "49.24",
            list_rate = "87.38",
            retail_rate = "87.38",
            currency = "USD",
            list_currency = "USD",
            retail_currency = "USD",
            carrier_account_id = "ups_dap_carrier_account_id",
            id = UPS_DAP_GROUND_RATE_ID,
        ),
        val fedExGroundRate: EasyPostRate = EasyPostRate(
            carrier = ShipmentCarrier.FEDEX.easyPostName,
            service = "FEDEX_GROUND",
            rate = "10.00",
            list_rate = "10.00",
            retail_rate = "10.00",
            currency = "USD",
            list_currency = "USD",
            retail_currency = "USD",
            carrier_account_id = "easypost_fedex_account_id",
            id = "FEDEX_GROUND_RATE",
        ),
    )

    private data class RatesContext(
        val brandToken: Token<BRAND>,
        val originAddressToken: Token<ADDRESS>,
        val fromAddress: ExpandedAddress,
        val parcels: List<Parcel>,
    )

    private fun getRatesWithSuccessfulUpsDapAccount(
        rates: UpsDapFallbackRates,
    ): GetShipWithFaireShippingRatesResponse {
        settingsMutator.writeSingleValue(
            setting = ENABLE_UPS_FALLBACK_FROM_UPS_DAP_FOR_BLACKLISTED_ADDRESSES_260512,
            value = false,
        )
        val context = createRatesContext()
        val easyPostParcels = context.parcels.map { it.toEasyPostParcel() }
        enqueueRates(easyPostParcels = easyPostParcels, rates = listOf(rates.fedExGroundRate))
        enqueueRates(easyPostParcels = easyPostParcels, rates = listOf(rates.upsDapGroundRate))

        return getShipWithFaireShippingRates(
            brandToken = context.brandToken,
            parcels = context.parcels,
            fromAddress = context.fromAddress,
        )
    }

    private fun getRatesWithFailedUpsDapAccountCreation(
        rates: UpsDapFallbackRates,
    ): GetShipWithFaireShippingRatesResponse {
        settingsMutator.writeSingleValue(
            setting = ENABLE_UPS_FALLBACK_FROM_UPS_DAP_FOR_BLACKLISTED_ADDRESSES_260512,
            value = true,
        )
        upsDapGhostAccountEasyPostServiceApi.failNextCreateUpsDapCarrierAccountWithError(
            error = EasyPostError.Error(
                code = "422",
                message = "Missing or Invalid Pickup Address.",
            ),
        )
        val context = createRatesContext()
        enqueueRates(
            easyPostParcels = context.parcels.map { it.toEasyPostParcel() },
            rates = listOf(rates.upsGroundRate, rates.fedExGroundRate),
        )

        return getShipWithFaireShippingRates(
            brandToken = context.brandToken,
            parcels = context.parcels,
            fromAddress = context.fromAddress,
        )
    }

    private fun createRatesContext(): RatesContext {
        val contextBrandToken = Token.generate<BRAND>()
        val contextOriginAddressToken = Token.generate<ADDRESS>()
        shippingBrandSeeder.create(token = contextBrandToken)
        shippingAddressSeeder.create(contextOriginAddressToken)
        val parcels = listOf(
            Parcel(
                dimension = Dimension(length = 20.0, width = 20.0, height = 25.0, unit = DistanceUnit.INCHES),
                weight = Weight(weightValue = 368.0, weightUnit = MassUnit.OUNCES),
                vendorReference = "${contextBrandToken.id}-0",
            ),
        )
        return RatesContext(
            brandToken = contextBrandToken,
            originAddressToken = contextOriginAddressToken,
            fromAddress = ExpandedAddress(
                address = USA_ADDRESS.copy(token = contextOriginAddressToken.id),
                company = "Test",
                email = BRAND_EMAIL_ADDRESS,
                phoneNumber = "5555555555",
            ),
            parcels = parcels,
        )
    }

    private fun writeUpsDapFallbackCarrierAccounts() {
        settingsMutator.writeSingleValue(
            setting = SHIP_WITH_FAIRE_CARRIER_ACCOUNTS,
            value = listOf(
                ShipWithFaireCarrierAccount(
                    vendor = ShippingApiVendor.EASYPOST,
                    vendorCarrierAccountId = "easypost_ups_account_id",
                    carrier = ShipmentCarrier.UPS.easyPostName,
                    supportsDomesticShipments = true,
                    supportsCrossBorderShipments = true,
                    supportsInternalShipments = true,
                    allowedFromCountries = listOf(USA),
                    signatureVerificationCost = FaireMoney(amountCents = 0, currency = "USD"),
                    availableServices = listOf("Ground"),
                    presetParcels = listOf(),
                    description = "UPS USA",
                ),
                ShipWithFaireCarrierAccount(
                    vendor = ShippingApiVendor.EASYPOST,
                    vendorCarrierAccountId = "easypost_fedex_account_id",
                    carrier = ShipmentCarrier.FEDEX.easyPostName,
                    supportsDomesticShipments = true,
                    supportsCrossBorderShipments = true,
                    supportsInternalShipments = true,
                    allowedFromCountries = listOf(USA),
                    signatureVerificationCost = FaireMoney(amountCents = 0, currency = "USD"),
                    availableServices = listOf("FEDEX_GROUND"),
                    presetParcels = listOf(),
                    description = "FedEx USA",
                ),
            ),
        )
    }

    private fun buyShipWithFaireRate(
        fromAddress: ExpandedAddress = usFromAddress,
        rate: ShippingRate? = null,
        shouldFilter: Boolean = true,
    ): BuySwfRateResult {
        val selectedRate = rate ?: getShipWithFaireShippingRates(
            parcels = singleParcel(),
            fromAddress = fromAddress,
            shouldFilter = shouldFilter,
        ).rates.first()

        return shipWithFaireTestHelper.buyShipWithFaireShippingRate(
            brandToken = brandToken,
            rate = selectedRate,
            originAddressToken = fromAddress.address.token!!.toToken(),
            destinationAddressToken = destinationAddressToken,
        )
    }

    private fun getShipWithFaireShippingRates(
        parcels: List<Parcel>,
        fromAddress: ExpandedAddress = usFromAddress,
        brandToken: Token<BRAND> = this.brandToken,
        shouldFilter: Boolean = true,
    ): GetShipWithFaireShippingRatesResponse = shipWithFaireTestHelper.getShipWithFaireShippingRates(
        brandToken = brandToken,
        parcels = parcels,
        fromAddress = fromAddress,
        toAddress = retailerToAddress,
        shouldFilter = shouldFilter,
        contactEmail = BRAND_EMAIL_ADDRESS,
        contactName = BRAND_CONTACT_NAME,
    )

    private fun getLastEndShipperId(): String? {
        val lastShipment = easyPostServiceApi.lastCreateOrderRequest?.order?.shipments?.single()
        return lastShipment?.options?.end_shipper_id
    }

    private fun enqueueRates(easyPostParcels: List<EasyPostParcel>, rates: List<EasyPostRate>) {
        easyPostServiceApi.enqueueRateResponse(
            ratesByParcel = easyPostParcels.associateWith { rates },
            fromAddress = easyPostFromAddress,
            toAddress = easyPostToAddress,
        )
    }

    private fun enqueueGeneralRates(easyPostParcels: List<EasyPostParcel>) {
        easyPostServiceApi.enqueueRateResponse(
            ratesByParcel = easyPostParcels.associateWith { listOf() },
            fromAddress = easyPostFromAddress,
            toAddress = easyPostToAddress,
        )
    }

    private fun enqueueUpsDapAggregateRates(
        easyPostParcels: List<EasyPostParcel>,
        upsDapGroundRate: EasyPostRate,
    ) {
        easyPostServiceApi.enqueueRateResponse(
            ratesByParcel = mapOf(
                easyPostParcels[0] to listOf(upsDapGroundRate),
                easyPostParcels[1] to listOf(),
            ),
            messages = listOf(
                EasyPostMessage(
                    carrier = ShipmentCarrier.UPS_DAP.easyPostName,
                    message = "${ShipmentCarrier.UPS_DAP.easyPostName} multi-shipment rate includes this shipment.",
                    type = "rate_message",
                ),
            ),
            fromAddress = easyPostFromAddress,
            toAddress = easyPostToAddress,
        )
    }

    private fun singleParcel(): List<Parcel> {
        return listOf(
            Parcel(
                dimension = Dimension(length = 20.0, width = 20.0, height = 25.0, unit = DistanceUnit.INCHES),
                weight = Weight(weightValue = 368.0, weightUnit = MassUnit.OUNCES),
                vendorReference = "${brandToken.id}-0",
            ),
        )
    }

    private val usFromAddress = ExpandedAddress(
        address = USA_ADDRESS.copy(token = originAddressToken.id),
        company = "Test",
        email = BRAND_EMAIL_ADDRESS,
        phoneNumber = "5555555555",
    )

    private val canadaFromAddress = ExpandedAddress(
        address = CANADA_ADDRESS.copy(token = canadaAddressToken.id),
        company = "Test",
        email = BRAND_EMAIL_ADDRESS,
        phoneNumber = "5555555555",
    )

    private val retailerToAddress = ExpandedAddress(
        address = USA_ADDRESS_NEW_YORK.copy(token = destinationAddressToken.id),
        company = "Test",
        email = null,
        phoneNumber = "5555555555",
    )

    private val easyPostFromAddress = EasyPostAddress(
        street1 = USA_ADDRESS.address1,
        city = USA_ADDRESS.city,
        state = USA_ADDRESS.state,
        zip = USA_ADDRESS.postalCode,
        country = USA_ADDRESS.country,
        phone = "5555555555",
    )

    private val easyPostToAddress = EasyPostAddress(
        street1 = USA_ADDRESS_NEW_YORK.address1,
        city = USA_ADDRESS_NEW_YORK.city,
        state = USA_ADDRESS_NEW_YORK.state,
        zip = USA_ADDRESS_NEW_YORK.postalCode,
        country = USA_ADDRESS_NEW_YORK.country,
        phone = "5555555555",
    )
}
