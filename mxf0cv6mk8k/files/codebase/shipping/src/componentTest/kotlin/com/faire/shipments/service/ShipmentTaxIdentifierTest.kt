package com.faire.shipments.service

import com.faire.address.AddressFixtures.AUSTRALIA_ADDRESS
import com.faire.address.AddressFixtures.GERMANY_ADDRESS
import com.faire.address.AddressFixtures.SWITZERLAND_ADDRESS
import com.faire.address.AddressFixtures.UK_ADDRESS
import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.env.FakeEnvModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClockModule
import com.faire.localization.NoopStringTranslatorModule
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import com.faire.proto.easypost.EasyPostTaxIdentifier.Entity.RECEIVER
import com.faire.proto.easypost.EasyPostTaxIdentifier.Entity.SENDER
import com.faire.proto.easypost.EasyPostTaxIdentifier.TaxIdType.EORI
import com.faire.proto.easypost.EasyPostTaxIdentifier.TaxIdType.GST
import com.faire.proto.easypost.EasyPostTaxIdentifier.TaxIdType.VAT
import com.faire.proto.easypost.EasyPostUserType.PARENT_USER
import com.faire.proto.iso3166.ISO3166Alpha3.AUS
import com.faire.proto.iso3166.ISO3166Alpha3.DEU
import com.faire.proto.iso3166.ISO3166Alpha3.GBR
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.Parcel
import com.faire.settings.DefaultSettingsModule
import com.faire.settings.SettingsMutator
import com.faire.settings.ShipWithFaireSetting.SHIP_WITH_FAIRE_ENABLED_FROM_COUNTRIES
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.addresses.data.ValidatedAddresses
import com.faire.shipments.cost.ShippingCostExplainerModule
import com.faire.shipments.purchase.OrderShippingContext
import com.faire.shipments.purchase.ShipmentPurchaserInformation
import com.faire.shipments.purchase.ShipmentReceiverInformation
import com.faire.shipments.purchase.ShippingPreferences
import com.faire.shipments.ship_with_faire.RealShipWithFaireService
import com.faire.shipments.ship_with_faire.ShipWithFaireService
import com.faire.shipments.shipping_rates.data.CustomsItemData
import com.faire.shipments.shipping_rates.data.ShippingRateResultData
import com.faire.shipping.ups_dap.service.UpsDapCarrierAccountService
import com.faire.vendor.easypost.DbEasyPostEndShipper
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import com.faire.vendor.easypost.api.EasyPostShippingClient
import com.faire.vendor.easypost.modules.FakeEasyPostModule
import com.faire.vendor.easypost.shipment_tracking.RealEasyPostShippingClient
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.SoftAssertions
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * This test class covers VAT, EORI, and GST tax identifier scenarios for both
 * brand (sender) and retailer (receiver) parties in international shipments.
 */
@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = false)
internal class ShipmentTaxIdentifierTest {

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeEnvModule)
            install(DefaultSettingsModule())
            install(FakeEasyPostModule)
            install(TestClockModule())
            install(NoopStringTranslatorModule)
            // Provides ActionScoped<ShippingCostExplainer>. Origins are non-US so the cost explainer
            // is never entered into an action scope and getIfInScope() returns null in the SUT.
            install(ShippingCostExplainerModule)
            bind<Transactor>().toInstance(FakeTransactor)
            bind<Transactor>().annotatedWith(CrdbDefaultCustom::class.java).to<Transactor>()
            bind<WireAdapter>().to<UncachedWireAdapter>()
            bind<ShipWithFaireService>().to<RealShipWithFaireService>()
            bind<EasyPostShippingClient>().to<RealEasyPostShippingClient>()
            bind<UpsDapCarrierAccountService>().toInstance(mockk(relaxed = true))
            bind<DbEasyPostEndShipper.Factory>().toInstance(mockk(relaxed = true))
            bind<ShippingRateService>().to<EasyPostShippingService>()
            bind<TransliterationService>().to<RealTransliterationService>()
        }
    }

    @Inject
    private lateinit var shippingRateService: ShippingRateService

    @Inject
    private lateinit var easyPostServiceApi: FakeEasyPostServiceApi

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val brandToken = Token.generate<BRAND>()

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(
            setting = SHIP_WITH_FAIRE_ENABLED_FROM_COUNTRIES,
            value = listOf(GBR, DEU, AUS),
        )
    }

    @Test
    fun `EasyPost request contains VAT tax identifier when shipping to retailer with VAT`() {
        getShippingRates(
            fromAddress = ukBrandAddress(),
            toAddress = germanyRetailerAddress(vat = "345345345"),
        )

        val easyPostCreateOrderRequest = easyPostServiceApi.lastCreateOrderRequest!!

        with(easyPostCreateOrderRequest.order!!.shipments.single().tax_identifiers.single()) {
            assertThat(entity).isEqualTo(RECEIVER)
            assertThat(tax_id).isEqualTo("345345345")
            assertThat(tax_id_type).isEqualTo(VAT)
            assertThat(Country.fromIsoCode(issuing_country).toString()).isEqualTo("DEU")
        }

        assertThat(easyPostCreateOrderRequest.order!!.toAddress!!.federal_tax_id).isNotNull()
        assertThat(easyPostCreateOrderRequest.order!!.toAddress!!.federal_tax_id).isEqualTo("345345345")
    }

    @Test
    fun `EasyPost request sends Swiss UID without MWST suffix when shipping to Swiss retailer`() {
        getShippingRates(
            fromAddress = ukBrandAddress(),
            toAddress = switzerlandRetailerAddress(vat = "CHE419095453MWST"),
        )

        val order = easyPostServiceApi.lastCreateOrderRequest!!.order!!
        val receiverVat = order.shipments.single().tax_identifiers.single { it.entity == RECEIVER }.tax_id
        val federalTaxId = order.toAddress!!.federal_tax_id

        SoftAssertions.assertSoftly { softly ->
            softly.assertThat(receiverVat).describedAs("RECEIVER tax_identifiers tax_id").isEqualTo("CHE419095453")
            softly.assertThat(federalTaxId).describedAs("to_address federal_tax_id").isEqualTo("CHE419095453")
        }
    }

    @Test
    fun `EasyPost request contains EORI tax identifier when shipping to retailer with EORI`() {
        getShippingRates(
            fromAddress = ukBrandAddress(),
            toAddress = germanyRetailerAddress(eori = "DE456456456"),
        )

        val taxIdentifier = easyPostServiceApi.lastCreateOrderRequest!!.order!!.shipments.single().tax_identifiers
            .single()

        with(taxIdentifier) {
            assertThat(entity).isEqualTo(RECEIVER)
            assertThat(tax_id).isEqualTo("DE456456456")
            assertThat(tax_id_type).isEqualTo(EORI)
            assertThat(Country.fromIsoCode(issuing_country).toString()).isEqualTo("DEU")
        }
    }

    @Test
    fun `EasyPost request contains both VAT and EORI tax identifier when shipping to retailer with VAT and EORI`() {
        getShippingRates(
            fromAddress = ukBrandAddress(),
            toAddress = germanyRetailerAddress(vat = "345345345", eori = "DE456456456"),
        )

        val vatTaxIdentifier = easyPostServiceApi.lastCreateOrderRequest!!.order?.shipments?.single()?.tax_identifiers
            ?.single { it.tax_id_type == VAT }!!

        val eoriTaxIdentifier = easyPostServiceApi.lastCreateOrderRequest!!.order?.shipments?.single()?.tax_identifiers
            ?.single { it.tax_id_type == EORI }!!

        with(vatTaxIdentifier) {
            assertThat(entity).isEqualTo(RECEIVER)
            assertThat(tax_id).isEqualTo("345345345")
            assertThat(tax_id_type).isEqualTo(VAT)
            assertThat(Country.fromIsoCode(issuing_country).toString()).isEqualTo("DEU")
        }

        with(eoriTaxIdentifier) {
            assertThat(entity).isEqualTo(RECEIVER)
            assertThat(tax_id).isEqualTo("DE456456456")
            assertThat(tax_id_type).isEqualTo(EORI)
            assertThat(Country.fromIsoCode(issuing_country).toString()).isEqualTo("DEU")
        }
    }

    @Test
    fun `EasyPost request contains GST tax identifier when AUS brands or AUS retailers are tax registered`() {
        getShippingRates(
            fromAddress = australiaAddress(gst = "22334455667"),
            toAddress = australiaAddress(gst = "11223344556"),
        )

        val brandGstIdentifier = easyPostServiceApi.lastCreateOrderRequest!!.order?.shipments?.single()?.tax_identifiers
            ?.singleOrNull { it.entity == SENDER }!!

        val retailerGstIdentifier = easyPostServiceApi.lastCreateOrderRequest!!.order?.shipments?.single()?.tax_identifiers
            ?.singleOrNull { it.entity == RECEIVER }!!

        with(brandGstIdentifier) {
            assertThat(tax_id).isEqualTo("22334455667")
            assertThat(tax_id_type).isEqualTo(GST)
            assertThat(issuing_country).isEqualTo("AU")
        }

        with(retailerGstIdentifier) {
            assertThat(entity).isEqualTo(RECEIVER)
            assertThat(tax_id).isEqualTo("11223344556")
            assertThat(tax_id_type).isEqualTo(GST)
            assertThat(issuing_country).isEqualTo("AU")
        }
    }

    @Test
    fun `EasyPost request does not contain GST tax identifier when AUS brands and retailers are not tax registered`() {
        getShippingRates(
            fromAddress = australiaAddress(gst = null),
            toAddress = australiaAddress(gst = null),
        )

        val brandGstIdentifier = easyPostServiceApi.lastCreateOrderRequest!!.order?.shipments?.single()?.tax_identifiers
            ?.singleOrNull { it.entity == SENDER }

        val retailerGstIdentifier = easyPostServiceApi.lastCreateOrderRequest!!.order?.shipments?.single()?.tax_identifiers
            ?.singleOrNull { it.entity == RECEIVER }

        assertThat(brandGstIdentifier).isNull()
        assertThat(retailerGstIdentifier).isNull()
    }

    @Test
    fun `EasyPost request contains VAT tax identifier when brand shipping has VAT`() {
        getShippingRates(
            fromAddress = ukBrandAddress(vat = "345345345"),
            toAddress = germanyRetailerAddress(),
        )

        with(easyPostServiceApi.lastCreateOrderRequest!!.order!!.shipments.single().tax_identifiers.single()) {
            assertThat(entity).isEqualTo(SENDER)
            assertThat(tax_id).isEqualTo("345345345")
            assertThat(tax_id_type).isEqualTo(VAT)
            assertThat(Country.fromIsoCode(issuing_country).toString()).isEqualTo("GBR")
        }
    }

    @Test
    fun `EasyPost request contains EORI tax identifier when brand shipping has EORI`() {
        getShippingRates(
            fromAddress = ukBrandAddress(eori = "456456456"),
            toAddress = germanyRetailerAddress(),
        )

        with(easyPostServiceApi.lastCreateOrderRequest!!.order!!.shipments.single().tax_identifiers.single()) {
            assertThat(entity).isEqualTo(SENDER)
            assertThat(tax_id).isEqualTo("456456456")
            assertThat(tax_id_type).isEqualTo(EORI)
            assertThat(Country.fromIsoCode(issuing_country).toString()).isEqualTo("GBR")
        }
    }

    @Test
    fun `EasyPost request contains both VAT and EORI tax identifier when brand shipping has VAT and EORI`() {
        getShippingRates(
            fromAddress = ukBrandAddress(vat = "345345345", eori = "456456456"),
            toAddress = germanyRetailerAddress(),
        )

        val vatTaxIdentifier = easyPostServiceApi.lastCreateOrderRequest!!.order?.shipments?.single()?.tax_identifiers
            ?.single { it.tax_id_type == VAT }!!

        val eoriTaxIdentifier = easyPostServiceApi.lastCreateOrderRequest!!.order?.shipments?.single()?.tax_identifiers
            ?.single { it.tax_id_type == EORI }!!

        with(vatTaxIdentifier) {
            assertThat(entity).isEqualTo(SENDER)
            assertThat(tax_id).isEqualTo("345345345")
            assertThat(tax_id_type).isEqualTo(VAT)
            assertThat(Country.fromIsoCode(issuing_country).toString()).isEqualTo("GBR")
        }

        with(eoriTaxIdentifier) {
            assertThat(entity).isEqualTo(SENDER)
            assertThat(tax_id).isEqualTo("456456456")
            assertThat(tax_id_type).isEqualTo(EORI)
            assertThat(Country.fromIsoCode(issuing_country).toString()).isEqualTo("GBR")
        }
    }

    @Test
    fun `EasyPost request contains both VAT tax identifiers when brand and retailer have VATs`() {
        getShippingRates(
            fromAddress = ukBrandAddress(vat = "345345345"),
            toAddress = germanyRetailerAddress(vat = "1223456"),
        )

        val brandVatTaxIdentifier = easyPostServiceApi.lastCreateOrderRequest!!.order?.shipments?.single()?.tax_identifiers
            ?.single { it.tax_id_type == VAT && it.entity == SENDER }!!

        val retailerVatTaxIdentifier =
            easyPostServiceApi.lastCreateOrderRequest!!.order?.shipments?.single()?.tax_identifiers
                ?.single { it.tax_id_type == VAT && it.entity == RECEIVER }!!

        with(brandVatTaxIdentifier) {
            assertThat(entity).isEqualTo(SENDER)
            assertThat(tax_id).isEqualTo("345345345")
            assertThat(tax_id_type).isEqualTo(VAT)
            assertThat(Country.fromIsoCode(issuing_country).toString()).isEqualTo("GBR")
        }

        with(retailerVatTaxIdentifier) {
            assertThat(entity).isEqualTo(RECEIVER)
            assertThat(tax_id).isEqualTo("1223456")
            assertThat(tax_id_type).isEqualTo(VAT)
            assertThat(Country.fromIsoCode(issuing_country).toString()).isEqualTo("DEU")
        }
    }

    @Test
    fun `shipment option does not contain EORI print customs if retailer does not have EORI set`() {
        assertTaxIdentifierOptions(carrier = Carrier.FEDEX)
    }

    @Test
    fun `shipment option contains EORI print customs if retailer has EORI set`() {
        val retailerEori = "DE456456456"
        assertTaxIdentifierOptions(
            carrier = Carrier.FEDEX,
            eori = retailerEori,
            expectedValue = "EORI: $retailerEori",
        )
    }

    @Test
    fun `shipment option does not contain EORI restriction comment if retailer does not have EORI set`() {
        assertTaxIdentifierOptions(carrier = Carrier.UPS)
    }

    @Test
    fun `shipment option contains EORI restriction comment if retailer has EORI set`() {
        val retailerEori = "DE456456456"
        assertTaxIdentifierOptions(
            carrier = Carrier.UPS,
            eori = retailerEori,
            expectedValue = "EORI: $retailerEori",
        )
    }

    @Test
    fun `EasyPost request sets UPS consignee type to business`() {
        getShippingRates(
            fromAddress = ukBrandAddress(),
            toAddress = germanyRetailerAddress(),
        )

        val options = easyPostServiceApi.lastCreateOrderRequest!!.order?.shipments?.single()?.options
        assertThat(options?.carrier_options?.ups?.consignee_type).isEqualTo("business")
    }

    private enum class Carrier {
        FEDEX,
        UPS,
    }

    private fun assertTaxIdentifierOptions(
        carrier: Carrier,
        expectedValue: String? = null,
        eori: String? = null,
        vat: String? = null,
    ) {
        getShippingRates(
            fromAddress = ukBrandAddress(),
            toAddress = germanyRetailerAddress(vat = vat, eori = eori),
        )

        val shipment = easyPostServiceApi.lastCreateOrderRequest!!.order?.shipments?.single()
        val actualValue = when (carrier) {
            Carrier.FEDEX -> shipment?.options?.print_custom_1
            Carrier.UPS -> shipment?.customs_info?.restriction_comments
        }
        assertThat(actualValue).isEqualTo(expectedValue)
    }

    private fun ukBrandAddress(vat: String? = null, eori: String? = null): ExpandedAddress =
        ExpandedAddress(
            address = UK_ADDRESS,
            company = "Test",
            email = null,
            phoneNumber = null,
            vat = vat,
            eori = eori,
        )

    private fun germanyRetailerAddress(vat: String? = null, eori: String? = null): ExpandedAddress =
        ExpandedAddress(
            address = GERMANY_ADDRESS,
            company = "Test",
            email = null,
            phoneNumber = null,
            vat = vat,
            eori = eori,
        )

    private fun switzerlandRetailerAddress(vat: String): ExpandedAddress =
        ExpandedAddress(
            address = SWITZERLAND_ADDRESS,
            company = "Test",
            email = null,
            phoneNumber = null,
            vat = vat,
        )

    private fun australiaAddress(gst: String?): ExpandedAddress =
        ExpandedAddress(
            address = AUSTRALIA_ADDRESS,
            company = "Test",
            email = null,
            phoneNumber = null,
            gst = gst,
        )

    private fun getShippingRates(
        fromAddress: ExpandedAddress,
        toAddress: ExpandedAddress,
    ): ShippingRateResultData =
        shippingRateService.getShippingRates(
            validatedAddresses = ValidatedAddresses(fromAddress = fromAddress, toAddress = toAddress),
            customsItemData = listOf(customsItem),
            parcels = listOf(regularParcel),
            brandCurrency = CurrencyUnit.USD,
            invoiceNumber = null,
            isReturn = false,
            shippingPreferences = ShippingPreferences(),
            containsAlcohol = false,
            brandToken = brandToken,
            carriers = null,
            dtfsBillingAccount = null,
            orderContext = OrderShippingContext(
                externalReference = "test-ref",
                currency = CurrencyUnit.USD,
                shipperInformation = ShipmentPurchaserInformation(userIdentifier = brandToken.id),
                receiverInformation = ShipmentReceiverInformation(userIdentifier = "test-receiver", emailAddress = null),
            ),
            userType = PARENT_USER,
        )

    private val regularParcel = Parcel(
        dimension = Dimension(length = 12.0, width = 12.0, height = 12.0, unit = DistanceUnit.INCHES),
        weight = Weight(weightValue = 50.0, weightUnit = MassUnit.POUNDS),
    )

    private val customsItem = CustomsItemData(
        description = "Tax Identifier Test Product",
        quantity = 3L,
        value = FaireMoney(amountCents = 10_00L, currency = "USD"),
        weight = Weight(weightValue = 2.0, weightUnit = MassUnit.POUNDS),
        hsTariffNumber = "123456",
        itemIdentifier = "1",
        originCountry = GBR,
    )
}
