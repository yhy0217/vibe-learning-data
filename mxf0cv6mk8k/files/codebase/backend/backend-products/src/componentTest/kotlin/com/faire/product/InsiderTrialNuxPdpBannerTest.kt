package com.faire.product

import com.faire.app.AppHeaders.APP_OS_IOS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toDateTime
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.useragent.UserAgent
import com.faire.core.time.TestClock
import com.faire.direct.FakeFaireDirectBenefitsModule
import com.faire.idv.DbRetailerVerification
import com.faire.memberships.DbMembership
import com.faire.memberships.MembershipDbSeeder
import com.faire.money.MoneyModule
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING_WITH_THRESHOLD
import com.faire.proto.data.Brand
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Type.INSIDER_UPSELL
import com.faire.proto.data.InformationMessage.Type.TERMS_AND_FREE_RETURNS_ON_FIRST_ORDER
import com.faire.proto.data.Membership
import com.faire.proto.data.ProductPromoMessagesResponse
import com.faire.proto.data.Retailer
import com.faire.retailers.DbRetailer
import com.faire.retailers.DbRetailerMarketingSetting
import com.faire.retailers.DbRetailerStore
import com.faire.retailers.insider.CoreInsiderNuxService
import com.faire.retailers.insider.FakeCoreInsiderBenefitService
import com.faire.retailers.insider.InsiderCoreContentModule
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_NUX_XP_260508
import com.faire.retailers.terms.DbRetailerTerms
import com.faire.settings.SettingsMutator
import com.faire.shipments.FreeShippingService
import com.faire.shipments.RealFreeShippingService
import com.faire.test.BackendComponentTestRule
import com.faire.test.FaireTestRule
import com.faire.users.DbAccountUser
import com.faire.users.DbUser
import com.faire.users.RetailerDbSeeder
import com.faire.users.retailerToken
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.INSIDER)
internal class InsiderTrialNuxPdpBannerTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .addModules(
            MoneyModule,
            FakeFaireDirectBenefitsModule,
            InsiderCoreContentModule,
            InsiderTrialNuxPdpBannerTestModule,
        )
        .withEntities(
            DbAccountUser::class,
            DbMembership::class,
            DbRetailer::class,
            DbRetailerMarketingSetting::class,
            DbRetailerStore::class,
            DbRetailerTerms::class,
            DbRetailerVerification::class,
            DbUser::class,
        )
        .withClassUnderTest(
            RealPdpShippingAndReturnPoliciesSectionService::class,
            RealFreeShippingService::class,
        )
        .withAdditionalDependencies(
            CoreInsiderNuxService::class,
            FreeShippingService.DataLoader::class,
            MembershipDbSeeder::class,
            RetailerDbSeeder::class,
        )
        .build()

    @Inject private lateinit var clock: TestClock
    @Inject private lateinit var settingsMutator: SettingsMutator
    @Inject private lateinit var sessionDataProvider: TestSessionDataProvider
    @Inject private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider
    @Inject private lateinit var coreInsiderBenefitService: FakeCoreInsiderBenefitService
    @Inject private lateinit var membershipDbSeeder: MembershipDbSeeder
    @Inject private lateinit var retailerDbSeeder: RetailerDbSeeder
    @Inject private lateinit var sectionService: RealPdpShippingAndReturnPoliciesSectionService

    private lateinit var retailer: Retailer

    private val thresholdBrandToken = Token.generate<BRAND>()
    private val nonInsiderBrandToken = Token.generate<BRAND>()

    private val thresholdBrand = Brand(token = thresholdBrandToken.id, name = "Threshold Brand")
    private val nonInsiderBrand = Brand(token = nonInsiderBrandToken.id, name = "Non Insider Brand")

    @Before
    fun setUp() {
        retailer = retailerDbSeeder.seed()
        sessionDataProvider.setRetailerUser(retailer.retailerToken())
        coreInsiderBenefitService.setBrandBenefits(
            thresholdBrandToken,
            ApplicableMembershipBenefits(
                benefits = listOf(INSIDER_FREE_SHIPPING_WITH_THRESHOLD),
                minimumOrderAmount = moneyOf(300_00L, USD),
            ),
        )
    }

    @Test
    fun `treatment trialing retailer sees trial NUX banner and no Insider label`() {
        val trialingRetailer = trialingRetailer(daysRemaining = 5)

        val response = generatePromoMessages(trialingRetailer)

        assertTrialNuxBanner(response, expectedDays = 5)
    }

    @Test
    fun `treatment trialing retailer on the last day sees the 1-day-left banner`() {
        val trialingRetailer = trialingRetailer(daysRemaining = 0)

        val response = generatePromoMessages(trialingRetailer)

        assertTrialNuxBanner(response, expectedDays = 1)
    }

    @Test
    fun `treatment active retailer keeps existing Insider label`() {
        val activeRetailer = retailerWithMembership(state = Membership.State.ACTIVE)
        settingsMutator.writeSingleValue(INSIDER_NUX_XP_260508, true)

        val response = generatePromoMessages(activeRetailer)

        assertThat(response.promoMessages).noneMatch { it.type == INSIDER_UPSELL }
        assertThat(response.insiderLabel?.text).isEqualTo("Free shipping over $300 with Insider")
    }

    @Test
    fun `control trialing retailer keeps existing Insider label`() {
        val trialingRetailer = trialingRetailer(
            daysRemaining = 5,
            experimentEnabled = false,
        )

        val response = generatePromoMessages(trialingRetailer)

        assertThat(response.promoMessages).noneMatch { it.type == INSIDER_UPSELL }
        assertThat(response.insiderLabel?.text).isEqualTo("Free shipping over $300 with Insider")
    }

    @Test
    fun `mobile app trialing retailer sees trial NUX banner`() {
        val trialingRetailer = trialingRetailer(daysRemaining = 5)

        val response = actionScopedRequestInformationProvider.asMobileClient(
            appOs = APP_OS_IOS,
            enterActionScope = true,
        ) {
            generatePromoMessagesInScope(trialingRetailer)
        }
        assertTrialNuxBanner(response, expectedDays = 5)
    }

    @Test
    fun `mobile web trialing retailer sees trial NUX banner`() {
        val trialingRetailer = trialingRetailer(daysRemaining = 5)

        val response = actionScopedRequestInformationProvider.withRequestInformationOverride(
            userAgent = UserAgent.from(IPHONE_SAFARI_USER_AGENT),
            enterActionScope = true,
        ) {
            generatePromoMessagesInScope(trialingRetailer)
        }
        assertTrialNuxBanner(response, expectedDays = 5)
    }

    @Test
    fun `eligible non-member retailer is unchanged when treatment is on`() {
        settingsMutator.writeSingleValue(INSIDER_NUX_XP_260508, true)

        val response = generatePromoMessages(requestRetailer = retailer)
        val banner = response.promoMessages.single { it.type == INSIDER_UPSELL }

        assertThat(banner).isEqualTo(existingInsiderUpsell)
        assertThat(response.insiderLabel).isNull()
    }

    @Test
    fun `trialing retailer sees no Insider surface when brand has no Insider benefits`() {
        val trialingRetailer = trialingRetailer(daysRemaining = 5)

        val response = generatePromoMessages(
            requestRetailer = trialingRetailer,
            brand = nonInsiderBrand,
        )

        assertThat(response.promoMessages).noneMatch { it.type == INSIDER_UPSELL }
        assertThat(response.insiderLabel).isNull()
    }

    @Test
    fun `the universal terms first-order row reaches the response`() {
        val universalTermsRow = InformationMessage(
            type = TERMS_AND_FREE_RETURNS_ON_FIRST_ORDER,
            text = "90 days to pay and free returns on first order",
            style = InformationMessage.Style.REGULAR,
            position = InformationMessage.Position.BOTTOM,
        )

        val response = generatePromoMessages(requestRetailer = retailer, promoMessages = listOf(universalTermsRow))

        assertThat(response.promoMessages).containsExactly(universalTermsRow)
    }

    private fun assertTrialNuxBanner(
        response: ProductPromoMessagesResponse,
        expectedDays: Int,
    ) {
        val banner = response.promoMessages.single { it.type == INSIDER_UPSELL }
        val daysLeft = if (expectedDays == 1) "1 day" else "$expectedDays days"

        assertThat(banner.messagePrefix).isEqualTo("Free shipping over $300")
        assertThat(banner.text).isEqualTo("with your Insider membership! $daysLeft left in your trial")
        assertThat(response.insiderLabel).isNull()
    }

    private fun trialingRetailer(
        daysRemaining: Int,
        experimentEnabled: Boolean = true,
    ): Retailer {
        val trialingRetailer = retailerWithMembership(state = Membership.State.TRIALING)
        clock.setNow(trialingRetailer.memberships.single().currentPeriodEndAt!!.toDateTime().minusDays(daysRemaining))
        settingsMutator.writeSingleValue(INSIDER_NUX_XP_260508, experimentEnabled)
        return trialingRetailer
    }

    private fun retailerWithMembership(state: Membership.State): Retailer {
        val membershipToken = membershipDbSeeder.seed(
            retailerToken = retailer.retailerToken(),
            state = state,
        )
        return retailerDbSeeder.attachMembership(retailer.retailerToken(), membershipToken)
    }

    private fun generatePromoMessages(
        requestRetailer: Retailer,
        brand: Brand = thresholdBrand,
        promoMessages: List<InformationMessage> = listOf(existingInsiderUpsell),
    ): ProductPromoMessagesResponse {
        return actionScopedRequestInformationProvider.enteringActionScope {
            generatePromoMessagesInScope(
                requestRetailer = requestRetailer,
                brand = brand,
                promoMessages = promoMessages,
            )
        }
    }

    private fun generatePromoMessagesInScope(
        requestRetailer: Retailer,
        brand: Brand = thresholdBrand,
        promoMessages: List<InformationMessage> = listOf(existingInsiderUpsell),
    ): ProductPromoMessagesResponse = sectionService.generateProductPromoMessagesResponse(
        retailer = requestRetailer,
        brand = brand,
        promoMessages = promoMessages,
        importShipmentInfo = null,
        brandMinimum = null,
    )
}

private const val IPHONE_SAFARI_USER_AGENT =
    "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1"
private val existingInsiderUpsell = InformationMessage(
    type = INSIDER_UPSELL,
    text = "Free shipping over $300 with Insider",
)
