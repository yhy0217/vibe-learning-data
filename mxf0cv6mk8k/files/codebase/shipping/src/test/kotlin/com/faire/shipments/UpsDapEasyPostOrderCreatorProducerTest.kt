package com.faire.shipments

import com.faire.address.AddressFixtures.CANADA_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS_NEW_YORK
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Address
import com.faire.proto.easypost.EasyPostUserType
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.ShipWithFaireCarrierAccount
import com.faire.proto.shipping.api.BrandShippingAddressUpsDapCarrierAccount
import com.faire.proto.shipping.api.UpsDapTermsState
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.ENABLE_UPS_DAP_USA_TO_INTERNATIONAL_260609
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.addresses.data.ValidatedAddresses
import com.faire.shipments.producers.CarrierRatesGraph
import com.faire.shipments.producers.UpsDapEasyPostOrderCreatorProducer
import com.faire.shipments.purchase.ShippingPreferences
import com.faire.shipments.service.ShippingRateService
import com.faire.shipments.ship_with_faire.ShipWithFaireService
import com.faire.shipments.shipping_rates.data.ShippingRateResultData
import com.faire.shipments.ups_dap.CoreShipmentSetting.ENABLE_UPS_FALLBACK_FROM_UPS_DAP_FOR_BLACKLISTED_ADDRESSES_260512
import com.faire.shipping.ups_dap.service.UpsDapCarrierAccountService
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class UpsDapEasyPostOrderCreatorProducerTest {
    private val shippingRatesService: ShippingRateService = mockk()
    private val shipWithFaireService: ShipWithFaireService = mockk()
    private val upsDapCarrierAccountService: UpsDapCarrierAccountService = mockk()
    private val settings: Settings = mockk()

    private val producer = UpsDapEasyPostOrderCreatorProducer(
        shippingRatesService = shippingRatesService,
        shipWithFaireService = shipWithFaireService,
        upsDapCarrierAccountService = upsDapCarrierAccountService,
        settings = settings,
    )

    private val brandToken = Token.generate<BRAND>()
    private val fromAddressToken = Token.generate<ADDRESS>()

    @BeforeEach
    fun setUp() {
        every { settings.get(brandToken, ENABLE_UPS_DAP_USA_TO_INTERNATIONAL_260609) } returns false
    }

    @Test
    fun `single-parcel USA-USA still calls UPS DAP rate fetch`() {
        val upsCarrierAccount = ShipWithFaireCarrierAccount(
            carrier = ShipmentCarrier.UPS.easyPostName,
            allowedFromCountries = listOf(ISO3166Alpha3.USA),
        )
        every {
            shipWithFaireService.getApplicableCarrierAccounts(
                apiVendor = any(),
                fromAddressToken = any(),
                fromCountry = any(),
                toCountry = any(),
                parcels = any(),
                isInternal = any(),
            )
        } returns listOf(upsCarrierAccount)
        every {
            upsDapCarrierAccountService.getCarrierAccount(brandToken, fromAddressToken)
        } returns BrandShippingAddressUpsDapCarrierAccount(
            brandToken = brandToken.id,
            addressToken = fromAddressToken.id,
            termsState = UpsDapTermsState.ACCEPTED,
            carrierAccountId = "ups_dap_carrier_account_id",
        )
        val expectedRates = ShippingRateResultData(listOf(), listOf())
        val capturedCarriers = stubGetShippingRates(expectedRates)

        val result = producer.produces(buildInput(parcelCount = 1))

        assertThat(result).isSameAs(expectedRates)
        assertThat(capturedCarriers).hasSize(1)
        assertThat(capturedCarriers.single()).containsExactly(
            upsCarrierAccount.copy(vendorCarrierAccountId = "ups_dap_carrier_account_id"),
        )
    }

    @Test
    fun `single-parcel USA-international with international UPS DAP disabled returns empty result and never touches services`() {
        stubServicesThatShouldNotBeCalled("USA-to-international UPS DAP should stay disabled when the feature setting is off.")

        val result = producer.produces(buildInput(parcelCount = 1, toAddress = CANADA_ADDRESS))

        assertThat(result.shippingRatesData).isEmpty()
        assertThat(result.carrierMessages).isEmpty()
        assertThat(result.upsDapErrorMessage).isNull()
    }

    @Test
    fun `single-parcel USA-international with international UPS DAP enabled calls UPS DAP rate fetch`() {
        every { settings.get(brandToken, ENABLE_UPS_DAP_USA_TO_INTERNATIONAL_260609) } returns true

        val upsCarrierAccount = ShipWithFaireCarrierAccount(
            carrier = ShipmentCarrier.UPS.easyPostName,
            allowedFromCountries = listOf(ISO3166Alpha3.USA),
        )
        every {
            shipWithFaireService.getApplicableCarrierAccounts(
                apiVendor = any(),
                fromAddressToken = any(),
                fromCountry = any(),
                toCountry = any(),
                parcels = any(),
                isInternal = any(),
            )
        } returns listOf(upsCarrierAccount)
        every {
            upsDapCarrierAccountService.getCarrierAccount(brandToken, fromAddressToken)
        } returns BrandShippingAddressUpsDapCarrierAccount(
            brandToken = brandToken.id,
            addressToken = fromAddressToken.id,
            termsState = UpsDapTermsState.ACCEPTED,
            carrierAccountId = "ups_dap_carrier_account_id",
        )
        val expectedRates = ShippingRateResultData(listOf(), listOf())
        val capturedCarriers = stubGetShippingRates(expectedRates)

        val result = producer.produces(buildInput(parcelCount = 1, toAddress = CANADA_ADDRESS))

        assertThat(result).isSameAs(expectedRates)
        assertThat(capturedCarriers).hasSize(1)
        assertThat(capturedCarriers.single()).containsExactly(
            upsCarrierAccount.copy(vendorCarrierAccountId = "ups_dap_carrier_account_id"),
        )
    }

    @Test
    fun `single-parcel USA-USA with delayed filtering on hides UPS DAP account errors`() {
        every { settings.get(ENABLE_UPS_FALLBACK_FROM_UPS_DAP_FOR_BLACKLISTED_ADDRESSES_260512) } returns true
        val upsCarrierAccount = ShipWithFaireCarrierAccount(
            carrier = ShipmentCarrier.UPS.easyPostName,
            allowedFromCountries = listOf(ISO3166Alpha3.USA),
        )
        every {
            shipWithFaireService.getApplicableCarrierAccounts(
                apiVendor = any(),
                fromAddressToken = any(),
                fromCountry = any(),
                toCountry = any(),
                parcels = any(),
                isInternal = any(),
            )
        } returns listOf(upsCarrierAccount)
        every {
            upsDapCarrierAccountService.getCarrierAccount(brandToken, fromAddressToken)
        } returns BrandShippingAddressUpsDapCarrierAccount(
            brandToken = brandToken.id,
            addressToken = fromAddressToken.id,
            errorMessage = "Please correct your address to display UPS rates.",
        )

        val result = producer.produces(buildInput(parcelCount = 1))

        assertThat(result.shippingRatesData).isEmpty()
        assertThat(result.carrierMessages).isEmpty()
        assertThat(result.upsDapErrorMessage).isNull()
    }

    @Test
    fun `single-parcel USA-USA with delayed filtering off preserves UPS DAP account errors`() {
        every { settings.get(ENABLE_UPS_FALLBACK_FROM_UPS_DAP_FOR_BLACKLISTED_ADDRESSES_260512) } returns false
        val upsCarrierAccount = ShipWithFaireCarrierAccount(
            carrier = ShipmentCarrier.UPS.easyPostName,
            allowedFromCountries = listOf(ISO3166Alpha3.USA),
        )
        every {
            shipWithFaireService.getApplicableCarrierAccounts(
                apiVendor = any(),
                fromAddressToken = any(),
                fromCountry = any(),
                toCountry = any(),
                parcels = any(),
                isInternal = any(),
            )
        } returns listOf(upsCarrierAccount)
        every {
            upsDapCarrierAccountService.getCarrierAccount(brandToken, fromAddressToken)
        } returns BrandShippingAddressUpsDapCarrierAccount(
            brandToken = brandToken.id,
            addressToken = fromAddressToken.id,
            errorMessage = "Please correct your address to display UPS rates.",
        )

        val result = producer.produces(buildInput(parcelCount = 1))

        assertThat(result.shippingRatesData).isEmpty()
        assertThat(result.carrierMessages).isEmpty()
        assertThat(result.upsDapErrorMessage).isEqualTo("Please correct your address to display UPS rates.")
    }

    @Test
    fun `multi-parcel USA-USA calls UPS DAP rate fetch`() {
        val upsCarrierAccount = ShipWithFaireCarrierAccount(
            carrier = ShipmentCarrier.UPS.easyPostName,
            allowedFromCountries = listOf(ISO3166Alpha3.USA),
        )
        every {
            shipWithFaireService.getApplicableCarrierAccounts(
                apiVendor = any(),
                fromAddressToken = any(),
                fromCountry = any(),
                toCountry = any(),
                parcels = any(),
                isInternal = any(),
            )
        } returns listOf(upsCarrierAccount)
        every {
            upsDapCarrierAccountService.getCarrierAccount(brandToken, fromAddressToken)
        } returns BrandShippingAddressUpsDapCarrierAccount(
            brandToken = brandToken.id,
            addressToken = fromAddressToken.id,
            termsState = UpsDapTermsState.ACCEPTED,
            carrierAccountId = "ups_dap_carrier_account_id",
        )
        val expectedRates = ShippingRateResultData(listOf(), listOf())
        val capturedCarriers = stubGetShippingRates(expectedRates)

        val result = producer.produces(buildInput(parcelCount = 2))

        assertThat(result).isSameAs(expectedRates)
        assertThat(capturedCarriers).hasSize(1)
        assertThat(capturedCarriers.single()).containsExactly(
            upsCarrierAccount.copy(vendorCarrierAccountId = "ups_dap_carrier_account_id"),
        )
    }

    private fun stubGetShippingRates(expectedRates: ShippingRateResultData): MutableList<List<ShipWithFaireCarrierAccount>?> {
        val capturedCarriers = mutableListOf<List<ShipWithFaireCarrierAccount>?>()
        every {
            shippingRatesService.getShippingRates(
                validatedAddresses = any(),
                customsItemData = any(),
                parcels = any(),
                brandCurrency = any(),
                invoiceNumber = any(),
                isReturn = any(),
                shippingPreferences = any(),
                containsAlcohol = any(),
                brandToken = any(),
                carriers = captureNullable(capturedCarriers),
                dtfsBillingAccount = any(),
                orderContext = any(),
                userType = EasyPostUserType.CHILD_USER,
            )
        } returns expectedRates
        return capturedCarriers
    }

    private fun stubServicesThatShouldNotBeCalled(errorMessage: String) {
        every {
            shipWithFaireService.getApplicableCarrierAccounts(
                apiVendor = any(),
                fromAddressToken = any(),
                fromCountry = any(),
                toCountry = any(),
                parcels = any(),
                isInternal = any(),
            )
        } answers {
            error(errorMessage)
        }
        every {
            shippingRatesService.getShippingRates(
                validatedAddresses = any(),
                customsItemData = any(),
                parcels = any(),
                brandCurrency = any(),
                invoiceNumber = any(),
                isReturn = any(),
                shippingPreferences = any(),
                containsAlcohol = any(),
                brandToken = any(),
                carriers = any(),
                dtfsBillingAccount = any(),
                orderContext = any(),
                userType = any(),
            )
        } answers {
            error(errorMessage)
        }
        every {
            upsDapCarrierAccountService.getCarrierAccount(any(), any())
        } answers {
            error(errorMessage)
        }
        every {
            upsDapCarrierAccountService.createCarrierAccount(any(), any(), any(), any())
        } answers {
            error(errorMessage)
        }
    }

    private fun buildInput(
        parcelCount: Int,
        toAddress: Address = USA_ADDRESS_NEW_YORK,
    ): CarrierRatesGraph.Input {
        val fromAddress = USA_ADDRESS.copy(token = fromAddressToken.id)
        return CarrierRatesGraph.Input(
            validatedAddresses = ValidatedAddresses(
                fromAddress = ExpandedAddress(
                    address = fromAddress,
                    company = "test",
                    email = null,
                    phoneNumber = null,
                ),
                toAddress = ExpandedAddress(
                    address = toAddress,
                    company = "test",
                    email = null,
                    phoneNumber = null,
                ),
            ),
            customsItemData = listOf(),
            parcels = List(parcelCount) { Parcel() },
            brandCurrency = CurrencyUnit.USD,
            invoiceNumber = null,
            shippingPreferences = ShippingPreferences(),
            containsAlcohol = false,
            brandToken = brandToken,
            brandContactEmail = null,
            brandContactName = null,
            orderContext = mockk(relaxed = true),
            dutiesTaxesAndFeesBilledToFaire = false,
            enableUpsDap = true,
        )
    }
}
