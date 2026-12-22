package com.faire.shipments.service

import com.faire.address.AddressFixtures.UK_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.env.FakeEnvModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClockModule
import com.faire.localization.NoopStringTranslatorModule
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.easypost.EasyPostCarrierAccount
import com.faire.proto.easypost.EasyPostUserType.PARENT_USER
import com.faire.proto.iso3166.ISO3166Alpha3.GBR
import com.faire.proto.iso3166.ISO3166Alpha3.USA
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.ShipWithFaireCarrierAccount
import com.faire.settings.DefaultSettingsModule
import com.faire.settings.EasyPostSetting
import com.faire.settings.SettingsMutator
import com.faire.settings.ShipWithFaireSetting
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
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

// Drives the SWF rate path (EasyPostShippingService.getShippingRates -> RealEasyPostShippingClient.createOrder)
// to assert which carrier-account IDs reach EasyPost based on SWF carrier-account / EasyPost fallback config.
@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = false)
internal class ShipWithFaireCarrierAccountTest {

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
            value = listOf(USA, GBR),
        )
        // The component-test settings fake resolves only the default bucket (it does not perform
        // country-segment selection), and the origin in every case here is GBR, so we configure the
        // GBR-origin EasyPost carrier accounts as the default value.
        settingsMutator.writeConfiguration(EasyPostSetting.EASYPOST_CARRIER_ACCOUNTS_V2) {
            segments {
                default {
                    directValue = listOf(
                        EasyPostCarrierAccount(id = "ca_9a00b66917f94113818ee095664d8775"),
                        EasyPostCarrierAccount(id = "ca_fd557e1bcafb4dcaafc7bc6e6f3ad33c"),
                    )
                }
            }
        }
    }

    @Test
    fun `SHIP_WITH_FAIRE_CARRIER_ACCOUNTS will override EASYPOST_CARRIER_ACCOUNTS_V2 if non-empty`() {
        settingsMutator.writeSingleValue(
            ShipWithFaireSetting.SHIP_WITH_FAIRE_CARRIER_ACCOUNTS,
            listOf(
                ShipWithFaireCarrierAccount(
                    vendor = ShippingApiVendor.EASYPOST,
                    vendorCarrierAccountId = "easypost_ups_account_id",
                    carrier = "UPS",
                    supportsDomesticShipments = true,
                    supportsCrossBorderShipments = true,
                    allowedFromCountries = listOf(GBR),
                ),
                ShipWithFaireCarrierAccount(
                    vendor = ShippingApiVendor.EASYPOST,
                    vendorCarrierAccountId = "easypost_fedex_account_id",
                    carrier = "FEDEX",
                    supportsDomesticShipments = false,
                    supportsCrossBorderShipments = true,
                    allowedFromCountries = listOf(GBR),
                ),
            ),
        )

        getShippingRates(parcels = listOf(regularParcel))

        val requestCarrierAccounts = easyPostServiceApi.lastCreateOrderRequest?.order?.carrierAccounts
        assertThat(requestCarrierAccounts).isNotNull()
        assertThat(requestCarrierAccounts!!.map { it.id })
            .containsExactlyInAnyOrder("easypost_ups_account_id", "easypost_fedex_account_id")
    }

    @Test
    fun `EASYPOST_CARRIER_ACCOUNTS_V2 will be used if SHIP_WITH_FAIRE_CARRIER_ACCOUNTS is empty`() {
        settingsMutator.writeSingleValue(
            ShipWithFaireSetting.SHIP_WITH_FAIRE_CARRIER_ACCOUNTS,
            listOf(),
        )

        getShippingRates(parcels = listOf(regularParcel))

        val requestCarrierAccounts = easyPostServiceApi.lastCreateOrderRequest?.order?.carrierAccounts
        assertThat(requestCarrierAccounts).isNotNull()
        assertThat(requestCarrierAccounts!!.map { it.id })
            .containsExactlyInAnyOrder("ca_9a00b66917f94113818ee095664d8775", "ca_fd557e1bcafb4dcaafc7bc6e6f3ad33c")
    }

    @Test
    fun `If getting shipping rates for a predefined package, should only get rates from the corresponding carrier`() {
        settingsMutator.writeSingleValue(
            ShipWithFaireSetting.SHIP_WITH_FAIRE_CARRIER_ACCOUNTS,
            listOf(
                ShipWithFaireCarrierAccount(
                    vendor = ShippingApiVendor.EASYPOST,
                    vendorCarrierAccountId = "easypost_dhl_account_id",
                    carrier = "DHL",
                    supportsDomesticShipments = true,
                    supportsCrossBorderShipments = true,
                    allowedFromCountries = listOf(GBR),
                    availableServices = listOf("DHL_Express"),
                    signatureVerificationCost = moneyOf(500L, CurrencyUnit.USD),
                    presetParcels = listOf("DhlSmallBox"),
                ),
                ShipWithFaireCarrierAccount(
                    vendor = ShippingApiVendor.EASYPOST,
                    vendorCarrierAccountId = "easypost_fedex_account_id",
                    carrier = "FEDEX",
                    supportsDomesticShipments = true,
                    supportsCrossBorderShipments = true,
                    allowedFromCountries = listOf(GBR),
                    availableServices = listOf("Fedex_NextDay"),
                    signatureVerificationCost = moneyOf(500L, CurrencyUnit.USD),
                    presetParcels = listOf(),
                ),
                ShipWithFaireCarrierAccount(
                    vendor = ShippingApiVendor.EASYPOST,
                    vendorCarrierAccountId = "easypost_ups_account_id",
                    carrier = "UPS",
                    supportsDomesticShipments = true,
                    supportsCrossBorderShipments = true,
                    allowedFromCountries = listOf(GBR),
                    availableServices = listOf("UPS_Quick_Ship"),
                    signatureVerificationCost = moneyOf(500L, CurrencyUnit.USD),
                    presetParcels = listOf(),
                ),
            ),
        )

        getShippingRates(
            parcels = listOf(
                Parcel(
                    predefinedPackageId = "DhlSmallBox",
                    weight = Weight(weightValue = 10.0, weightUnit = MassUnit.POUNDS),
                ),
            ),
        )

        with(easyPostServiceApi.lastCreateOrderRequest!!) {
            assertThat(order!!.carrierAccounts).hasSize(1)
            assertThat(order!!.carrierAccounts.first().id).isEqualTo("easypost_dhl_account_id")
        }

        getShippingRates(
            parcels = listOf(
                Parcel(
                    weight = Weight(weightValue = 10.0, weightUnit = MassUnit.POUNDS),
                    dimension = Dimension(
                        length = 4.3,
                        width = 8.75,
                        height = 11.3,
                        unit = DistanceUnit.INCHES,
                    ),
                ),
            ),
        )

        with(easyPostServiceApi.lastCreateOrderRequest!!) {
            assertThat(order!!.carrierAccounts).hasSize(3)
        }
    }

    private fun getShippingRates(parcels: List<Parcel>): ShippingRateResultData =
        shippingRateService.getShippingRates(
            validatedAddresses = ValidatedAddresses(fromAddress = ukBrandAddress(), toAddress = usaRetailerAddress()),
            customsItemData = listOf(customsItem),
            parcels = parcels,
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

    private fun ukBrandAddress(): ExpandedAddress =
        ExpandedAddress(
            address = UK_ADDRESS,
            company = "Test",
            email = null,
            phoneNumber = null,
        )

    private fun usaRetailerAddress(): ExpandedAddress =
        ExpandedAddress(
            address = USA_ADDRESS,
            company = "Test",
            email = null,
            phoneNumber = null,
        )

    private val regularParcel = Parcel(
        dimension = Dimension(length = 12.0, width = 12.0, height = 12.0, unit = DistanceUnit.INCHES),
        weight = Weight(weightValue = 50.0, weightUnit = MassUnit.POUNDS),
    )

    private val customsItem = CustomsItemData(
        description = "Carrier Account Test Product",
        quantity = 3L,
        value = FaireMoney(amountCents = 10_00L, currency = "USD"),
        weight = Weight(weightValue = 2.0, weightUnit = MassUnit.POUNDS),
        hsTariffNumber = "123456",
        itemIdentifier = "1",
        originCountry = GBR,
    )
}
