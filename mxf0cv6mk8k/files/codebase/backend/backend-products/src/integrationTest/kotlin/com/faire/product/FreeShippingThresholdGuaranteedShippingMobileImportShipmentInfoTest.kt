package com.faire.product

import com.faire.address.AddressFixtures.USA_ADDRESS_TEXAS
import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.localization.MoneyFormatter
import com.faire.localization.MoneyFormatter.ShowCents.NEVER
import com.faire.money.FakeConversionRateRetriever
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_ATF_260810
import com.faire.proto.client.ClientVersion.App
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandShippingZone
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Type.GUARANTEED_FREE_SHIPPING_THRESHOLD
import com.faire.proto.data.Product
import com.faire.proto.data.StateOrProvince
import com.faire.settings.SettingsMutator
import com.faire.shipments.CoreShipmentSetting.APPEND_FREE_SHIPPING_THRESHOLD_TEXT_TO_INFORMATION_MESSAGE_V2
import com.faire.shipments.ShippingCostExplanationTestUtils
import com.faire.shipments.ShippingProfileTestUtils.createShippingProfileForBrand
import com.faire.shipments.ShippingRateCardUtils
import com.faire.shipments.cost_prediction.BackendGuaranteedShippingModule
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.faire.test.TestFixtures
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.faire.users.addAndSetDefaultShippingAddress
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.SHIPPING)
@ShareInjectorByModule(moduleName = "ProductIntegrationTestModules", modules = [BackendGuaranteedShippingModule::class])
internal class FreeShippingThresholdGuaranteedShippingMobileImportShipmentInfoTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withRealEmailSender()
        .addOverrideModules(ProductIntegrationTestModules)
        .build()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var shippingRateCardUtils: ShippingRateCardUtils

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var testFixtures: TestFixtures

    @Inject
    private lateinit var shippingCostExplanationTestUtils: ShippingCostExplanationTestUtils

    @Inject
    private lateinit var conversionRateRetriever: FakeConversionRateRetriever

    @Inject
    private lateinit var moneyFormatter: MoneyFormatter

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: Brand
    private lateinit var product: Product
    private lateinit var texasShippingZone: BrandShippingZone

    @Before
    fun setup() {
        settingsMutator.writeSingleValue(PDP_INFO_HIERARCHY_REDESIGN_ATF_260810, false)
        brand = brandBuilderProvider.get()
            .setName("Tea Drops")
            .setTokenAlias("alias")
            .setLowerBoundsLeadTimeDays(2L)
            .setUpperBoundsLeadTimeDays(5L)
            .setBasedIn(Country.USA)
            .build()
        retailerUser = retailerUserTesterFactory.signUp()
        brandUser = brandUserTesterFactory.signUp(brand.token!!)
        product = testFixtures.createProduct(brand = brand, unitMultiplier = 1, wholesalePriceCents = 100_00L)

        texasShippingZone = BrandShippingZone(
            name = "texas zone",
            geographyShippingZone = shippingCostExplanationTestUtils.getUSShippingZone(StateOrProvince.USA_TX),
            shippingRateCard = shippingRateCardUtils.createFlatCostShippingRateCard(moneyOf(10_00L, USD)),
            freeShippingInformation = BrandShippingZone.FreeShippingInformation(
                minOrderAmount = moneyOf(400_00L, USD),
            ),
        )
        createShippingProfileForBrand(
            brandUserTester = brandUser,
            zones = listOf(texasShippingZone),
        )

        settingsMutator.writeConfiguration(APPEND_FREE_SHIPPING_THRESHOLD_TEXT_TO_INFORMATION_MESSAGE_V2) {
            segments {
                audience("Mobile Native") {
                    criteria {
                        clients = mutableListOf(
                            androidClient {
                                app = App.RETAILER
                            },
                            iOSClient {
                                app = App.RETAILER
                            },
                        )
                    }
                    directValue { true }
                }
                default {
                    directValue { false }
                }
            }
        }
    }

    @Test
    fun `PDP FST shipping info is not appended to import shipment info when mobile setting is off`() {
        settingsMutator.writeSingleValue(APPEND_FREE_SHIPPING_THRESHOLD_TEXT_TO_INFORMATION_MESSAGE_V2, false)
        retailerUser.addAndSetDefaultShippingAddress(USA_ADDRESS_TEXAS)
        retailerUser.setCurrency(USD)
        actionScopedRequestInformationProvider.asMobileClient {
            val importShipmentInfo = retailerUser.getProductPromoMessages(product.token!!).importShipmentInfo
            assertStandardImportShipmentInfo(importShipmentInfo, Country.from(USA_ADDRESS_TEXAS.country)!!.longName)
        }
    }

    @Test
    fun `PDP FST shipping info is not appended to import shipment info when client is web and settings are on`() {
        retailerUser.addAndSetDefaultShippingAddress(USA_ADDRESS_TEXAS)
        retailerUser.setCurrency(USD)
        val importShipmentInfo = retailerUser.getProductPromoMessages(product.token!!).importShipmentInfo
        assertStandardImportShipmentInfo(importShipmentInfo, Country.from(USA_ADDRESS_TEXAS.country)!!.longName)
    }

    @Test
    fun `PDP FST shipping info is appended to import shipment info when the retailer is requesting from a mobile client`() {
        retailerUser.addAndSetDefaultShippingAddress(USA_ADDRESS_TEXAS)
        retailerUser.setCurrency(USD)
        actionScopedRequestInformationProvider.asMobileClient {
            val importShipmentInfo = retailerUser.getProductPromoMessages(product.token!!).importShipmentInfo
            assertGuaranteedImportShipmentInfo(importShipmentInfo, Country.from(USA_ADDRESS_TEXAS.country)!!.longName, moneyOf(400_00L, USD))
        }
    }

    @Test
    fun `PDP FST shipping info is appended to import shipment info and the currency is converted when the retailer is requesting from a mobile client`() {
        retailerUser.addAndSetDefaultShippingAddress(USA_ADDRESS_TEXAS)
        // Suppose if the retailer wants to see the price in GBP
        retailerUser.setCurrency(GBP)
        conversionRateRetriever.configureRate(USD, GBP, 0.5)
        actionScopedRequestInformationProvider.asMobileClient {
            val productPromoMessages = retailerUser.getProductPromoMessages(product.token!!)
            // $400 * 0.5 = £200
            assertGuaranteedImportShipmentInfo(productPromoMessages.importShipmentInfo, Country.from(USA_ADDRESS_TEXAS.country)!!.longName, moneyOf(200_00L, GBP))
            // We hide the FST info message for mobile
            assertGuaranteedFreeShippingPromoMessageIsNull(productPromoMessages.promoMessages)
        }
    }

    private fun assertGuaranteedFreeShippingPromoMessageIsNull(promoMessages: List<InformationMessage>) {
        assertThat(promoMessages.singleOrNull { it.type == GUARANTEED_FREE_SHIPPING_THRESHOLD }).isNull()
    }

    private fun assertStandardImportShipmentInfo(importShipmentInfo: String?, expectedCountry: String) {
        assertThat(importShipmentInfo).isEqualTo("Ships from $expectedCountry")
    }

    private fun assertGuaranteedImportShipmentInfo(importShipmentInfo: String?, expectedCountry: String, freeShippingThreshold: FaireMoney) {
        val formattedMoney = moneyFormatter.format(freeShippingThreshold, showCents = NEVER)
        assertThat(importShipmentInfo).isEqualTo("Ships from $expectedCountry, free shipping on orders $formattedMoney+")
    }
}
