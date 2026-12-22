package com.faire.layout.homepage

import com.faire.brand.reviews.recommendations.ReviewRecommendationRequestType.MOBILE_HOMEPAGE_BANNER
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.layout.LayoutServiceSetting.MIGRATE_BRAND_REVIEW_MOBILE_HOMEPAGE_BANNER_RECOMMENDER_260627
import com.faire.layout.OnClickEventNames
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponents
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.BrandReviewBannerComponent
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.DismissAction
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.Image
import com.faire.proto.data.Opacity
import com.faire.proto.data.Radius
import com.faire.proto.data.Spacing
import com.faire.proto.data.UserMilestone.RetailerMilestone.BRAND_REVIEW_SUGGESTION_MOBILE_BANNER_SEEN
import com.faire.proto.slate.foundations.Color
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertAll
import java.util.concurrent.TimeUnit.DAYS
import java.util.concurrent.TimeUnit.MINUTES
import java.util.concurrent.TimeUnit.SECONDS
import kotlin.reflect.jvm.jvmName

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
@MiskTest(startService = true)
internal class BrandReviewMobileHomepageBannerRecommenderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester

    private lateinit var brandToken: String
    private lateinit var brandOrderToken: Token<TokenType.BRAND_ORDER>

    @BeforeEach
    fun setUp() {
        // requests are from mobile
        actionScopedRequestInformationProvider.withRequestInformationOverride(
            headers = mapOf("X-IF-APP-OS" to "iOS"),
            resetRequestInformation = false,
        ) {}

        retailerUser = retailerUserTesterFactory.create()

        val brand = testSetupHelper.createBrand()
        brandToken = brand.token.id
        val product = testSetupHelper.createProductForBrand(brand.token)

        val brandOrder = testSetupHelper.createBrandOrder(
            retailerToken = retailerUser.token,
            brandToken = brand.token,
            state = BrandOrder.State.DELIVERED,
            deliveredAt = clock.currentDateTime(),
        )
        brandOrderToken = brandOrder.token
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `recommends an order that has been delivered 8 days ago`() {
        clock.advance(7, DAYS) // See [BrandReviewSuggester] for window

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        assertThat(
            retailerUser.getHomepageSDUIViewLayout().getComponents(),
        ).noneMatch { it.loggingData?.componentName == OnClickEventNames.BRAND_REVIEW_REQUESTS }

        clock.advance(1, DAYS)
        clock.advance(1, SECONDS) // 8 days after delivery

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        assertThat(
            retailerUser.getHomepageSDUIViewLayout().getComponents(),
        ).anyMatch { it.loggingData?.componentName == OnClickEventNames.BRAND_REVIEW_REQUESTS }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `recommends an order that has been delivered after 30 days ago`() {
        clock.advance(29, DAYS) // See [BrandReviewSuggester] for window

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        assertThat(
            retailerUser.getHomepageSDUIViewLayout().getComponents(),
        ).anyMatch { it.loggingData?.componentName == OnClickEventNames.BRAND_REVIEW_REQUESTS }

        clock.advance(1, DAYS)
        clock.advance(1, SECONDS)

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        assertThat(
            retailerUser.getHomepageSDUIViewLayout().getComponents(),
        ).noneMatch { it.loggingData?.componentName == OnClickEventNames.BRAND_REVIEW_REQUESTS }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `shows banner from SDUI path when migration setting is enabled`() {
        clock.advance(7, DAYS)
        clock.advance(1, DAYS)
        clock.advance(1, SECONDS)

        settingsMutator.writeSingleValue(MIGRATE_BRAND_REVIEW_MOBILE_HOMEPAGE_BANNER_RECOMMENDER_260627, true)
        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)

        assertThat(
            retailerUser.getHomepageSDUIViewLayout().getComponents(),
        ).anyMatch { it.loggingData?.componentType == BrandReviewBannerComponent::class.jvmName }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `check that LayoutElement is correctly converted to a BrandReviewBannerComponent`() {
        val brand2 = testSetupHelper.createBrand()
        val product2 = testSetupHelper.createProductForBrand(
            brand2.token,
            images = listOf(
                Image(type = Image.Type.PRODUCT, url = "https://example.com/one.jpg"),
                Image(type = Image.Type.PRODUCT, url = "https://example.com/two.jpg"),
                Image(type = Image.Type.PRODUCT, url = "https://example.com/three.jpg"),
                Image(type = Image.Type.PRODUCT, url = "https://example.com/four.jpg"),
                Image(type = Image.Type.PRODUCT, url = "https://example.com/five.jpg"),
                Image(type = Image.Type.PRODUCT, url = "https://example.com/six.jpg"),
            ),
        )

        val brandOrder2 = testSetupHelper.createBrandOrder(
            retailerToken = retailerUser.token,
            brandToken = brand2.token,
            state = BrandOrder.State.DELIVERED,
            deliveredAt = clock.currentDateTime().plusMinutes(1),
        )
        val brandOrderToken2 = brandOrder2.token.id

        clock.advance(9, DAYS) // See [BrandReviewSuggester] for window

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        val firstLayoutComponent = retailerUser
            .getHomepageSDUIViewLayout()
            .getComponents()
            .singleOrNull { it.loggingData?.componentType == BrandReviewBannerComponent::class.jvmName }

        assertThat(firstLayoutComponent?.brandReviewBannerComponent!!.onClick.first().navigate!!.link).contains(
            brandOrderToken2,
        )

        val components = retailerUser.getHomepageSDUIViewLayout().getComponents()
        val brandReviewBanner = components.first { it.loggingData?.componentType == BrandReviewBannerComponent::class.jvmName }

        with(brandReviewBanner.brandReviewBannerComponent!!) {
            val productImages = images.mapNotNullToSet { it.image?.token }
            assertThat(productImages).isSubsetOf(
                product2.images.mapNotNullToSet { it.token },
            )
            assertThat(images).hasSizeLessThanOrEqualTo(5)
            assertAll(
                images.mapNotNullToSet { imageElement ->
                    {
                        assertThat(imageElement.image?.width).isEqualTo(48)
                        assertThat(imageElement.image?.height).isEqualTo(48)
                        assertThat(imageElement.overlay?.color).isEqualTo(ColorTokenKey.CORE_SURFACE_ENABLED)
                        assertThat(imageElement.overlay?.opacity).isEqualTo(Opacity.OPACITY_5)
                        assertThat(imageElement.cornerRadius).isEqualTo(Radius.RADIUS_S)
                    }
                },
            )

            assertThat(title?.text).isEqualTo("How was your order with ${brand2.name}?")
            assertThat(title?.style?.color).isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY)

            assertThat(onClick).hasSize(2)
            assertThat(onClick.first().navigate?.link).contains(brandOrderToken2)
            assertThat(onClick.last().dismiss).isEqualTo(DismissAction())

            assertThat(reviewLinks).hasSize(5)
            for (index in 1..5) {
                val reviewLink = reviewLinks[index - 1]
                assertThat(reviewLink.rating).isEqualTo(index)
                assertThat(reviewLink.icon?.type).isEqualTo(FaireIcon.Type.STAR)
                assertThat(reviewLink.onClick).hasSize(2)
                assertThat(reviewLink.onClick.first().navigate?.link).contains(brandOrderToken2)
                assertThat(reviewLink.onClick.last().dismiss).isEqualTo(DismissAction())
            }

            assertThat(style?.backgroundServerColor?.slateColor).isEqualTo(Color.SURFACE_PRIMARY)
            assertThat(style?.backgroundColor).isEqualTo(ColorTokenKey.CORE_BACKGROUND_PRIMARY)
            assertThat(style?.cornerRadius).isEqualTo(Radius.RADIUS_M)
        }

        assertThat(brandReviewBanner.style?.horizontalSpacing).isEqualTo(Spacing.R)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `does not show banner if it has been seen three times`() {
        clock.advance(9, DAYS) // See [BrandReviewSuggester] for window

        assertThat(
            retailerUser.getHomepageSDUIViewLayout().getComponents(),
        ).anyMatch { it.loggingData?.componentName == OnClickEventNames.BRAND_REVIEW_REQUESTS }

        // Simulate that brand order has been sent to the retailer (normally done by the backend service)
        testSetupHelper.createBrandReviewRecommendationRequest(
            retailerToken = retailerUser.token,
            brandOrderToken = brandOrderToken,
            type = MOBILE_HOMEPAGE_BANNER,
        )

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        // Look at the banner three times
        testSetupHelper.createUserMilestone(
            userToken = retailerUser.getBasicUser().token!!.toToken(),
            retailerMilestone = BRAND_REVIEW_SUGGESTION_MOBILE_BANNER_SEEN,
            count = 3L,
        )

        assertThat(
            retailerUser.getHomepageSDUIViewLayout().getComponents(),
        ).noneMatch { it.loggingData?.componentName == OnClickEventNames.BRAND_REVIEW_REQUESTS }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `does not show banner if brand order has was reviewed`() {
        clock.advance(9, DAYS) // See [BrandReviewSuggester] for window

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        assertThat(
            retailerUser.getHomepageSDUIViewLayout().getComponents(),
        ).anyMatch { it.loggingData?.componentName == OnClickEventNames.BRAND_REVIEW_REQUESTS }

        testSetupHelper.createBrandReview(
            brandToken = brandToken.toToken(),
            retailerToken = retailerUser.token,
            brandOrderToken = brandOrderToken,
        )

        assertThat(
            retailerUser.getHomepageSDUIViewLayout().getComponents(),
        ).noneMatch { it.loggingData?.componentName == OnClickEventNames.BRAND_REVIEW_REQUESTS }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `does not show banner if brand order has delivered later than 30 days ago`() {
        clock.advance(29, DAYS) // See [BrandReviewSuggester] for window

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        assertThat(
            retailerUser.getHomepageSDUIViewLayout().getComponents(),
        ).anyMatch { it.loggingData?.componentName == OnClickEventNames.BRAND_REVIEW_REQUESTS }

        clock.advance(1, DAYS)
        clock.advance(1, SECONDS)

        assertThat(
            retailerUser.getHomepageSDUIViewLayout().getComponents(),
        ).noneMatch { it.loggingData?.componentName == OnClickEventNames.BRAND_REVIEW_REQUESTS }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `recommend a new order if it has been 7 days since banner was reviewed`() {
        // Create two orders, the second one should be recommended since it was delivered last
        val brand2 = testSetupHelper.createBrand()
        testSetupHelper.createProductForBrand(brand2.token)

        val brandOrder2 = testSetupHelper.createBrandOrder(
            retailerToken = retailerUser.token,
            brandToken = brand2.token,
            state = BrandOrder.State.DELIVERED,
            deliveredAt = clock.currentDateTime().plusMinutes(1),
        )
        val brandOrderTokenTwo = brandOrder2.token.id

        clock.advance(9, DAYS) // See [BrandReviewSuggester] for window

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        var layoutComponent = retailerUser
            .getHomepageSDUIViewLayout()
            .getComponents()
            .singleOrNull { it.loggingData?.componentType == BrandReviewBannerComponent::class.jvmName }

        // Check that the banner is showing the second order, since it was delivered last
        assertThat(layoutComponent!!.brandReviewBannerComponent!!.onClick.first().navigate!!.link).contains(
            brandOrderTokenTwo,
        )

        // Simulate that order2 has been sent to the retailer (normally done by the backend service)
        testSetupHelper.createBrandReviewRecommendationRequest(
            retailerToken = retailerUser.token,
            brandOrderToken = brandOrder2.token,
            type = MOBILE_HOMEPAGE_BANNER,
        )

        // Look at the banner (this is done by the mobile client when the order is displayed)
        testSetupHelper.createUserMilestone(
            userToken = retailerUser.getBasicUser().token!!.toToken(),
            retailerMilestone = BRAND_REVIEW_SUGGESTION_MOBILE_BANNER_SEEN,
        )

        // Review the order to hide the banner
        testSetupHelper.createBrandReview(
            brandToken = brand2.token,
            retailerToken = retailerUser.token,
            brandOrderToken = brandOrder2.token,
        )

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        layoutComponent = retailerUser
            .getHomepageSDUIViewLayout()
            .getComponents()
            .singleOrNull { it.loggingData?.componentType == BrandReviewBannerComponent::class.jvmName }

        assertThat(layoutComponent).isNull()

        clock.advance(7, DAYS)
        clock.advance(1, MINUTES)

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        layoutComponent = retailerUser
            .getHomepageSDUIViewLayout()
            .getComponents()
            .singleOrNull { it.loggingData?.componentType == BrandReviewBannerComponent::class.jvmName }

        assertThat(layoutComponent!!.brandReviewBannerComponent!!.onClick.first().navigate!!.link).contains(
            brandOrderToken.id,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `recommend a new order if it has been 7 days since banner was seen 3 times`() {
        // Create two orders, the second one should be recommended since it was delivered last
        val brand2 = testSetupHelper.createBrand()
        testSetupHelper.createProductForBrand(brand2.token)

        val brandOrder2 = testSetupHelper.createBrandOrder(
            retailerToken = retailerUser.token,
            brandToken = brand2.token,
            state = BrandOrder.State.DELIVERED,
            deliveredAt = clock.currentDateTime().plusMinutes(1),
        )
        val brandOrderTokenTwo = brandOrder2.token.id

        clock.advance(9, DAYS) // See [BrandReviewSuggester] for window

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        var layoutComponent = retailerUser
            .getHomepageSDUIViewLayout()
            .getComponents()
            .singleOrNull { it.loggingData?.componentType == BrandReviewBannerComponent::class.jvmName }

        // Check that the banner is showing the second order, since it was delivered last
        assertThat(layoutComponent!!.brandReviewBannerComponent!!.onClick.first().navigate!!.link).contains(
            brandOrderTokenTwo,
        )

        // Simulate that order2 has been sent to the retailer (normally done by the backend service)
        testSetupHelper.createBrandReviewRecommendationRequest(
            retailerToken = retailerUser.token,
            brandOrderToken = brandOrder2.token,
            type = MOBILE_HOMEPAGE_BANNER,
        )

        // Look at the banner 3 times to hide it
        testSetupHelper.createUserMilestone(
            userToken = retailerUser.getBasicUser().token!!.toToken(),
            retailerMilestone = BRAND_REVIEW_SUGGESTION_MOBILE_BANNER_SEEN,
            count = 3L,
        )

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        layoutComponent = retailerUser
            .getHomepageSDUIViewLayout()
            .getComponents()
            .singleOrNull { it.loggingData?.componentType == BrandReviewBannerComponent::class.jvmName }

        assertThat(layoutComponent).isNull() // Banner should be hidden

        clock.advance(7, DAYS)
        clock.advance(1, SECONDS)

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        // Simulate the milestone count reset that happens in production via the UserMilestoneActionEvent chain
        testSetupHelper.createUserMilestone(
            userToken = retailerUser.getBasicUser().token!!.toToken(),
            retailerMilestone = BRAND_REVIEW_SUGGESTION_MOBILE_BANNER_SEEN,
            count = 0L,
        )
        layoutComponent = retailerUser
            .getHomepageSDUIViewLayout()
            .getComponents()
            .singleOrNull { it.loggingData?.componentType == BrandReviewBannerComponent::class.jvmName }

        assertThat(layoutComponent!!.brandReviewBannerComponent!!.onClick.first().navigate!!.link).contains(
            brandOrderToken.id,
        ) // Banner should show the first order
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `does not show banner if retailer is in cooldown even when a new banner is generated`() {
        clock.advance(9, DAYS) // See [BrandReviewSuggester] for window

        // Retailer has already hit the per-banner view cap recently — within the cooldown window —
        // even though no rate-limiter pin exists yet (e.g., post-cutover to the layout-owned table).
        // updateOrRemoveElement must hide the banner regardless of isNewBanner being true.
        testSetupHelper.createUserMilestone(
            userToken = retailerUser.getBasicUser().token!!.toToken(),
            retailerMilestone = BRAND_REVIEW_SUGGESTION_MOBILE_BANNER_SEEN,
            count = 3L,
        )

        testSetupHelper.refreshHomepageForRetailer(retailerUser.token)
        assertThat(
            retailerUser.getHomepageSDUIViewLayout().getComponents(),
        ).noneMatch { it.loggingData?.componentName == OnClickEventNames.BRAND_REVIEW_REQUESTS }
    }
}
