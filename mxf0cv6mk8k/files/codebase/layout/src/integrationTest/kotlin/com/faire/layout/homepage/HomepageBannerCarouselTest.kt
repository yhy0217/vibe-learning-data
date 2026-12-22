package com.faire.layout.homepage

import com.faire.common.toToken
import com.faire.conductor.FakeInternalConductorServiceApi
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.e2e.EndToEndTesting
import com.faire.internal_service.GetConductorComponentsBySurfaceResponse
import com.faire.layout.OnClickEventNames.HOMEPAGE_BANNER_CAROUSEL
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponentByName
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.conductor.FeatureName
import com.faire.proto.data.Action
import com.faire.proto.data.ConductorComponent
import com.faire.proto.data.ConductorSurface
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.HomepageBannerCarouselComponent
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.ServerColor
import com.faire.proto.data.Spacing
import com.faire.secret_config_vars.CoreSecretConfigKey
import com.faire.test.LogLevel
import com.faire.test.RunJobs
import com.faire.test.WithLogLevel
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
@MiskTest(startService = true)
internal class HomepageBannerCarouselTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var internalConductorServiceApi: FakeInternalConductorServiceApi

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var secretConfigVars: FakeSecretConfigVars

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
        testSetupHelper.createUser(
            userToken = retailerUser.getBasicUser().token!!.toToken(),
            retailerToken = retailerUser.token,
        )
        internalConductorServiceApi.getComponentsBySurfaceResponse = twoItemCarouselResponse()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    @WithLogLevel(LogLevel.INFO)
    fun `does not show homepage banner carousel when fewer than 2 conductor components are available`() {
        internalConductorServiceApi.getComponentsBySurfaceResponse = oneItemCarouselResponse()

        val component = retailerUser.getHomepageSDUIViewLayout().getComponentByName(HOMEPAGE_BANNER_CAROUSEL)
        assertThat(component).isNull()

        val expectedLog = TestInfoAppender.takeLastMessageContaining("Conductor returned")
        assertThat(expectedLog).isNotNull()
        assertThat(expectedLog).isEqualTo("Conductor returned too few items for homepage banner carousel. Dropping: FIRST_ORDER_INCENTIVE")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `falls back to mock banner items for E2E auth when conductor returns no components`() {
        internalConductorServiceApi.getComponentsBySurfaceResponse =
            GetConductorComponentsBySurfaceResponse(components = listOf())
        val authToken = "e2e-testing"
        secretConfigVars.overrideSecret(CoreSecretConfigKey.E2E_AUTH_TOKEN, authToken)

        val component = actionScopedRequestInformationProvider.withRequestInformationOverride(
            headers = mapOf(EndToEndTesting.E2E_AUTH_HEADER to authToken),
        ) {
            retailerUser.getHomepageSDUIViewLayout().getComponentByName(HOMEPAGE_BANNER_CAROUSEL)
        }

        assertThat(component).isNotNull()
        val items = component!!.homepageBannerCarouselComponent!!.items
        assertThat(items.map { it.title }).containsExactly(
            "Everything you need this Father’s Day",
            "Buy on the go with the Faire app",
            "Work together, all in one place",
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `homepage banner carousel contains correct component structure on web`() {
        val component = retailerUser.getHomepageSDUIViewLayout().getComponentByName(HOMEPAGE_BANNER_CAROUSEL)!!

        assertThat(component.homepageBannerCarouselComponent).isNotNull()
        assertThat(component.style!!.responsiveHorizontalSpacing!!.tabletAndAbove).isEqualTo(Spacing.XXL)
        assertThat(component.style!!.contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `homepage banner carousel uses SPACING_NONE on mobile apps`() {
        val component = actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getHomepageSDUIViewLayout().getComponentByName(HOMEPAGE_BANNER_CAROUSEL)!!
        }

        assertThat(component.homepageBannerCarouselComponent).isNotNull()
        assertThat(component.style!!.responsiveHorizontalSpacing!!.tabletAndAbove).isEqualTo(Spacing.SPACING_NONE)
        assertThat(component.style!!.contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    @WithLogLevel(LogLevel.INFO)
    fun `collects items from conductor RPC response`() {
        internalConductorServiceApi.getComponentsBySurfaceResponse = GetConductorComponentsBySurfaceResponse(
            components = listOf(
                buildConductorComponent(
                    HomepageBannerCarouselComponent.HomepageBannerItem(
                        title = "Banner One",
                        buttonLabel = "Click Here",
                        backgroundColor = ServerColor(colorHexValue = "#FF0000"),
                        imageUrl = "https://cdn.faire.com/banner1-square.png",
                        wideImageUrl = "https://cdn.faire.com/banner1-16x9.png",
                    ),
                    featureName = FeatureName.SEASONAL_HUB,
                ),
                buildConductorComponent(
                    HomepageBannerCarouselComponent.HomepageBannerItem(
                        title = "Banner Two",
                        buttonLabel = "Learn More",
                        backgroundColor = ServerColor(colorHexValue = "#00FF00"),
                        imageUrl = "https://cdn.faire.com/banner2-square.png",
                        wideImageUrl = "https://cdn.faire.com/banner2-16x9.png",
                    ),
                    featureName = FeatureName.MARKETPLACE_INCENTIVE,
                ),
            ),
        )
        val test = retailerUser.getHomepageSDUIViewLayout()

        val items = retailerUser.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_BANNER_CAROUSEL)!!
            .homepageBannerCarouselComponent!!.items

        assertThat(items).hasSize(2)
        val item1 = requireNotNull(items.firstOrNull { it.title == "Banner One" })
        assertThat(item1.buttonLabel).isEqualTo("Click Here")
        assertThat(item1.backgroundColor!!.colorHexValue).isEqualTo("#FF0000")

        val item2 = requireNotNull(items.firstOrNull { it.title == "Banner Two" })
        assertThat(item2.buttonLabel).isEqualTo("Learn More")
        assertThat(item2.backgroundColor!!.colorHexValue).isEqualTo("#00FF00")

        val expectedLog = TestInfoAppender.takeLastMessageContaining("Conductor returned")
        assertThat(expectedLog).isNotNull()
        assertThat(expectedLog).isEqualTo("Conductor returned 2 items for homepage banner carousel: SEASONAL_HUB, MARKETPLACE_INCENTIVE")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `sends request with correct surface and limit to conductor`() {
        retailerUser.getHomepageSDUIViewLayout()

        val request = internalConductorServiceApi.getComponentsBySurfaceRequests.single()
        assertThat(request.surface).isEqualTo(ConductorSurface.HOMEPAGE_BANNER_CAROUSEL)
        assertThat(request.limit).isEqualTo(20)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `includes banner item onView actions in carousel`() {
        val itemOnViewAction = Action(
            logEvent = LoggingAction(
                eventName = "banner-view-event",
                parameters = listOf("param1"),
            ),
        )

        internalConductorServiceApi.getComponentsBySurfaceResponse = GetConductorComponentsBySurfaceResponse(
            components = listOf(
                buildConductorComponent(
                    item = HomepageBannerCarouselComponent.HomepageBannerItem(
                        title = "Banner with OnView",
                        buttonLabel = "View",
                        imageUrl = "https://cdn.faire.com/banner-square.png",
                        wideImageUrl = "https://cdn.faire.com/banner-16x9.png",
                        onView = listOf(itemOnViewAction),
                    ),
                ),
                buildConductorComponent(
                    HomepageBannerCarouselComponent.HomepageBannerItem(
                        title = "Second Banner",
                        buttonLabel = "Go",
                        imageUrl = "https://cdn.faire.com/banner2-square.png",
                        wideImageUrl = "https://cdn.faire.com/banner2-16x9.png",
                    ),
                ),
            ),
        )

        val items = retailerUser.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_BANNER_CAROUSEL)!!
            .homepageBannerCarouselComponent!!.items

        val trackedItem = items.single { it.title == "Banner with OnView" }
        assertThat(trackedItem.onView).contains(itemOnViewAction)
    }

    private fun buildConductorComponent(
        item: HomepageBannerCarouselComponent.HomepageBannerItem,
        featureName: FeatureName = FeatureName.FIRST_ORDER_INCENTIVE,
    ): ConductorComponent {
        return ConductorComponent(
            featureName = featureName,
            homepageBannerItem = item,
        )
    }

    private fun twoItemCarouselResponse(): GetConductorComponentsBySurfaceResponse = GetConductorComponentsBySurfaceResponse(
        components = listOf(
            buildConductorComponent(
                HomepageBannerCarouselComponent.HomepageBannerItem(
                    title = "Default Banner 1",
                    buttonLabel = "Shop",
                    imageUrl = "https://cdn.faire.com/default1-square.png",
                    wideImageUrl = "https://cdn.faire.com/default1-16x9.png",
                ),
            ),
            buildConductorComponent(
                HomepageBannerCarouselComponent.HomepageBannerItem(
                    title = "Default Banner 2",
                    buttonLabel = "Browse",
                    imageUrl = "https://cdn.faire.com/default2-square.png",
                    wideImageUrl = "https://cdn.faire.com/default2-16x9.png",
                ),
            ),
        ),
    )

    private fun oneItemCarouselResponse(): GetConductorComponentsBySurfaceResponse = GetConductorComponentsBySurfaceResponse(
        components = listOf(
            buildConductorComponent(
                HomepageBannerCarouselComponent.HomepageBannerItem(
                    title = "Single Banner",
                    buttonLabel = "Click",
                    imageUrl = "https://cdn.faire.com/single-square.png",
                    wideImageUrl = "https://cdn.faire.com/single-16x9.png",
                ),
            ),
        ),
    )
}
