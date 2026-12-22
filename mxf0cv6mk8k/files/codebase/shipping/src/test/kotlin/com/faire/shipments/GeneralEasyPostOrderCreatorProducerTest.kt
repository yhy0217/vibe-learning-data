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
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.ENABLE_UPS_DAP_USA_TO_INTERNATIONAL_260609
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.addresses.data.ValidatedAddresses
import com.faire.shipments.producers.CarrierRatesGraph
import com.faire.shipments.producers.GeneralEasyPostOrderCreatorProducer
import com.faire.shipments.purchase.ShippingPreferences
import com.faire.shipments.service.ShippingRateService
import com.faire.shipments.ship_with_faire.ShipWithFaireService
import com.faire.shipments.shipping_rates.data.ShippingRateResultData
import com.faire.shipments.ups_dap.CoreShipmentSetting.ENABLE_UPS_FALLBACK_FROM_UPS_DAP_FOR_BLACKLISTED_ADDRESSES_260512
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class GeneralEasyPostOrderCreatorProducerTest {
    private val shippingRateService: ShippingRateService = mockk()
    private val shipWithFaireService: ShipWithFaireService = mockk()
    private val settings: Settings = mockk()

    private val producer = GeneralEasyPostOrderCreatorProducer(
        shippingRateService = shippingRateService,
        shipWithFaireService = shipWithFaireService,
        settings = settings,
    )

    private val brandToken = Token.generate<BRAND>()
    private val fromAddressToken = Token.generate<ADDRESS>()

    private val upsAccount = ShipWithFaireCarrierAccount(
        carrier = ShipmentCarrier.UPS.easyPostName,
        allowedFromCountries = listOf(ISO3166Alpha3.USA),
        description = "UPS USA",
    )
    private val upsSurepostAccount = ShipWithFaireCarrierAccount(
        carrier = ShipmentCarrier.UPS_SUREPOST.easyPostName,
        allowedFromCountries = listOf(ISO3166Alpha3.USA),
        description = "UPS_SUREPOST USA",
    )
    private val fedexAccount = ShipWithFaireCarrierAccount(
        carrier = ShipmentCarrier.FEDEX.easyPostName,
        allowedFromCountries = listOf(ISO3166Alpha3.USA),
        description = "FedEx USA",
    )

    @BeforeEach
    fun setUp() {
        every { settings.get(brandToken, ENABLE_UPS_DAP_USA_TO_INTERNATIONAL_260609) } returns false
    }

    @Test
    fun `single-parcel USA-USA with setting on still filters out UPS and UPS_SUREPOST`() {
        every { settings.get(ENABLE_UPS_FALLBACK_FROM_UPS_DAP_FOR_BLACKLISTED_ADDRESSES_260512) } returns false
        val capturedCarriers = stubGetShippingRates()
        every {
            shipWithFaireService.getApplicableCarrierAccounts(
                apiVendor = any(),
                fromAddressToken = any(),
                fromCountry = any(),
                toCountry = any(),
                parcels = any(),
                isInternal = any(),
            )
        } returns listOf(upsAccount, upsSurepostAccount, fedexAccount)

        producer.produces(buildInput(parcelCount = 1))

        assertThat(capturedCarriers).hasSize(1)
        assertThat(capturedCarriers.single()!!).containsExactly(fedexAccount)
    }

    @Test
    fun `single-parcel USA-USA with delayed filtering on keeps UPS and UPS_SUREPOST`() {
        every { settings.get(ENABLE_UPS_FALLBACK_FROM_UPS_DAP_FOR_BLACKLISTED_ADDRESSES_260512) } returns true
        val capturedCarriers = stubGetShippingRates()
        every {
            shipWithFaireService.getApplicableCarrierAccounts(
                apiVendor = any(),
                fromAddressToken = any(),
                fromCountry = any(),
                toCountry = any(),
                parcels = any(),
                isInternal = any(),
            )
        } returns listOf(upsAccount, upsSurepostAccount, fedexAccount)

        producer.produces(buildInput(parcelCount = 1))

        assertThat(capturedCarriers).hasSize(1)
        assertThat(capturedCarriers.single()!!)
            .containsExactlyInAnyOrder(upsAccount, upsSurepostAccount, fedexAccount)
    }

    @Test
    fun `single-parcel USA-international with international UPS DAP disabled keeps UPS and UPS_SUREPOST`() {
        every { settings.get(ENABLE_UPS_FALLBACK_FROM_UPS_DAP_FOR_BLACKLISTED_ADDRESSES_260512) } returns false
        val capturedCarriers = stubGetShippingRates()
        every {
            shipWithFaireService.getApplicableCarrierAccounts(
                apiVendor = any(),
                fromAddressToken = any(),
                fromCountry = any(),
                toCountry = any(),
                parcels = any(),
                isInternal = any(),
            )
        } returns listOf(upsAccount, upsSurepostAccount, fedexAccount)

        producer.produces(buildInput(parcelCount = 1, toAddress = CANADA_ADDRESS))

        assertThat(capturedCarriers).hasSize(1)
        assertThat(capturedCarriers.single()!!)
            .containsExactlyInAnyOrder(upsAccount, upsSurepostAccount, fedexAccount)
    }

    @Test
    fun `single-parcel USA-international with international UPS DAP enabled filters out UPS and UPS_SUREPOST`() {
        every { settings.get(brandToken, ENABLE_UPS_DAP_USA_TO_INTERNATIONAL_260609) } returns true
        every { settings.get(ENABLE_UPS_FALLBACK_FROM_UPS_DAP_FOR_BLACKLISTED_ADDRESSES_260512) } returns false
        val capturedCarriers = stubGetShippingRates()
        every {
            shipWithFaireService.getApplicableCarrierAccounts(
                apiVendor = any(),
                fromAddressToken = any(),
                fromCountry = any(),
                toCountry = any(),
                parcels = any(),
                isInternal = any(),
            )
        } returns listOf(upsAccount, upsSurepostAccount, fedexAccount)

        producer.produces(buildInput(parcelCount = 1, toAddress = CANADA_ADDRESS))

        assertThat(capturedCarriers).hasSize(1)
        assertThat(capturedCarriers.single()!!).containsExactly(fedexAccount)
    }

    @Test
    fun `multi-parcel USA-USA filters out UPS and UPS_SUREPOST`() {
        every { settings.get(ENABLE_UPS_FALLBACK_FROM_UPS_DAP_FOR_BLACKLISTED_ADDRESSES_260512) } returns false
        val capturedCarriers = stubGetShippingRates()
        every {
            shipWithFaireService.getApplicableCarrierAccounts(
                apiVendor = any(),
                fromAddressToken = any(),
                fromCountry = any(),
                toCountry = any(),
                parcels = any(),
                isInternal = any(),
            )
        } returns listOf(upsAccount, upsSurepostAccount, fedexAccount)

        producer.produces(buildInput(parcelCount = 2))

        assertThat(capturedCarriers).hasSize(1)
        assertThat(capturedCarriers.single()!!).containsExactly(fedexAccount)
    }

    private fun stubGetShippingRates(): MutableList<List<ShipWithFaireCarrierAccount>?> {
        val capturedCarriers = mutableListOf<List<ShipWithFaireCarrierAccount>?>()
        every {
            shippingRateService.getShippingRates(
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
                userType = EasyPostUserType.PARENT_USER,
            )
        } returns ShippingRateResultData(listOf(), listOf())
        return capturedCarriers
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
