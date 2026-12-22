package com.faire.layout.homepage

import com.faire.common.DateTimes.EASTERN_TIMEZONE
import com.faire.common.Token
import com.faire.common.TokenType.GROW_WITH_FAIRE_ENROLMENT
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.OnClickEventNames.GROW_WITH_FAIRE_HOMEPAGE_BANNER
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponentsByName
import com.faire.layout.users.RetailerUserTester
import com.faire.orders.brand_orders.CoreBrandOrderSetting.HOLIDAY_SPEND_CHALLENGE_ASYNC_ENABLED_250815
import com.faire.orders.brand_orders.CoreBrandOrderSetting.HOLIDAY_SPEND_CHALLENGE_ENABLED_250807
import com.faire.orders.events.GrowWithFaireEnrolmentEvent
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.Component
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.WebClientSize
import com.faire.settings.SettingsMutator
import com.faire.vendor.amazon.dynamodb.DynamoDBKey
import com.faire.vendor.amazon.dynamodb.DynamoDBKeySchema
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import com.faire.vendor.amazon.dynamodb.FaireDynamoDBClient
import com.faire.vendor.amazon.dynamodb.recreateTable
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val CHALLENGE_START = DateTime(2025, 10, 1, 0, 0, 0, EASTERN_TIMEZONE)
private val CHALLENGE_END = DateTime(2025, 12, 31, 23, 59, 59, EASTERN_TIMEZONE)
private const val TARGET_SPEND_MINOR = 2500000L

@MiskTest(startService = true)
@TagProductArea(ProductArea.GROW_WITH_FAIRE)
internal class GrowWithFaireHomepageRecommenderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var dynamoDBTableFactory: DynamoDBTableFactory

    @Inject
    private lateinit var dynamoDBClient: FaireDynamoDBClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    private lateinit var retailerUser: RetailerUserTester

    private fun bannerForMobile(components: List<Component>): Component? {
        return components.firstOrNull { it.viewports == listOf(WebClientSize.MOBILE) }
    }

    private fun bannerForDesktopAndXlarge(components: List<Component>): Component? {
        return components.firstOrNull {
            it.viewports == listOf(WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP)
        }
    }

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
        testSetupHelper.createUser(
            retailerToken = retailerUser.token,
            userToken = retailerUser.getBasicUser().token!!.toToken(),
            firstName = "Test",
        )

        dynamoDBTableFactory.recreateTable(
            tableName = "gwf_holiday_spend_challenge_target",
            key = DynamoDBKeySchema(partitionKeyName = "retailer_token"),
        )

        dynamoDBClient.putItem(
            tableName = "gwf_holiday_spend_challenge_target",
            key = DynamoDBKey(partition = "retailer_token" to retailerUser.token.id),
            attributes = mapOf("spend_target_usd_minor" to TARGET_SPEND_MINOR.toString()),
        )
    }

    private fun enrolRetailer() {
        eventBus.simulatePublish(
            GrowWithFaireEnrolmentEvent(
                token = Token.generate<GROW_WITH_FAIRE_ENROLMENT>(),
                version = 1L,
                retailerToken = retailerUser.token,
                active = true,
                targetSpendMinor = TARGET_SPEND_MINOR,
                currentSpendMinor = 0L,
                periodStart = CHALLENGE_START,
                periodEnd = CHALLENGE_END,
                enrolledAt = clock.currentDateTime(),
                lastTipSeen = null,
            ),
        )
    }

    @Test
    fun `grow with Faire banner shows during holiday spend challenge`() {
        clock.setNow(DateTime(2025, 10, 2, 0, 0, 0, EASTERN_TIMEZONE))

        val bannerComponents = retailerUser.getHomepageSDUIViewLayout()
            .getComponentsByName(GROW_WITH_FAIRE_HOMEPAGE_BANNER)
        assertThat(bannerComponents).isNotEmpty()
    }

    @Test
    fun `the three viewport-gated banners lead the homepage's top section, each required for interactivity`() {
        clock.setNow(DateTime(2025, 10, 2, 0, 0, 0, EASTERN_TIMEZONE))

        val topSection = retailerUser.getHomepageSDUIViewLayout().content.first().layoutSection!!

        assertThat(topSection.components.take(3).map { it.loggingData?.componentName to it.viewports }).containsExactly(
            GROW_WITH_FAIRE_HOMEPAGE_BANNER to listOf(WebClientSize.MOBILE),
            GROW_WITH_FAIRE_HOMEPAGE_BANNER to listOf(WebClientSize.TABLET),
            GROW_WITH_FAIRE_HOMEPAGE_BANNER to listOf(WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP),
        )
        assertThat(topSection.components.take(3).map { it.isRequiredForInteractivity }).containsOnly(true)
    }

    @Test
    fun `grow with Faire banner does not show before the holiday spend challenge`() {
        clock.setNow(DateTime(2025, 9, 25, 0, 0, 0, EASTERN_TIMEZONE))

        val bannerComponents = retailerUser.getHomepageSDUIViewLayout()
            .getComponentsByName(GROW_WITH_FAIRE_HOMEPAGE_BANNER)
        assertThat(bannerComponents).isEmpty()
    }

    @Test
    fun `grow with Faire banner does not show after the holiday spend challenge`() {
        clock.setNow(DateTime(2026, 1, 2, 0, 0, 0, EASTERN_TIMEZONE))

        val bannerComponents = retailerUser.getHomepageSDUIViewLayout()
            .getComponentsByName(GROW_WITH_FAIRE_HOMEPAGE_BANNER)
        assertThat(bannerComponents).isEmpty()
    }

    @Test
    fun `grow with Faire banner does not show after the holiday spend challenge even if it was last computed during the challenge`() {
        clock.setNow(DateTime(2025, 10, 2, 0, 0, 0, EASTERN_TIMEZONE))

        val bannerComponentsDuringChallenge = retailerUser.getHomepageSDUIViewLayout()
            .getComponentsByName(GROW_WITH_FAIRE_HOMEPAGE_BANNER)
        assertThat(bannerComponentsDuringChallenge).isNotEmpty()

        clock.setNow(DateTime(2026, 1, 2, 0, 0, 0, EASTERN_TIMEZONE))

        val bannerComponentsAfterChallenge = retailerUser.getHomepageSDUIViewLayout()
            .getComponentsByName(GROW_WITH_FAIRE_HOMEPAGE_BANNER)
        assertThat(bannerComponentsAfterChallenge).isEmpty()
    }

    @Test
    fun `grow with Faire banner does not show after the enrolment period if the retailer is not enrolled`() {
        clock.setNow(DateTime(2025, 10, 20, 0, 0, 0, EASTERN_TIMEZONE))

        val bannerComponents = retailerUser.getHomepageSDUIViewLayout()
            .getComponentsByName(GROW_WITH_FAIRE_HOMEPAGE_BANNER)
        assertThat(bannerComponents).isEmpty()
    }

    @Test
    fun `grow with Faire banner does not show if async setting is disabled`() {
        clock.setNow(DateTime(2025, 10, 2, 0, 0, 0, EASTERN_TIMEZONE))
        settingsMutator.writeSingleValue(HOLIDAY_SPEND_CHALLENGE_ASYNC_ENABLED_250815, false)

        val bannerComponents = retailerUser.getHomepageSDUIViewLayout()
            .getComponentsByName(GROW_WITH_FAIRE_HOMEPAGE_BANNER)
        assertThat(bannerComponents).isEmpty()
    }

    @Test
    fun `grow with Faire banner does not show if main setting is disabled`() {
        clock.setNow(DateTime(2025, 10, 2, 0, 0, 0, EASTERN_TIMEZONE))
        settingsMutator.writeSingleValue(HOLIDAY_SPEND_CHALLENGE_ENABLED_250807, false)

        val bannerComponents = retailerUser.getHomepageSDUIViewLayout()
            .getComponentsByName(GROW_WITH_FAIRE_HOMEPAGE_BANNER)
        assertThat(bannerComponents).isEmpty()
    }

    @Test
    fun `grow with Faire banner shows correct content pre-enrolment`() {
        clock.setNow(DateTime(2025, 10, 2, 0, 0, 0, EASTERN_TIMEZONE))

        val bannerComponents = retailerUser.getHomepageSDUIViewLayout()
            .getComponentsByName(GROW_WITH_FAIRE_HOMEPAGE_BANNER)
        assertThat(bannerComponents).hasSize(3)

        val desktopComponent = bannerForDesktopAndXlarge(bannerComponents)
        assertThat(desktopComponent).isNotNull()

        with(desktopComponent!!) {
            assertBaseComponent(this)
            assertBannerComponent(
                growWithFaireBannerComponent = growWithFaireBannerComponent,
                enrolled = false,
            )
            assertBannerTagline(
                growWithFaireBannerComponent!!,
                desktopContent = null,
                mobileContent = "Offer: 5% back sitewide",
            )
            assertBannerTitle(
                growWithFaireBannerComponent,
                webContent = "You’re eligible to earn over $1,250 in Faire credits.",
                mobileContent = "You’re eligible to earn over $1,250 in Faire credits.",
                webTextStyleType = TextStyleType.DISPLAY_S_SERIF,
                mobileTextStyleType = TextStyleType.SECTION_HEADER,
            )
            assertBannerSubtitle(
                growWithFaireBannerComponent = growWithFaireBannerComponent!!,
                firstContentSegment = "Join the challenge today—every purchase on Faire will get you " +
                    "closer to your reward. ",
                secondContentSegment = "Claim offer by Oct 15.",
            )
            assertPrimaryButton(
                growWithFaireBannerComponent = growWithFaireBannerComponent!!,
                content = "See offer details",
                link = "https://www.faire.com/sitewide-offer",
                variant = ButtonUIElement.ButtonVariant.PRIMARY,
                size = ButtonUIElement.ButtonSize.MEDIUM,
            )
            assertTertiaryButton(
                growWithFaireBannerComponent = growWithFaireBannerComponent!!,
                content = null,
                expectedLink = null,
            )
            assertImagesForDesktopAndMobile(
                responsiveImage = growWithFaireBannerComponent!!.primaryHeroImage!!,
                desktopUrl = "https://cdn.faire.com/fastly/a6e956f93d875cd7684f32e772e6c61a71808135ee56e0838909f0fac9a86c84.png",
                desktopWidth = 450,
                desktopHeight = 316,
                tabletUrl = "https://cdn.faire.com/fastly/469558d3348e1c05f40317c62506dd521f5821d366131056add266c951bba535.png",
                tabletWidth = 425,
                tabletHeight = 292,
            )
            assertImageForTabletAndAbove(
                responsiveImage = growWithFaireBannerComponent!!.secondaryHeroImage,
                url = null,
                width = null,
                height = null,
            )
        }
    }

    @Test
    fun `grow with Faire banner does not show when the retailer is enrolled`() {
        clock.setNow(DateTime(2025, 10, 2, 0, 0, 0, EASTERN_TIMEZONE))
        enrolRetailer()

        val bannerComponents = retailerUser.getHomepageSDUIViewLayout()
            .getComponentsByName(GROW_WITH_FAIRE_HOMEPAGE_BANNER)
        assertThat(bannerComponents).isEmpty()
    }

    @Test
    fun `grow with Faire banner does not show after the retailer enrolls`() {
        clock.setNow(DateTime(2025, 10, 2, 0, 0, 0, EASTERN_TIMEZONE))

        val bannerComponentsBeforeEnrolment = retailerUser.getHomepageSDUIViewLayout()
            .getComponentsByName(GROW_WITH_FAIRE_HOMEPAGE_BANNER)
        assertThat(bannerComponentsBeforeEnrolment).isNotEmpty()

        enrolRetailer()

        val bannerComponentsAfterEnrolment = retailerUser.getHomepageSDUIViewLayout()
            .getComponentsByName(GROW_WITH_FAIRE_HOMEPAGE_BANNER)
        assertThat(bannerComponentsAfterEnrolment).isEmpty()
    }

    @Test
    fun `grow with Faire banner (pre-enrollment state) shows viewport-specific primary button sizes`() {
        clock.setNow(DateTime(2025, 10, 2, 0, 0, 0, EASTERN_TIMEZONE))

        val bannerComponents = retailerUser.getHomepageSDUIViewLayout()
            .getComponentsByName(GROW_WITH_FAIRE_HOMEPAGE_BANNER)
        assertThat(bannerComponents).hasSize(3)

        val mobileComponent = bannerForMobile(bannerComponents)
        assertThat(mobileComponent).isNotNull()

        val desktopComponent = bannerForDesktopAndXlarge(bannerComponents)
        assertThat(desktopComponent).isNotNull()

        with(mobileComponent!!.growWithFaireBannerComponent!!) {
            assertPrimaryButton(
                growWithFaireBannerComponent = this,
                content = "See offer details",
                link = "https://www.faire.com/sitewide-offer",
                variant = ButtonUIElement.ButtonVariant.PRIMARY,
                size = ButtonUIElement.ButtonSize.SMALL,
            )
        }

        with(desktopComponent!!.growWithFaireBannerComponent!!) {
            assertPrimaryButton(
                growWithFaireBannerComponent = this,
                content = "See offer details",
                link = "https://www.faire.com/sitewide-offer",
                variant = ButtonUIElement.ButtonVariant.PRIMARY,
                size = ButtonUIElement.ButtonSize.MEDIUM,
            )
        }
    }

    @Test
    fun `grow with Faire banner logs an error if the user has no spend target`() {
        clock.setNow(DateTime(2025, 10, 2, 0, 0, 0, EASTERN_TIMEZONE))
        dynamoDBClient.deleteItem(
            tableName = "gwf_holiday_spend_challenge_target",
            key = DynamoDBKey(partition = "retailer_token" to retailerUser.token.id),
        )

        val bannerComponents = retailerUser.getHomepageSDUIViewLayout()
            .getComponentsByName(GROW_WITH_FAIRE_HOMEPAGE_BANNER)
        assertThat(bannerComponents).isEmpty()

        assertThat(
            TestErrorAppender.takeLastMessageContaining(
                "Expected grow with faire details for ${retailerUser.token}",
            ),
        ).isNotNull()
    }
}
