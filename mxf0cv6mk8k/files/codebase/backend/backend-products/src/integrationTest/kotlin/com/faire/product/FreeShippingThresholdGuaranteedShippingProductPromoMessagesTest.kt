package com.faire.product

import com.faire.address.AddressFixtures.FRANCE_ADDRESS
import com.faire.address.AddressFixtures.LUXEMBOURG_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS_TEXAS
import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.insider.benefit.InsiderBrandCoverageTestUtils
import com.faire.insider.membership.MembershipTestUtils
import com.faire.instruments.linkCard
import com.faire.localization.MoneyFormatter
import com.faire.localization.MoneyFormatter.ShowCents.NEVER
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_ATF_260810
import com.faire.proto.data.Address
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandShippingZone
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Style.REGULAR
import com.faire.proto.data.InformationMessage.Type.GUARANTEED_FREE_SHIPPING_THRESHOLD
import com.faire.proto.data.Product
import com.faire.proto.data.StateOrProvince
import com.faire.retailers.insider.MembershipEligibility
import com.faire.settings.SettingsMutator
import com.faire.shipments.CoreShipmentSetting.EXCLUDE_GFS_FROM_FREE_SHIPPING_DEDUP_261020
import com.faire.shipments.ShippingCostExplanationTestUtils
import com.faire.shipments.ShippingProfileTestUtils.createShippingProfileForBrand
import com.faire.shipments.ShippingRateCardUtils
import com.faire.shipments.cost_prediction.BackendGuaranteedShippingModule
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import com.faire.test.TestFixtures
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.faire.users.addAndSetDefaultShippingAddress
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.USD
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.SHIPPING)
internal class FreeShippingThresholdGuaranteedShippingProductPromoMessagesTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withRealEmailSender()
        .addOverrideModules(
            BackendGuaranteedShippingModule,
        )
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
    private lateinit var testFixtures: TestFixtures

    @Inject
    private lateinit var membershipUtils: MembershipTestUtils

    @Inject
    private lateinit var shippingCostExplanationTestUtils: ShippingCostExplanationTestUtils

    @Inject
    private lateinit var insiderBrandCoverageUtils: InsiderBrandCoverageTestUtils

    @Inject
    private lateinit var moneyFormatter: MoneyFormatter

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: Brand
    private lateinit var product: Product
    private lateinit var texasShippingZone: BrandShippingZone
    private lateinit var luxembourgShippingZone: BrandShippingZone
    private lateinit var ileDeFranceShippingZone: BrandShippingZone
    private lateinit var countryOnlyFraAddress: Address

    @Before
    fun setup() {
        settingsMutator.writeSingleValue(PDP_INFO_HIERARCHY_REDESIGN_ATF_260810, false)
        settingsMutator.writeSingleValue(EXCLUDE_GFS_FROM_FREE_SHIPPING_DEDUP_261020, false)
        brand = brandBuilderProvider.get()
            .setName("Tea Drops")
            .setTokenAlias("alias")
            .setLowerBoundsLeadTimeDays(2L)
            .setUpperBoundsLeadTimeDays(5L)
            .setBasedIn(Country.USA)
            .build()
        retailerUser = retailerUserTesterFactory.signUp {
            linkCard()
        }
        brandUser = brandUserTesterFactory.signUp(brand.token!!)
        product = testFixtures.createProduct(brand = brand, unitMultiplier = 1, wholesalePriceCents = 100_00L)

        countryOnlyFraAddress = FRANCE_ADDRESS.copy(stateOrProvince = null, state = null)

        texasShippingZone = BrandShippingZone(
            name = "texas zone",
            geographyShippingZone = shippingCostExplanationTestUtils.getUSShippingZone(StateOrProvince.USA_TX),
            shippingRateCard = shippingRateCardUtils.createFlatCostShippingRateCard(moneyOf(10_00L, USD)),
            freeShippingInformation = BrandShippingZone.FreeShippingInformation(
                minOrderAmount = moneyOf(400_00L, USD),
            ),
        )
        luxembourgShippingZone = BrandShippingZone(
            name = "LUX zone",
            geographyShippingZone = shippingCostExplanationTestUtils.getLUXShippingZone(null),
            shippingRateCard = shippingRateCardUtils.createFlatCostShippingRateCard(moneyOf(10_00L, EUR)),
            freeShippingInformation = BrandShippingZone.FreeShippingInformation(
                minOrderAmount = moneyOf(200_00L, EUR),
            ),
        )
        ileDeFranceShippingZone = BrandShippingZone(
            name = "France zone",
            geographyShippingZone = shippingCostExplanationTestUtils.getFRAShippingZone(StateOrProvince.FRA_IDF),
            shippingRateCard = shippingRateCardUtils.createFlatCostShippingRateCard(moneyOf(10_00L, EUR)),
            freeShippingInformation = BrandShippingZone.FreeShippingInformation(
                minOrderAmount = moneyOf(100_00L, EUR),
            ),
        )
        createShippingProfileForBrand(
            brandUserTester = brandUser,
            zones = listOf(texasShippingZone, ileDeFranceShippingZone, luxembourgShippingZone),
        )

        membershipUtils.configureAllMembershipBuckets()
        insiderBrandCoverageUtils.enableBrandCoverageModel()
    }

    @Test
    fun `PDP FST shipping info is shown when retailer has a default shipping address for country with stateOrProvince - country and state`() {
        retailerUser.addAndSetDefaultShippingAddress(USA_ADDRESS_TEXAS)
        retailerUser.setCurrency(USD)
        val promoMessages = retailerUser.getProductPromoMessages(product.token!!).promoMessages
        assertGuaranteedFreeShippingPromoMessage(
            promoMessages = promoMessages,
            freeShippingThreshold = moneyOf(400_00L, USD),
        )
    }

    @Test
    fun `PDP FST shipping info is not shown when retailer has a default shipping address for country with stateOrProvince - country only`() {
        retailerUser.addAndSetDefaultShippingAddress(countryOnlyFraAddress)
        retailerUser.setCurrency(EUR)
        val promoMessages = retailerUser.getProductPromoMessages(product.token!!).promoMessages
        assertGuaranteedFreeShippingPromoMessageIsNull(promoMessages)
    }

    @Test
    fun `PDP FST shipping info is shown when retailer has a default shipping address for country with no stateOrProvince - country only`() {
        retailerUser.addAndSetDefaultShippingAddress(LUXEMBOURG_ADDRESS)
        retailerUser.setCurrency(EUR)
        val promoMessages = retailerUser.getProductPromoMessages(product.token!!).promoMessages
        assertGuaranteedFreeShippingPromoMessage(
            promoMessages = promoMessages,
            freeShippingThreshold = moneyOf(200_00L, EUR),
        )
    }

    @Test
    @RunJobs
    fun `PDP FST shipping info is not shown when retailer is an Insider and has a default shipping address for country with stateOrProvince - country and state`() {
        retailerUser.addAndSetDefaultShippingAddress(USA_ADDRESS_TEXAS)
        retailerUser.setCurrency(USD)
        membershipUtils.linkCardAndBuyInsiderMembership(
            retailerUser,
            membershipVersion = MembershipEligibility.NAM_V4_LOW,
        )
        insiderBrandCoverageUtils.advancePastNewArrivalTime()
        insiderBrandCoverageUtils.seedInsiderBrandCoverage(
            retailerUser = retailerUser,
            freeShippingBrands = listOf(brand),
            brandSubsidisedBrands = listOf(),
        )
        val response = retailerUser.getProductPromoMessages(product.token!!)
        assertGuaranteedFreeShippingPromoMessageIsNull(response.promoMessages)
        assertThat(response.insiderLabel?.text).isEqualTo("Free shipping with Insider")
    }

    private fun assertGuaranteedFreeShippingPromoMessageIsNull(promoMessages: List<InformationMessage>) {
        assertThat(promoMessages.singleOrNull { it.type == GUARANTEED_FREE_SHIPPING_THRESHOLD }).isNull()
    }

    private fun assertGuaranteedFreeShippingPromoMessage(
        promoMessages: List<InformationMessage>,
        freeShippingThreshold: FaireMoney,
    ) {
        val formattedMoney = moneyFormatter.format(freeShippingThreshold, showCents = NEVER)
        with(promoMessages.single { it.type == GUARANTEED_FREE_SHIPPING_THRESHOLD }) {
            assertThat(type).isEqualTo(GUARANTEED_FREE_SHIPPING_THRESHOLD)
            assertThat(style).isEqualTo(REGULAR)
            assertThat(text).isEqualTo("Free shipping on orders <span>$formattedMoney+</span>")
            assertThat(textColor).isEqualTo("#333333")
            assertThat(tooltip).isEqualTo("This brand offers free shipping on orders $formattedMoney or more to your location.")
            assertThat(tooltipTitle).isEqualTo("Free shipping over $formattedMoney")
        }
    }
}
