package com.faire.shipments.service

import com.faire.address.AddressFixtures.CANADA_ADDRESS
import com.faire.address.AddressFixtures.CANARY_ISLANDS_ADDRESS
import com.faire.address.AddressFixtures.UK_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.env.FakeEnvModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.protos.toUnit
import com.faire.proto.data.Address
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.iso3166.ISO3166Alpha3.AUS
import com.faire.proto.iso3166.ISO3166Alpha3.CAN
import com.faire.proto.iso3166.ISO3166Alpha3.DEU
import com.faire.proto.iso3166.ISO3166Alpha3.ESP
import com.faire.proto.iso3166.ISO3166Alpha3.FRA
import com.faire.proto.iso3166.ISO3166Alpha3.GBR
import com.faire.proto.iso3166.ISO3166Alpha3.ITA
import com.faire.proto.iso3166.ISO3166Alpha3.NLD
import com.faire.proto.iso3166.ISO3166Alpha3.USA
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.CarrierInfo
import com.faire.proto.shipping.CarrierService
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.ShipWithFaireCarrierAccount
import com.faire.proto.shipping.api.GetShippingOptionsResponse.ShippingOptionUnavailableReason.NOT_AVAILABLE_FOR_FROM_ADDRESS
import com.faire.settings.DefaultSettingsModule
import com.faire.settings.SettingsMutator
import com.faire.settings.ShipWithFaireSetting
import com.faire.settings.ShipWithFaireSetting.SHIP_WITH_FAIRE_CARRIER_INFOS
import com.faire.settings.ShipWithFaireSetting.SHIP_WITH_FAIRE_ENABLED_FROM_COUNTRIES
import com.faire.shipments.CoreShipmentSetting.ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207
import com.faire.shipments.CoreShipmentSetting.ENABLE_UPS_DAP_USA_TO_INTERNATIONAL_260609
import com.faire.shipments.ship_with_faire.RealShipWithFaireService
import com.faire.shipments.ship_with_faire.ShipWithFaireService
import com.faire.shipments.ups_dap.UpsDapCarrierAccountBlacklistChecker
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

// Drives ShippingOptionsService.getShipWithFaireOption(ShipWithFaireOptionData, parcels, hasRegularUpsRates)
// directly (no DB / fetcher) to assert carrier availability and carrier-info structure.
@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = false)
internal class RealShippingOptionsServiceTest {

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeEnvModule)
            install(DefaultSettingsModule())
            bind<UpsDapCarrierAccountBlacklistChecker>().toInstance(mockk(relaxed = true))
            bind<ShipWithFaireService>().to<RealShipWithFaireService>()
            bind<ShippingOptionsService>().to<RealShippingOptionsService>()
        }
    }

    @Inject
    private lateinit var shippingOptionsService: ShippingOptionsService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val brandToken = Token.generate<BRAND>()

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_ENABLED_FROM_COUNTRIES, listOf(USA, GBR))
        settingsMutator.writeSingleValue(
            ShipWithFaireSetting.SHIP_WITH_FAIRE_CARRIER_ACCOUNTS,
            defaultCarrierAccounts(),
        )
    }

    @Test
    fun `get shipping options with only SOYO`() {
        val option = getShipWithFaireOption(
            shipFromAddress = CANADA_ADDRESS,
            shipFromCountry = CAN,
            shipToAddress = USA_ADDRESS,
            shipToCountry = USA,
        )

        assertThat(option.unavailableReason).isNotNull()
        assertThat(option.unavailableReason).isEqualTo(NOT_AVAILABLE_FOR_FROM_ADDRESS)
        assertThat(option.availableCarriers).isNullOrEmpty()
    }

    @Test
    fun `UK Brand only receives UPS as only Carrier and no preset parcels`() {
        val option = getShipWithFaireOption(
            shipFromAddress = UK_ADDRESS,
            shipFromCountry = GBR,
            shipToAddress = USA_ADDRESS,
            shipToCountry = USA,
        )

        assertThat(option.unavailableReason).isNull()
        assertThat(option.availableCarriers).hasSize(1)

        with(option.availableCarriers.single()) {
            assertThat(carrierName).isEqualTo("UPS")
            assertThat(backendName).isEqualTo("ups")
            assertThat(easyPostName).isEqualTo("UPS")
            assertThat(displayName).isEqualTo("UPS")
            assertThat(presetParcels).isEmpty()
            assertThat(availableServices).hasSize(5)
            assertThat(availableServices.map { it.serviceId }).contains(
                "Ground",
                "UPSSaver",
                "Expedited",
                "Express",
                "UPSStandard",
            )
        }
    }

    @Test
    fun `Canary Islands Brand does not receive UPS as a Carrier`() {
        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_ENABLED_FROM_COUNTRIES, listOf(ESP))
        settingsMutator.writeSingleValue(
            ShipWithFaireSetting.SHIP_WITH_FAIRE_CARRIER_ACCOUNTS,
            listOf(
                ShipWithFaireCarrierAccount(
                    vendor = ShippingApiVendor.EASYPOST,
                    vendorCarrierAccountId = "easypost_ups_account_id",
                    carrier = "UPS",
                    supportsDomesticShipments = true,
                    supportsCrossBorderShipments = true,
                    allowedFromCountries = listOf(ESP),
                ),
            ),
        )

        val option = getShipWithFaireOption(
            shipFromAddress = CANARY_ISLANDS_ADDRESS,
            shipFromCountry = ESP,
            shipToAddress = USA_ADDRESS,
            shipToCountry = USA,
        )

        assertThat(option.unavailableReason).isNull()
        assertThat(option.availableCarriers).isNotNull()
        assertThat(option.availableCarriers.map { it.carrierName }).doesNotContain("UPS")
    }

    @Test
    fun `US Brand receives FEDEX and UPS DAP for Canadian orders when international UPS DAP is enabled`() {
        val option = getShipWithFaireOption(
            shipFromAddress = USA_ADDRESS,
            shipFromCountry = USA,
            shipToAddress = CANADA_ADDRESS,
            shipToCountry = CAN,
        )

        assertThat(option.unavailableReason).isNull()
        assertThat(option.availableCarriers).hasSize(2)
        assertThat(option.availableCarriers.map { it.carrierName }).containsExactlyInAnyOrder(
            "FEDEX",
            "UPSDAPPLATFORM",
        )
    }

    @Test
    fun `US Brand receives FEDEX and UPS for Canadian orders when international UPS DAP is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_USA_TO_INTERNATIONAL_260609, false)

        val option = getShipWithFaireOption(
            shipFromAddress = USA_ADDRESS,
            shipFromCountry = USA,
            shipToAddress = CANADA_ADDRESS,
            shipToCountry = CAN,
        )

        assertThat(option.unavailableReason).isNull()
        assertThat(option.availableCarriers).hasSize(2)
        assertThat(option.availableCarriers.map { it.carrierName }).containsExactlyInAnyOrder(
            "FEDEX",
            "UPS",
        )
    }

    @Test
    fun `SHIP_WITH_FAIRE_CARRIER_INFOS is used if not empty in addition to catalog`() {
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
                    signatureVerificationCost = moneyOf(500L, USD),
                    presetParcels = listOf("DhlSmallBox"),
                ),
            ),
        )
        settingsMutator.writeSingleValue(
            SHIP_WITH_FAIRE_CARRIER_INFOS,
            listOf(
                CarrierInfo(
                    carrierName = "DHL",
                    backendName = "DHL",
                    displayName = "DHL",
                    easyPostName = "DHL",
                    signatureVerificationCost = moneyOf(500, USD),
                    availableServices = listOf(
                        CarrierService(
                            buyable = true,
                            carrierName = "DHL",
                            displayName = "Express",
                            fullDisplayName = "DHL Express",
                            serviceId = "DHL_Express",
                            serviceName = "Express",
                        ),
                        CarrierService(
                            buyable = true,
                            carrierName = "DHL",
                            displayName = "Super Express",
                            fullDisplayName = "DHL Super Express",
                            serviceId = "DHL_Super_Express",
                            serviceName = "Super Express",
                        ),
                    ),
                    presetParcels = listOf(
                        Parcel(
                            displayName = "DHL One Rate Small Box",
                            predefinedPackageId = "DhlSmallBox",
                            dimension = Dimension(
                                length = 4.3,
                                width = 8.75,
                                height = 11.3,
                                unit = DistanceUnit.INCHES,
                            ),
                            maxWeight = Weight(
                                weightValue = 50.0,
                                weightUnit = MassUnit.POUNDS,
                            ).toUnit(MassUnit.OUNCES),
                        ),
                        Parcel(
                            displayName = "DHL One Rate Medium Box",
                            predefinedPackageId = "DhlMediumBox",
                            dimension = Dimension(
                                length = 4.3,
                                width = 8.75,
                                height = 11.3,
                                unit = DistanceUnit.INCHES,
                            ),
                            maxWeight = Weight(
                                weightValue = 50.0,
                                weightUnit = MassUnit.POUNDS,
                            ).toUnit(MassUnit.OUNCES),
                        ),
                    ),
                ),
            ),
        )

        val option = getShipWithFaireOption(
            shipFromAddress = UK_ADDRESS,
            shipFromCountry = GBR,
            shipToAddress = USA_ADDRESS,
            shipToCountry = USA,
        )

        val availableCarriers = option.availableCarriers
        assertThat(availableCarriers).isNotEmpty()
        val dhlCarrierInfo = availableCarriers.firstOrNull { it.carrierName == "DHL" }
        assertThat(dhlCarrierInfo).isNotNull()
        assertThat(dhlCarrierInfo!!.availableServices.map { it.serviceId }).containsExactlyInAnyOrder("DHL_Express")
        assertThat(dhlCarrierInfo.presetParcels.single().predefinedPackageId).isEqualTo("DhlSmallBox")
        assertThat(dhlCarrierInfo.signatureVerificationCost).isNotNull()
        assertThat(dhlCarrierInfo.signatureVerificationCost!!).isEqualToUSD(5_00)
    }

    @Test
    fun `SHIP_WITH_FAIRE_CARRIER_INFOS can have no preset parcels`() {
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
                ),
            ),
        )
        settingsMutator.writeSingleValue(
            SHIP_WITH_FAIRE_CARRIER_INFOS,
            listOf(
                CarrierInfo(
                    carrierName = "DHL",
                    backendName = "DHL",
                    displayName = "DHL",
                    easyPostName = "DHL",
                ),
            ),
        )

        val option = getShipWithFaireOption(
            shipFromAddress = UK_ADDRESS,
            shipFromCountry = GBR,
            shipToAddress = USA_ADDRESS,
            shipToCountry = USA,
        )

        val availableCarriers = option.availableCarriers
        assertThat(availableCarriers).isNotEmpty()
        val dhlCarrierInfo = availableCarriers.firstOrNull { it.carrierName == "DHL" }
        assertThat(dhlCarrierInfo).isNotNull()
        assertThat(dhlCarrierInfo!!.presetParcels).isEmpty()
    }

    @Test
    fun `signature cost will be null if not set within SHIP_WITH_FAIRE_CARRIER_ACCOUNTS`() {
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
                ),
            ),
        )
        settingsMutator.writeSingleValue(
            SHIP_WITH_FAIRE_CARRIER_INFOS,
            listOf(
                CarrierInfo(
                    carrierName = "DHL",
                    backendName = "DHL",
                    displayName = "DHL",
                    easyPostName = "DHL",
                    availableServices = listOf(
                        CarrierService(
                            buyable = true,
                            carrierName = "DHL",
                            displayName = "Express",
                            fullDisplayName = "DHL Express",
                            serviceId = "DHL_Express",
                            serviceName = "Express",
                        ),
                        CarrierService(
                            buyable = true,
                            carrierName = "DHL",
                            displayName = "Super Express",
                            fullDisplayName = "DHL Super Express",
                            serviceId = "DHL_Super_Express",
                            serviceName = "Super Express",
                        ),
                    ),
                ),
            ),
        )

        val option = getShipWithFaireOption(
            shipFromAddress = UK_ADDRESS,
            shipFromCountry = GBR,
            shipToAddress = USA_ADDRESS,
            shipToCountry = USA,
        )

        val availableCarriers = option.availableCarriers
        assertThat(availableCarriers).isNotEmpty()
        val dhlCarrierInfo = availableCarriers.firstOrNull { it.carrierName == "DHL" }
        assertThat(dhlCarrierInfo).isNotNull()
        assertThat(dhlCarrierInfo!!.signatureVerificationCost).isNull()
    }

    @Test
    fun `Within the US all 3 providers`() {
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207, true)

        val option = getShipWithFaireOption(
            shipFromAddress = USA_ADDRESS,
            shipFromCountry = USA,
            shipToAddress = USA_ADDRESS,
            shipToCountry = USA,
        )

        assertThat(option.unavailableReason).isNull()
        assertThat(option.availableCarriers).hasSize(3)
        assertThat(option.availableCarriers.map { it.carrierName }).containsExactlyInAnyOrder(
            "USPS",
            "FEDEX",
            "UPSDAPPLATFORM",
        )
        val upsDapCarrier = option.availableCarriers.single { it.carrierName == "UPSDAPPLATFORM" }
        assertThat(upsDapCarrier.availableServices.map { it.serviceId })
            .contains("UPSGroundsaverGreaterThan1lb")
        assertThat(
            upsDapCarrier.availableServices
                .single { it.serviceId == "UPSGroundsaverGreaterThan1lb" }
                .displayName,
        ).isEqualTo("Ground Saver")
    }

    @Test
    fun `Within the US all 3 providers - UPS DAP disabled`() {
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207, false)

        val option = getShipWithFaireOption(
            shipFromAddress = USA_ADDRESS,
            shipFromCountry = USA,
            shipToAddress = USA_ADDRESS,
            shipToCountry = USA,
        )

        assertThat(option.unavailableReason).isNull()
        assertThat(option.availableCarriers).hasSize(3)
        assertThat(option.availableCarriers.map { it.carrierName }).containsExactlyInAnyOrder(
            "USPS",
            "FEDEX",
            "UPS",
        )
    }

    @Test
    fun `testing isInternal carrier selection`() {
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207, true)

        val option = getShipWithFaireOption(
            shipFromAddress = USA_ADDRESS,
            shipFromCountry = USA,
            shipToAddress = USA_ADDRESS,
            shipToCountry = USA,
            isBrandInternal = true,
        )

        assertThat(option.unavailableReason).isNull()
        assertThat(option.availableCarriers.map { it.carrierName })
            .containsExactlyInAnyOrder("UPSDAPPLATFORM")
    }

    @Test
    fun `testing isInternal carrier selection - UPS DAP disabled`() {
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207, false)

        val option = getShipWithFaireOption(
            shipFromAddress = USA_ADDRESS,
            shipFromCountry = USA,
            shipToAddress = USA_ADDRESS,
            shipToCountry = USA,
            isBrandInternal = true,
        )

        assertThat(option.unavailableReason).isNull()
        assertThat(option.availableCarriers.map { it.carrierName })
            .containsExactlyInAnyOrder("UPS")
    }

    private fun getShipWithFaireOption(
        shipFromAddress: Address,
        shipFromCountry: ISO3166Alpha3,
        shipToAddress: Address,
        shipToCountry: ISO3166Alpha3,
        isBrandInternal: Boolean = false,
    ) = shippingOptionsService.getShipWithFaireOption(
        ShipWithFaireOptionData(
            brandToken = brandToken,
            shipFromAddress = shipFromAddress,
            shipFromCountry = shipFromCountry,
            shipToAddress = shipToAddress,
            shipToCountry = shipToCountry,
            isBrandInternal = isBrandInternal,
        ),
        parcels = null,
        hasRegularUpsRates = false,
    )

    // Full mirror of swf/carrier_accounts.json (the relocated shipping test fixture) so these tests
    // exercise the same carrier-account candidate set and cross-border/domestic filtering as the original
    // integration test. The source JSON repeats the ESP-domestic DHL entry; that duplicate has no
    // behavioral effect and is included once here.
    private fun defaultCarrierAccounts(): List<ShipWithFaireCarrierAccount> = listOf(
        ShipWithFaireCarrierAccount(
            vendorCarrierAccountId = "ca_0241714440764054be8386767a06d01d",
            vendor = ShippingApiVendor.EASYPOST,
            carrier = "USPS",
            supportsDomesticShipments = true,
            supportsCrossBorderShipments = false,
            allowedFromCountries = listOf(USA),
            signatureVerificationCost = moneyOf(260, USD),
            availableServices = listOf(
                "Priority",
                "First",
                "ParcelSelect",
                "Priority Mail Express",
                "GroundAdvantage",
            ),
            presetParcels = listOf(
                "SmallFlatRateBox",
                "MediumFlatRateBox",
                "LargeFlatRateBox",
                "FlatRatePaddedEnvelope",
                "RegionalRateBoxA",
                "RegionalRateBoxB",
            ),
        ),
        ShipWithFaireCarrierAccount(
            vendorCarrierAccountId = "ca_5675f296da784902915cee28929ae320",
            vendor = ShippingApiVendor.EASYPOST,
            carrier = "DHLExpress",
            supportsDomesticShipments = false,
            supportsCrossBorderShipments = true,
            allowedFromCountries = listOf(FRA, DEU, ITA, ESP, NLD),
            signatureVerificationCost = moneyOf(0, USD),
            availableServices = listOf(
                "EconomySelect",
                "EconomySelectNonDoc",
                "ExpressWorldwide",
                "ExpressWorldwideB2C",
                "ExpressWorldwideB2CNonDoc",
                "ExpressWorldwideECX",
                "ExpressWorldwideNonDoc",
            ),
            presetParcels = listOf(),
        ),
        ShipWithFaireCarrierAccount(
            vendorCarrierAccountId = "ca_c2d8dc6d18164891bec56f47e962a91a",
            vendor = ShippingApiVendor.EASYPOST,
            carrier = "DHLExpress",
            supportsDomesticShipments = true,
            supportsCrossBorderShipments = false,
            allowedFromCountries = listOf(NLD),
            signatureVerificationCost = moneyOf(0, USD),
            availableServices = listOf("DomesticEconomySelect", "DomesticExpress"),
            presetParcels = listOf(),
        ),
        ShipWithFaireCarrierAccount(
            vendorCarrierAccountId = "ca_6a2a92dd3e26499092c8399ee805f829",
            vendor = ShippingApiVendor.EASYPOST,
            carrier = "DHLExpress",
            supportsDomesticShipments = true,
            supportsCrossBorderShipments = false,
            allowedFromCountries = listOf(ESP),
            signatureVerificationCost = moneyOf(0, USD),
            availableServices = listOf("DomesticEconomySelect", "DomesticExpress"),
            presetParcels = listOf(),
        ),
        ShipWithFaireCarrierAccount(
            vendorCarrierAccountId = "ca_fd557e1bcafb4dcaafc7bc6e6f3ad33c",
            vendor = ShippingApiVendor.EASYPOST,
            carrier = "UPS",
            supportsDomesticShipments = true,
            supportsCrossBorderShipments = true,
            allowedFromCountries = listOf(GBR),
            signatureVerificationCost = moneyOf(109, GBP),
            availableServices = listOf(
                "Ground",
                "3DaySelect",
                "UPSSaver",
                "NextDayAir",
                "Expedited",
                "Express",
                "UPSStandard",
            ),
            presetParcels = listOf(),
        ),
        ShipWithFaireCarrierAccount(
            vendorCarrierAccountId = "ca_c23efa0f72164bc98dd36da71598e114",
            vendor = ShippingApiVendor.EASYPOST,
            carrier = "UPS",
            supportsDomesticShipments = true,
            supportsCrossBorderShipments = true,
            supportsInternalShipments = true,
            allowedFromCountries = listOf(USA, CAN),
            signatureVerificationCost = moneyOf(511, USD),
            availableServices = listOf(
                "Ground",
                "UPSGroundsaverGreaterThan1lb",
                "3DaySelect",
                "UPSSaver",
                "NextDayAir",
                "Expedited",
                "Express",
                "UPSStandard",
            ),
            presetParcels = listOf(),
        ),
        ShipWithFaireCarrierAccount(
            vendorCarrierAccountId = "ca_9a00b66917f94113818ee095664d8775",
            vendor = ShippingApiVendor.EASYPOST,
            carrier = "FEDEX",
            supportsDomesticShipments = true,
            supportsCrossBorderShipments = false,
            allowedFromCountries = listOf(GBR),
            signatureVerificationCost = moneyOf(0, GBP),
            availableServices = listOf(
                "FEDEX_GROUND",
                "FEDEX_EXPRESS_SAVER",
                "GROUND_HOME_DELIVERY",
                "INTERNATIONAL_ECONOMY",
                "INTERNATIONAL_PRIORITY",
                "PRIORITY_OVERNIGHT",
            ),
            presetParcels = listOf(
                "FedExSmallBox",
                "FedExMediumBox",
                "FedExLargeBox",
                "FedExExtraLargeBox",
                "FedExEnvelope",
                "FedExBox",
                "FedExTube",
            ),
        ),
        ShipWithFaireCarrierAccount(
            vendorCarrierAccountId = "ca_ccaa15255ed84551a67a790f6e6b7e27",
            vendor = ShippingApiVendor.EASYPOST,
            carrier = "FEDEX",
            supportsDomesticShipments = true,
            supportsCrossBorderShipments = true,
            allowedFromCountries = listOf(USA),
            signatureVerificationCost = moneyOf(500, USD),
            availableServices = listOf(
                "FEDEX_GROUND",
                "FEDEX_EXPRESS_SAVER",
                "GROUND_HOME_DELIVERY",
                "INTERNATIONAL_ECONOMY",
                "INTERNATIONAL_PRIORITY",
                "PRIORITY_OVERNIGHT",
            ),
            presetParcels = listOf(
                "FedExSmallBox",
                "FedExMediumBox",
                "FedExLargeBox",
                "FedExExtraLargeBox",
                "FedExEnvelope",
                "FedExBox",
                "FedExTube",
            ),
        ),
        ShipWithFaireCarrierAccount(
            vendorCarrierAccountId = "ca_2598d8cd339e400d9cdf3e052c037455",
            vendor = ShippingApiVendor.EASYPOST,
            carrier = "FEDEX",
            supportsDomesticShipments = false,
            supportsCrossBorderShipments = true,
            allowedFromCountries = listOf(AUS),
            signatureVerificationCost = moneyOf(0, USD),
            availableServices = listOf("INTERNATIONAL_ECONOMY", "INTERNATIONAL_PRIORITY"),
            presetParcels = listOf(),
        ),
        ShipWithFaireCarrierAccount(
            vendorCarrierAccountId = "ca_5cb5fe5a0e1e476fa3a6b92159c14d79",
            vendor = ShippingApiVendor.EASYPOST,
            carrier = "Sendle",
            supportsDomesticShipments = true,
            supportsCrossBorderShipments = false,
            allowedFromCountries = listOf(AUS),
            signatureVerificationCost = moneyOf(0, USD),
            availableServices = listOf("STANDARD-DROPOFF"),
            presetParcels = listOf(),
        ),
    )
}
