package com.faire.shipments.ship_with_faire

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.core.env.FakeEnvModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.shipping.ShipWithFaireCarrierAccount
import com.faire.settings.DefaultSettingsModule
import com.faire.settings.SettingsMutator
import com.faire.settings.ShipWithFaireSetting
import com.faire.shipments.CoreShipmentSetting.ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207
import com.faire.shipments.CoreShipmentSetting.ENABLE_UPS_DAP_USA_TO_INTERNATIONAL_260609
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ups_dap.UpsDapCarrierAccountBlacklistChecker
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

private const val UPS_CARRIER = "UPS"

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = false)
internal class RealShipWithFaireServiceTest {

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeEnvModule)
            install(DefaultSettingsModule())
            bind<UpsDapCarrierAccountBlacklistChecker>().toInstance(mockk())
            bind<ShipWithFaireService>().to<RealShipWithFaireService>()
        }
    }

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shipWithFaireService: ShipWithFaireService

    @Inject
    private lateinit var upsDapCarrierAccountBlacklistChecker: UpsDapCarrierAccountBlacklistChecker

    private val brandToken = Token.generate<BRAND>()
    private val addressToken = Token.generate<ADDRESS>()

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(
            ShipWithFaireSetting.SHIP_WITH_FAIRE_CARRIER_ACCOUNTS,
            listOf(
                ShipWithFaireCarrierAccount(
                    vendor = ShippingApiVendor.EASYPOST,
                    vendorCarrierAccountId = "easypost_fedex_usa",
                    supportsCrossBorderShipments = true,
                    supportsDomesticShipments = true,
                    allowedFromCountries = listOf(ISO3166Alpha3.USA),
                ),
                ShipWithFaireCarrierAccount(
                    vendor = ShippingApiVendor.EASYPOST,
                    vendorCarrierAccountId = "easypost_fedex_uk_domestic_only",
                    supportsCrossBorderShipments = false,
                    supportsDomesticShipments = true,
                    allowedFromCountries = listOf(ISO3166Alpha3.GBR),
                ),
                ShipWithFaireCarrierAccount(
                    vendor = ShippingApiVendor.EASYPOST,
                    vendorCarrierAccountId = "easypost_fedex_uk_xb_only",
                    supportsCrossBorderShipments = true,
                    supportsDomesticShipments = false,
                    allowedFromCountries = listOf(ISO3166Alpha3.GBR),
                ),
                ShipWithFaireCarrierAccount(
                    vendor = ShippingApiVendor.EASYPOST,
                    vendorCarrierAccountId = "easypost_dhl_europe",
                    supportsCrossBorderShipments = true,
                    supportsDomesticShipments = true,
                    allowedFromCountries = listOf(
                        ISO3166Alpha3.GBR,
                        ISO3166Alpha3.FRA,
                        ISO3166Alpha3.DEU,
                    ),
                ),
                ShipWithFaireCarrierAccount(
                    vendor = ShippingApiVendor.EASYPOST,
                    vendorCarrierAccountId = "unrestricted",
                    supportsCrossBorderShipments = true,
                    supportsDomesticShipments = true,
                    allowedFromCountries = listOf(),
                ),
            ),
        )
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_USA_TO_INTERNATIONAL_260609, false)
    }

    @ParameterizedTest(name = "{0} to {1}: {2}")
    @MethodSource("data")
    fun `uses appropriate carrier accounts`(
        fromCountry: ISO3166Alpha3,
        toCountry: ISO3166Alpha3,
        expectedCarrierAccountIds: List<String>,
    ) {
        val carrierAccountIds = shipWithFaireService.getApplicableCarrierAccounts(
            apiVendor = ShippingApiVendor.EASYPOST,
            fromAddressToken = null,
            fromCountry = fromCountry,
            toCountry = toCountry,
        ).map { it.vendorCarrierAccountId }
        assertThat(carrierAccountIds).containsExactlyInAnyOrderElementsOf(expectedCarrierAccountIds)
    }

    @Test
    fun `availableCarriers overrides UPS carrierName to UPSDAPPLATFORM for US domestic when UPS DAP enabled`() {
        setupCarrierAccountsWithUps()
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207, true)

        val carriers = shipWithFaireService.availableCarriers(
            fromAddressToken = null,
            fromCountry = ISO3166Alpha3.USA,
            toCountry = ISO3166Alpha3.USA,
            isInternal = false,
            brandToken = brandToken,
        )

        val upsCarrier = carriers.firstOrNull {
            it.carrierName.equals(ShipmentCarrier.UPS_DAP.easyPostName, ignoreCase = true)
        }
        assertThat(upsCarrier).isNotNull()
        with(upsCarrier!!) {
            assertThat(carrierName).isEqualTo(ShipmentCarrier.UPS_DAP.easyPostName)
            assertThat(easyPostName).isEqualTo(ShipmentCarrier.UPS_DAP.easyPostName)
            assertThat(backendName).isEqualTo(ShipmentCarrier.UPS_DAP.toClientString())
            assertThat(displayName).isEqualTo(UPS_CARRIER)
        }
        assertThat(upsCarrier.availableServices).allSatisfy { service ->
            assertThat(service.carrierName).isEqualTo(ShipmentCarrier.UPS_DAP.easyPostName)
        }
        assertThat(carriers).noneMatch { it.carrierName == UPS_CARRIER }
    }

    @Test
    fun `availableCarriers does not override UPS carrierName when UPS DAP disabled`() {
        setupCarrierAccountsWithUps()
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207, false)

        val carriers = shipWithFaireService.availableCarriers(
            fromAddressToken = null,
            fromCountry = ISO3166Alpha3.USA,
            toCountry = ISO3166Alpha3.USA,
            isInternal = false,
            brandToken = brandToken,
        )

        val upsCarrier = carriers.firstOrNull {
            it.carrierName.equals(UPS_CARRIER, ignoreCase = true)
        }
        assertThat(upsCarrier).isNotNull()
        assertThat(upsCarrier!!.carrierName).isEqualTo(UPS_CARRIER)
        assertThat(carriers).noneMatch { carrier ->
            carrier.carrierName.equals(
                ShipmentCarrier.UPS_DAP.easyPostName,
                ignoreCase = true,
            )
        }
    }

    @Test
    fun `availableCarriers does not override UPS carrierName for cross-border when international UPS DAP disabled`() {
        setupCarrierAccountsWithUps()
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207, true)
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_USA_TO_INTERNATIONAL_260609, false)

        val carriers = shipWithFaireService.availableCarriers(
            fromAddressToken = null,
            fromCountry = ISO3166Alpha3.USA,
            toCountry = ISO3166Alpha3.CAN,
            isInternal = false,
            brandToken = brandToken,
        )

        val upsCarrier = carriers.firstOrNull {
            it.carrierName.equals(UPS_CARRIER, ignoreCase = true)
        }
        assertThat(upsCarrier).isNotNull()
        assertThat(upsCarrier!!.carrierName).isEqualTo(UPS_CARRIER)
        assertThat(carriers).noneMatch { carrier ->
            carrier.carrierName.equals(
                ShipmentCarrier.UPS_DAP.easyPostName,
                ignoreCase = true,
            )
        }
    }

    @Test
    fun `availableCarriers overrides UPS carrierName for cross-border when international UPS DAP enabled`() {
        setupCarrierAccountsWithUps()
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207, true)
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_USA_TO_INTERNATIONAL_260609, true)

        val carriers = shipWithFaireService.availableCarriers(
            fromAddressToken = null,
            fromCountry = ISO3166Alpha3.USA,
            toCountry = ISO3166Alpha3.CAN,
            isInternal = false,
            brandToken = brandToken,
        )

        val upsCarrier = carriers.firstOrNull {
            it.carrierName.equals(ShipmentCarrier.UPS_DAP.easyPostName, ignoreCase = true)
        }
        assertThat(upsCarrier).isNotNull()
        assertThat(upsCarrier!!.carrierName).isEqualTo(ShipmentCarrier.UPS_DAP.easyPostName)
        assertThat(carriers).noneMatch { carrier ->
            carrier.carrierName.equals(
                UPS_CARRIER,
                ignoreCase = true,
            )
        }
    }

    @Test
    fun `availableCarriers does not override non-UPS carriers when UPS DAP enabled`() {
        setupCarrierAccountsWithUps()
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207, true)

        val carriers = shipWithFaireService.availableCarriers(
            fromAddressToken = null,
            fromCountry = ISO3166Alpha3.USA,
            toCountry = ISO3166Alpha3.USA,
            isInternal = false,
            brandToken = brandToken,
        )

        val nonUpsCarriers = carriers.filter { carrier ->
            !carrier.carrierName.equals(
                ShipmentCarrier.UPS_DAP.easyPostName,
                ignoreCase = true,
            )
        }
        assertThat(nonUpsCarriers).allSatisfy { carrier ->
            assertThat(carrier.carrierName).isNotEqualTo(ShipmentCarrier.UPS_DAP.easyPostName)
        }
    }

    @Test
    fun `availableCarriers keeps UPS DAP when UPS DAP address is not blacklisted`() {
        setupCarrierAccountsWithUps()
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207, true)
        every {
            upsDapCarrierAccountBlacklistChecker.isCarrierAccountCreationBlacklisted(brandToken, addressToken)
        } returns false

        val carriers = shipWithFaireService.availableCarriers(
            fromAddressToken = addressToken,
            fromCountry = ISO3166Alpha3.USA,
            toCountry = ISO3166Alpha3.USA,
            isInternal = false,
            brandToken = brandToken,
        )

        assertThat(carriers.map { it.carrierName }).contains(ShipmentCarrier.UPS_DAP.easyPostName)
        assertThat(carriers.map { it.carrierName }).doesNotContain(ShipmentCarrier.UPS.easyPostName)
    }

    @Test
    fun `availableCarriers keeps UPS when UPS DAP address is blacklisted`() {
        setupCarrierAccountsWithUps()
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207, true)
        every {
            upsDapCarrierAccountBlacklistChecker.isCarrierAccountCreationBlacklisted(brandToken, addressToken)
        } returns true

        val carriers = shipWithFaireService.availableCarriers(
            fromAddressToken = addressToken,
            fromCountry = ISO3166Alpha3.USA,
            toCountry = ISO3166Alpha3.USA,
            isInternal = false,
            brandToken = brandToken,
        )

        assertThat(carriers.map { it.carrierName }).contains(ShipmentCarrier.UPS.easyPostName)
        assertThat(carriers.map { it.carrierName }).doesNotContain(ShipmentCarrier.UPS_DAP.easyPostName)
    }

    private fun setupCarrierAccountsWithUps() {
        settingsMutator.writeSingleValue(
            ShipWithFaireSetting.SHIP_WITH_FAIRE_CARRIER_ACCOUNTS,
            listOf(
                ShipWithFaireCarrierAccount(
                    vendor = ShippingApiVendor.EASYPOST,
                    vendorCarrierAccountId = "easypost_ups_usa",
                    carrier = UPS_CARRIER,
                    supportsCrossBorderShipments = true,
                    supportsDomesticShipments = true,
                    allowedFromCountries = listOf(ISO3166Alpha3.USA),
                    availableServices = listOf("Ground", "UPSSaver"),
                ),
                ShipWithFaireCarrierAccount(
                    vendor = ShippingApiVendor.EASYPOST,
                    vendorCarrierAccountId = "easypost_usps_usa",
                    carrier = "USPS",
                    supportsCrossBorderShipments = true,
                    supportsDomesticShipments = true,
                    allowedFromCountries = listOf(ISO3166Alpha3.USA),
                    availableServices = listOf("Priority", "GroundAdvantage"),
                ),
            ),
        )
    }

    companion object {
        @JvmStatic
        fun data(): List<Array<Any>> {
            return listOf(
                arrayOf(
                    ISO3166Alpha3.USA,
                    ISO3166Alpha3.USA,
                    listOf("easypost_fedex_usa", "unrestricted"),
                ),
                arrayOf(
                    ISO3166Alpha3.USA,
                    ISO3166Alpha3.CAN,
                    listOf("easypost_fedex_usa", "unrestricted"),
                ),
                arrayOf(ISO3166Alpha3.CAN, ISO3166Alpha3.USA, listOf("unrestricted")),
                arrayOf(
                    ISO3166Alpha3.GBR,
                    ISO3166Alpha3.GBR,
                    listOf(
                        "easypost_fedex_uk_domestic_only",
                        "easypost_dhl_europe",
                        "unrestricted",
                    ),
                ),
                arrayOf(
                    ISO3166Alpha3.GBR,
                    ISO3166Alpha3.CAN,
                    listOf(
                        "easypost_fedex_uk_xb_only",
                        "easypost_dhl_europe",
                        "unrestricted",
                    ),
                ),
                arrayOf(
                    ISO3166Alpha3.FRA,
                    ISO3166Alpha3.CAN,
                    listOf("easypost_dhl_europe", "unrestricted"),
                ),
                arrayOf(
                    ISO3166Alpha3.DEU,
                    ISO3166Alpha3.CAN,
                    listOf("easypost_dhl_europe", "unrestricted"),
                ),
            )
        }
    }
}
