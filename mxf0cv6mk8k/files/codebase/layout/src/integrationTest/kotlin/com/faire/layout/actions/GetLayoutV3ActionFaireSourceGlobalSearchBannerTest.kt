package com.faire.layout.actions

import com.faire.app.AppHeaders
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.events.ImpressionsRecorder
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_GLOBAL_SEARCH_MESSAGING_BANNER_261020
import com.faire.layout.MembershipTestUtils
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponentsInRenderedOrder
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.VALUE_PROP_GLOBAL_SEARCH_ALERT_BANNER_COMPONENT
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.VALUE_PROP_GLOBAL_SEARCH_MESSAGING_BANNER_COMPONENT
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.Component
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.ProcessedQueryTexts
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.proto.data.ViewLayoutPlacement
import com.faire.proto.languages.Language
import com.faire.retailers.insider.MembershipEligibility
import com.faire.search.TestSearchServiceClient
import com.faire.settings.FulfilledByFaireSetting.FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val COMPONENT_SUFFIX_FAIRE_SOURCE_MOBILE = "_FAIRE_SOURCE_MOBILE"
private const val COMPONENT_SUFFIX_FAIRE_SOURCE = "_FAIRE_SOURCE"
private const val MESSAGING_BANNER_COMPONENT_NAME =
    VALUE_PROP_GLOBAL_SEARCH_MESSAGING_BANNER_COMPONENT + COMPONENT_SUFFIX_FAIRE_SOURCE

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH)
internal class GetLayoutV3ActionFaireSourceGlobalSearchBannerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var impressionsRecorder: ImpressionsRecorder

    @Inject
    private lateinit var membershipUtils: MembershipTestUtils

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        retailerUser = retailerUserTesterFactory.create()
        settingsMutator.writeSingleValue(FAIRE_SOURCE_GLOBAL_SEARCH_MESSAGING_BANNER_261020, false)
        TestErrorAppender.removeMessagesContaining("Component unused in SDUI Layout")
        enableFaireSourceEligibility()
        overrideSearchResultsForQuery("faire source")
    }

    @Test
    fun `faire source value prop banner matches raw user query when spellcheck changes query`() {
        searchServiceClient.setProcessQueryTextResponse(
            ProcessQueryTextResponse(
                rawQueryText = "faire candles",
                rawUserQueryText = "faire source",
                rawQueryLanguage = Language.ENG.name,
                queryTransformationResults = listOf(),
                processedQueryTexts = ProcessedQueryTexts(
                    trimSpaceQuery = "",
                    englishQuery = "",
                    normalizedQuery = "",
                    normalizedRequestQuery = "",
                    normalizedUnaccentedRequestQuery = "",
                ),
            ),
        )
        overrideSearchProductsForQuery("faire candles")

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "faire source",
            pageNumber = 1,
        )

        val bannerComponentNames = response.aboveFilterBarLayoutComponents!!.getComponentsInRenderedOrder()
            .mobileAndAbove
            .mapNotNull { it.loggingData?.componentName }
        assertThat(bannerComponentNames).contains(MESSAGING_BANNER_COMPONENT_NAME)
    }

    @Test
    fun `faire source value prop banner is case insensitive`() {
        overrideSearchResultsForQuery("  Faire Source  ")

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "  Faire Source  ",
            pageNumber = 1,
        )

        val bannerComponentNames = response.aboveFilterBarLayoutComponents!!.getComponentsInRenderedOrder()
            .mobileAndAbove
            .mapNotNull { it.loggingData?.componentName }
        assertThat(bannerComponentNames).contains(MESSAGING_BANNER_COMPONENT_NAME)
    }

    @Test
    fun `faire source value prop banner is absent for non matching query`() {
        overrideSearchResultsForQuery("paper source candles")

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "paper source candles",
            pageNumber = 1,
        )

        val bannerComponentNames = response.aboveFilterBarLayoutComponents!!.getComponentsInRenderedOrder()
            .mobileAndAbove
            .mapNotNull { it.loggingData?.componentName }
        assertThat(bannerComponentNames).doesNotContain(MESSAGING_BANNER_COMPONENT_NAME)
    }

    @Test
    fun `faire source value prop banner is absent for ineligible retailer`() {
        settingsMutator.writeSingleValue(FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710, false)

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "faire source",
            pageNumber = 1,
        )

        val bannerComponentNames = response.aboveFilterBarLayoutComponents!!.getComponentsInRenderedOrder()
            .mobileAndAbove
            .mapNotNull { it.loggingData?.componentName }
        assertThat(bannerComponentNames).doesNotContain(MESSAGING_BANNER_COMPONENT_NAME)
    }

    @Test
    fun `faire source value prop banner is shown on mobile fps section when eligible and query matches`() {
        val viewLayout = actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_ANDROID) {
            retailerUser.getSearchPageSDUIViewLayout(
                viewLayoutPlacement = ViewLayoutPlacement.FPS,
                query = "faire source",
            )
        }

        assertThat(viewLayout.content).hasSize(2)

        val bannerSection = viewLayout.content[0]
        assertThat(bannerSection.layoutSection).isNotNull()
        val bannerComponentNames = bannerSection.layoutSection!!.components.mapNotNull { it.loggingData?.componentName }
        assertThat(bannerComponentNames.filter { it.startsWith(VALUE_PROP_GLOBAL_SEARCH_ALERT_BANNER_COMPONENT) })
            .containsExactly(VALUE_PROP_GLOBAL_SEARCH_ALERT_BANNER_COMPONENT + COMPONENT_SUFFIX_FAIRE_SOURCE_MOBILE)

        val fpsSection = viewLayout.content[1]
        assertThat(fpsSection.filterablePaginatedSection).isNotNull()
        assertThat(fpsSection.style!!.responsiveHorizontalPadding)
            .isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE))
    }

    @Test
    fun `faire source value prop banner is shown on ios mobile fps section when eligible and query matches`() {
        val viewLayout = actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_IOS) {
            retailerUser.getSearchPageSDUIViewLayout(
                viewLayoutPlacement = ViewLayoutPlacement.FPS,
                query = "faire source",
            )
        }

        assertThat(viewLayout.content).hasSize(2)
        val bannerComponentNames = viewLayout.content[0].layoutSection!!.components
            .mapNotNull { it.loggingData?.componentName }
        assertThat(bannerComponentNames.filter { it.startsWith(VALUE_PROP_GLOBAL_SEARCH_ALERT_BANNER_COMPONENT) })
            .containsExactly(VALUE_PROP_GLOBAL_SEARCH_ALERT_BANNER_COMPONENT + COMPONENT_SUFFIX_FAIRE_SOURCE_MOBILE)
    }

    @Test
    fun `faire source messaging banner is shown on web regardless of the setting`() {
        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "faire source",
            pageNumber = 1,
        )

        val orderedComponents = response.aboveFilterBarLayoutComponents!!.getComponentsInRenderedOrder()
        assertThat(orderedComponents.tabletAndAbove.mapNotNull { it.loggingData?.componentName })
            .contains(MESSAGING_BANNER_COMPONENT_NAME)
        assertFaireSourceMessagingBanner(
            orderedComponents.mobileAndAbove.single { it.loggingData?.componentName == MESSAGING_BANNER_COMPONENT_NAME },
        )
        assertThat(orderedComponents.mobileAndAbove.mapNotNull { it.loggingData?.componentName })
            .noneMatch { it.startsWith(VALUE_PROP_GLOBAL_SEARCH_ALERT_BANNER_COMPONENT) }
    }

    @Test
    fun `faire source messaging banner is shown on native fps section when the setting is on`() {
        settingsMutator.writeSingleValue(FAIRE_SOURCE_GLOBAL_SEARCH_MESSAGING_BANNER_261020, true)

        val viewLayout = actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_IOS) {
            retailerUser.getSearchPageSDUIViewLayout(
                viewLayoutPlacement = ViewLayoutPlacement.FPS,
                query = "faire source",
            )
        }

        assertThat(viewLayout.content).hasSize(2)
        assertFaireSourceMessagingBanner(
            viewLayout.content[0].layoutSection!!.components.single {
                it.loggingData?.componentName == MESSAGING_BANNER_COMPONENT_NAME
            },
        )
        assertThat(viewLayout.content[1].filterablePaginatedSection).isNotNull()
    }

    private fun assertFaireSourceMessagingBanner(component: Component) {
        assertThat(component.alertBannerComponent).isNull()
        assertThat(component.onView.mapNotNull { it.logEvent?.eventName })
            .containsExactly("search-faire_source_value_prop_banner-action_category_impression")
        with(component.messagingBannerComponent!!) {
            assertThat(label).isEqualTo("Looking to explore Faire Source?")
            assertThat(description!!.slateTextSegments.single().content)
                .contains("Shop across brands that share the")
            assertThat(actionLabel).isEqualTo("Shop all")
            assertThat(actionOnClick.mapNotNull { it.navigate?.link }.single()).endsWith("/source")
            assertThat(actionOnClick.mapNotNull { it.logEvent?.eventName })
                .containsExactly("search-faire_source_value_prop_banner-action_category_click")
        }
    }

    private fun enableFaireSourceEligibility() {
        settingsMutator.writeSingleValue(FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710, true)
        membershipUtils.enrollInInsider(retailerUser.token, MembershipEligibility.NAM_V4_LOW)
    }

    private fun overrideSearchProductsForQuery(query: String) {
        val brand = testSetupHelper.createBrand(initialProductCount = 1)
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        searchServiceClient.overrideProductsForQuery(
            query = query,
            filterKeys = listOf(),
            productTokens = listOf(product.token),
            productImpressionIds = listOf(impressionsRecorder.generateImpressionId()),
        )
    }

    private fun overrideSearchResultsForQuery(query: String) {
        overrideSearchProductsForQuery(query)
        searchServiceClient.setProcessQueryTextResponse(
            ProcessQueryTextResponse(
                rawQueryText = query,
                rawUserQueryText = query,
                rawQueryLanguage = Language.ENG.name,
                queryTransformationResults = listOf(),
                processedQueryTexts = ProcessedQueryTexts(
                    trimSpaceQuery = query,
                    englishQuery = query,
                    normalizedQuery = query,
                    normalizedRequestQuery = query,
                    normalizedUnaccentedRequestQuery = query,
                ),
            ),
        )
    }
}
