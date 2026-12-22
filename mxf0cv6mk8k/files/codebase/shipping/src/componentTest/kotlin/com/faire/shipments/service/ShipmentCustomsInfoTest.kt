package com.faire.shipments.service

import com.faire.address.AddressFixtures.CANARY_ISLANDS_ADDRESS
import com.faire.address.AddressFixtures.FRANCE_ADDRESS
import com.faire.address.AddressFixtures.NETHERLANDS_ADDRESS
import com.faire.address.AddressFixtures.SPAIN_ADDRESS
import com.faire.address.AddressFixtures.UK_ADDRESS
import com.faire.address.AddressFixtures.UK_ADDRESS_NORTH_IRELAND
import com.faire.address.AddressFixtures.USA_ADDRESS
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
import com.faire.proto.data.Address
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShippingApiVendor.EASYPOST
import com.faire.proto.easypost.EasyPostUserType.PARENT_USER
import com.faire.proto.iso3166.ISO3166Alpha3.ESP
import com.faire.proto.iso3166.ISO3166Alpha3.FRA
import com.faire.proto.iso3166.ISO3166Alpha3.GBR
import com.faire.proto.iso3166.ISO3166Alpha3.NLD
import com.faire.proto.iso3166.ISO3166Alpha3.USA
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.ShipWithFaireCarrierAccount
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
import com.faire.test.DisableInjectorCache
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
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = false)
@DisableInjectorCache
internal class ShipmentCustomsInfoTest {

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeEnvModule)
            install(DefaultSettingsModule())
            install(FakeEasyPostModule)
            install(TestClockModule())
            install(NoopStringTranslatorModule)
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
            value = listOf(FRA, NLD, ESP, GBR, USA),
        )
    }

    @Test
    fun `intra-EU shipments create EasyPostCustomsInfo with empty customs_items when customsItemData is empty`() {
        getShippingRates(
            fromAddress = expanded(FRANCE_ADDRESS),
            toAddress = expanded(SPAIN_ADDRESS, eori = "ES123456789"),
            customsItemData = listOf(),
            brandCurrency = CurrencyUnit.EUR,
            contentDescription = "Merchandise",
        )

        with(easyPostServiceApi.lastCreateOrderRequest!!.order!!.shipments.single().customs_info!!) {
            assertThat(customs_items).isEmpty()
            assertThat(contents_explanation).isEqualTo("Merchandise")
        }
    }

    @Test
    fun `intra-EU shipments with a FedEx account get a placeholder customs item when customsItemData is empty`() {
        getShippingRates(
            fromAddress = expanded(FRANCE_ADDRESS),
            toAddress = expanded(SPAIN_ADDRESS),
            customsItemData = listOf(),
            brandCurrency = CurrencyUnit.EUR,
            carriers = listOf(fedExAccount),
        )

        with(easyPostServiceApi.lastCreateOrderRequest!!.order!!.shipments.single().customs_info!!.customs_items.single()) {
            assertThat(hs_tariff_number).isNull()
            assertThat(origin_country).isEqualTo("FR")
            assertThat(quantity).isEqualTo(1f)
            assertThat(weight).isEqualTo(1f)
            assertThat(currency).isEqualTo("EUR")
        }
    }

    @Test
    fun `intra-EU shipments with a FedEx account map customsItemData without requiring a tariff code`() {
        getShippingRates(
            fromAddress = expanded(NETHERLANDS_ADDRESS),
            toAddress = expanded(FRANCE_ADDRESS),
            customsItemData = listOf(customsItem.copy(hsTariffNumber = null)),
            brandCurrency = CurrencyUnit.EUR,
            carriers = listOf(fedExAccount),
        )

        with(easyPostServiceApi.lastCreateOrderRequest!!.order!!.shipments.single().customs_info!!.customs_items.single()) {
            assertThat(description).isEqualTo("Product")
            assertThat(hs_tariff_number).isNull()
            assertThat(origin_country).isEqualTo("NL")
        }
    }

    @Test
    fun `intra-EU shipments with a FedEx account keep the customs items on the first parcel only`() {
        getShippingRates(
            fromAddress = expanded(NETHERLANDS_ADDRESS),
            toAddress = expanded(FRANCE_ADDRESS),
            customsItemData = listOf(customsItem),
            brandCurrency = CurrencyUnit.EUR,
            carriers = listOf(fedExAccount),
            parcels = listOf(regularParcel, regularParcel),
        )

        val shipments = easyPostServiceApi.lastCreateOrderRequest!!.order!!.shipments
        assertThat(shipments[0].customs_info!!.customs_items).hasSize(1)
        assertThat(shipments[1].customs_info!!.customs_items).isEmpty()
    }

    @Test
    fun `intra-EU shipments with a FedEx account keep customs items within the first parcel weight`() {
        getShippingRates(
            fromAddress = expanded(NETHERLANDS_ADDRESS),
            toAddress = expanded(FRANCE_ADDRESS),
            customsItemData = listOf(customsItem.copy(weight = Weight(weightValue = 100.0, weightUnit = MassUnit.POUNDS))),
            brandCurrency = CurrencyUnit.EUR,
            carriers = listOf(fedExAccount),
        )

        val customsItemWeight = easyPostServiceApi.lastCreateOrderRequest!!.order!!.shipments.single()
            .customs_info!!.customs_items.single().weight!!
        assertThat(customsItemWeight).isLessThanOrEqualTo(50f * 16f)
    }

    @Test
    fun `intra-EU shipments without a FedEx account keep empty customs_items even when customsItemData is set`() {
        getShippingRates(
            fromAddress = expanded(NETHERLANDS_ADDRESS),
            toAddress = expanded(FRANCE_ADDRESS),
            customsItemData = listOf(customsItem),
            brandCurrency = CurrencyUnit.EUR,
            carriers = listOf(upsAccount),
        )

        assertThat(easyPostServiceApi.lastCreateOrderRequest!!.order!!.shipments.single().customs_info!!.customs_items)
            .isEmpty()
    }

    @Test
    fun `non-intra-EU shipments with a FedEx account do not create EasyPostCustomsInfo when customsItemData is empty`() {
        getShippingRates(
            fromAddress = expanded(NETHERLANDS_ADDRESS),
            toAddress = expanded(USA_ADDRESS),
            customsItemData = listOf(),
            brandCurrency = CurrencyUnit.EUR,
            carriers = listOf(fedExAccount),
        )

        assertThat(easyPostServiceApi.lastCreateOrderRequest!!.order!!.shipments.single().customs_info).isNull()
    }

    @Test
    fun `non-intra-EU shipments do not create EasyPostCustomsInfo when customsItemData is empty`() {
        getShippingRates(
            fromAddress = expanded(NETHERLANDS_ADDRESS),
            toAddress = expanded(USA_ADDRESS),
            customsItemData = listOf(),
            brandCurrency = CurrencyUnit.EUR,
        )

        assertThat(easyPostServiceApi.lastCreateOrderRequest!!.order!!.shipments.single().customs_info).isNull()
    }

    @Test
    fun `Canary Islands to EU shipments create empty-items EasyPostCustomsInfo when customsItemData is empty`() {
        getShippingRates(
            fromAddress = expanded(CANARY_ISLANDS_ADDRESS),
            toAddress = expanded(FRANCE_ADDRESS),
            customsItemData = listOf(),
            brandCurrency = CurrencyUnit.EUR,
            contentDescription = "Merchandise",
        )

        with(easyPostServiceApi.lastCreateOrderRequest!!.order!!.shipments.single().customs_info!!) {
            assertThat(customs_items).isEmpty()
            assertThat(contents_explanation).isEqualTo("Merchandise")
        }
    }

    @Test
    fun `Canary Islands to EU shipments map customsItemData onto EasyPostCustomsInfo`() {
        getShippingRates(
            fromAddress = expanded(CANARY_ISLANDS_ADDRESS),
            toAddress = expanded(FRANCE_ADDRESS),
            customsItemData = listOf(customsItem.copy(originCountry = ESP)),
            brandCurrency = CurrencyUnit.EUR,
        )

        with(easyPostServiceApi.lastCreateOrderRequest!!.order!!.shipments.single().customs_info!!.customs_items.single()) {
            assertThat(hs_tariff_number).isEqualTo("123456")
            assertThat(origin_country).isEqualTo("ES")
        }
    }

    @Test
    fun `Northern Ireland corridor shipments do not create EasyPostCustomsInfo when customsItemData is empty`() {
        getShippingRates(
            fromAddress = expanded(UK_ADDRESS_NORTH_IRELAND),
            toAddress = expanded(UK_ADDRESS),
            customsItemData = listOf(),
            brandCurrency = CurrencyUnit.GBP,
        )

        assertThat(easyPostServiceApi.lastCreateOrderRequest!!.order!!.shipments.single().customs_info).isNull()
    }

    @Test
    fun `Northern Ireland corridor shipments map customsItemData onto EasyPostCustomsInfo`() {
        getShippingRates(
            fromAddress = expanded(UK_ADDRESS_NORTH_IRELAND),
            toAddress = expanded(UK_ADDRESS),
            customsItemData = listOf(customsItem.copy(originCountry = GBR)),
            brandCurrency = CurrencyUnit.GBP,
        )

        with(easyPostServiceApi.lastCreateOrderRequest!!.order!!.shipments.single().customs_info!!.customs_items.single()) {
            assertThat(hs_tariff_number).isEqualTo("123456")
            assertThat(origin_country).isEqualTo("GB")
        }
    }

    @Test
    fun `shipments with customsItemData map tariff weight and origin onto EasyPostCustomsInfo`() {
        getShippingRates(
            fromAddress = expanded(NETHERLANDS_ADDRESS),
            toAddress = expanded(USA_ADDRESS),
            customsItemData = listOf(customsItem),
            brandCurrency = CurrencyUnit.EUR,
        )

        with(easyPostServiceApi.lastCreateOrderRequest!!.order!!.shipments.single().customs_info!!.customs_items.single()) {
            assertThat(hs_tariff_number).isEqualTo("123456")
            assertThat(weight).isNotNull()
            assertThat(origin_country).isEqualTo("NL")
        }
    }

    private fun getShippingRates(
        fromAddress: ExpandedAddress,
        toAddress: ExpandedAddress,
        customsItemData: List<CustomsItemData>,
        brandCurrency: CurrencyUnit,
        contentDescription: String? = null,
        carriers: List<ShipWithFaireCarrierAccount>? = null,
        parcels: List<Parcel> = listOf(regularParcel),
    ): ShippingRateResultData =
        shippingRateService.getShippingRates(
            validatedAddresses = ValidatedAddresses(fromAddress = fromAddress, toAddress = toAddress),
            customsItemData = customsItemData,
            parcels = parcels,
            brandCurrency = brandCurrency,
            invoiceNumber = "12345",
            isReturn = false,
            shippingPreferences = ShippingPreferences(),
            containsAlcohol = false,
            brandToken = brandToken,
            carriers = carriers,
            dtfsBillingAccount = null,
            orderContext = OrderShippingContext(
                externalReference = "test-ref",
                currency = brandCurrency,
                shipperInformation = ShipmentPurchaserInformation(userIdentifier = brandToken.id),
                receiverInformation = ShipmentReceiverInformation(
                    userIdentifier = "test-receiver",
                    emailAddress = null,
                ),
                contentDescription = contentDescription,
            ),
            userType = PARENT_USER,
        )

    private fun expanded(address: Address, eori: String? = null): ExpandedAddress =
        ExpandedAddress(
            address = address,
            company = "Test",
            email = null,
            phoneNumber = null,
            eori = eori,
        )

    private val regularParcel = Parcel(
        dimension = Dimension(length = 12.0, width = 12.0, height = 12.0, unit = DistanceUnit.INCHES),
        weight = Weight(weightValue = 50.0, weightUnit = MassUnit.POUNDS),
    )

    private val fedExAccount = ShipWithFaireCarrierAccount(
        vendorCarrierAccountId = "ca_fedex_test",
        vendor = EASYPOST,
        carrier = "FEDEX",
    )

    private val upsAccount = ShipWithFaireCarrierAccount(
        vendorCarrierAccountId = "ca_ups_test",
        vendor = EASYPOST,
        carrier = "UPS",
    )

    private val customsItem = CustomsItemData(
        description = "Product",
        quantity = 1L,
        value = FaireMoney(amountCents = 10_00L, currency = "EUR"),
        weight = Weight(weightValue = 2.0, weightUnit = MassUnit.POUNDS),
        hsTariffNumber = "123456",
        itemIdentifier = "1",
        originCountry = NLD,
    )
}
