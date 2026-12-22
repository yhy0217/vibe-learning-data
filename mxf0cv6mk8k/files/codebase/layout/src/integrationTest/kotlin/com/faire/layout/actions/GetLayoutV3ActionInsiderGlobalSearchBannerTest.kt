package com.faire.layout.actions

import com.faire.app.AppHeaders
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.useragent.UserAgent
import com.faire.events.ImpressionsRecorder
import com.faire.layout.LayoutServiceSetting.INSIDER_GLOBAL_SEARCH_BANNER_XP_260911
import com.faire.layout.MembershipTestUtils
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponentsInRenderedOrder
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.VALUE_PROP_GLOBAL_SEARCH_MESSAGING_BANNER_COMPONENT
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.Component
import com.faire.proto.data.GetSearchPageSDUIFilteredComponentsResponse
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.ProcessedQueryTexts
import com.faire.proto.data.ViewLayout
import com.faire.proto.data.ViewLayoutPlacement
import com.faire.proto.languages.Language
import com.faire.retailers.insider.InsiderCoreSetting.AVAILABLE_MEMBERSHIP_OPTIONS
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

private const val COMPONENT_SUFFIX_INSIDER = "_INSIDER"
private const val COMPONENT_SUFFIX_FAIRE_SOURCE = "_FAIRE_SOURCE"
private const val ALLOWLISTED_QUERY = "insider"
private const val IPHONE_SAFARI_USER_AGENT =
    "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 " +
        "(KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1"
private const val PAGE_NUMBER = 1L
private const val MISSION_TOKEN = "sm_test12345"

private val INSIDER_COMPONENT_NAME =
    VALUE_PROP_GLOBAL_SEARCH_MESSAGING_BANNER_COMPONENT + COMPONENT_SUFFIX_INSIDER
private val FAIRE_SOURCE_COMPONENT_NAME =
    VALUE_PROP_GLOBAL_SEARCH_MESSAGING_BANNER_COMPONENT + COMPONENT_SUFFIX_FAIRE_SOURCE

@MiskTest(startService = true)
@TagProductArea(ProductArea.INSIDER)
internal class GetLayoutV3ActionInsiderGlobalSearchBannerTest {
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
    private lateinit var searchProductToken: Token<PRODUCT>

    @BeforeEach
    fun beforeEach() {
        retailerUser = retailerUserTesterFactory.create()
        searchProductToken = testSetupHelper.createProductForBrand(
            brandToken = testSetupHelper.createBrand().token,
        ).token
        settingsMutator.writeSingleValue(INSIDER_GLOBAL_SEARCH_BANNER_XP_260911, true)
        settingsMutator.writeSingleValue(FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710, false)
        settingsMutator.writeSingleValue(
            setting = AVAILABLE_MEMBERSHIP_OPTIONS,
            value = membershipUtils.allMembershipsByName,
        )
        TestErrorAppender.removeMessagesContaining("Component unused in SDUI Layout")
        membershipUtils.grantMembershipEligibility(retailerUser.token, MembershipEligibility.NAM_V4_LOW)
        overrideSearchResultsForQuery(ALLOWLISTED_QUERY)
    }

    @Test
    fun `insider value prop banner is shown as top-level MessagingBanner on web and mobile web`() {
        assertInsiderMessagingBannerAboveFilters(filteredComponents())

        val mobileWebResponse = actionScopedRequestInformationProvider.withRequestInformationOverride(
            userAgent = UserAgent.from(IPHONE_SAFARI_USER_AGENT),
        ) {
            filteredComponents()
        }
        assertInsiderMessagingBannerAboveFilters(mobileWebResponse)
    }

    @Test
    fun `insider value prop banner is shown as top-level MessagingBanner on native fps`() {
        val viewLayout = fpsViewLayout()

        assertThat(viewLayout.content).hasSize(2)
        val insiderBanner = viewLayout.content[0].layoutSection!!.components.single {
            it.loggingData?.componentName == INSIDER_COMPONENT_NAME
        }
        assertInsiderMessagingBanner(insiderBanner)
        assertThat(viewLayout.content[1].filterablePaginatedSection).isNotNull()
    }

    @Test
    fun `insider value prop banner is suppressed on mission search`() {
        val viewLayout = fpsViewLayout(missionToken = MISSION_TOKEN)

        assertThat(viewLayout.content).hasSize(1)
        with(viewLayout.content.single()) {
            assertThat(filterablePaginatedSection).isNotNull()
            assertThat(layoutSection).isNull()
        }
    }

    @Test
    fun `insider value prop banner matches raw request query instead of spellchecked or english query`() {
        stubProcessQueryText(requestQuery = ALLOWLISTED_QUERY, processedQuery = "insider candles")
        overrideSearchProductsForQuery("insider candles")
        assertThat(webBannerComponentNames(filteredComponents()))
            .contains(INSIDER_COMPONENT_NAME)

        stubProcessQueryText(requestQuery = "insider membership", processedQuery = ALLOWLISTED_QUERY)
        overrideSearchProductsForQuery(ALLOWLISTED_QUERY)
        assertThat(webBannerComponentNames(filteredComponents(query = "insider membership")))
            .doesNotContain(INSIDER_COMPONENT_NAME)
    }

    @Test
    fun `faire source banner takes precedence for faire source query and insider still shows for insider query`() {
        settingsMutator.writeSingleValue(FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710, true)
        membershipUtils.enrollInInsider(retailerUser.token, MembershipEligibility.NAM_V4_LOW)

        overrideSearchResultsForQuery("faire source")
        val faireSourceResponse = filteredComponents(query = "faire source")
        with(webBannerNamed(faireSourceResponse, FAIRE_SOURCE_COMPONENT_NAME)) {
            assertThat(messagingBannerComponent).isNotNull()
            assertThat(alertBannerComponent).isNull()
        }
        assertThat(webBannerComponentNames(faireSourceResponse)).doesNotContain(INSIDER_COMPONENT_NAME)

        overrideSearchResultsForQuery(ALLOWLISTED_QUERY)
        val insiderResponse = filteredComponents()
        assertInsiderMessagingBanner(webBannerNamed(insiderResponse, INSIDER_COMPONENT_NAME))
        assertThat(webBannerComponentNames(insiderResponse)).doesNotContain(FAIRE_SOURCE_COMPONENT_NAME)
    }

    private fun filteredComponents(
        query: String = ALLOWLISTED_QUERY,
    ): GetSearchPageSDUIFilteredComponentsResponse {
        return retailerUser.getSearchPageSDUIFilteredComponents(
            query = query,
            pageNumber = PAGE_NUMBER,
        )
    }

    private fun fpsViewLayout(missionToken: String? = null): ViewLayout {
        return actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_IOS) {
            retailerUser.getSearchPageSDUIViewLayout(
                viewLayoutPlacement = ViewLayoutPlacement.FPS,
                query = ALLOWLISTED_QUERY,
                missionToken = missionToken,
            )
        }
    }

    private fun webBannerComponents(response: GetSearchPageSDUIFilteredComponentsResponse): List<Component> {
        return response.aboveFilterBarLayoutComponents!!.getComponentsInRenderedOrder().mobileAndAbove
    }

    private fun webBannerComponentNames(response: GetSearchPageSDUIFilteredComponentsResponse): List<String> {
        return webBannerComponents(response).mapNotNull { it.loggingData?.componentName }
    }

    private fun webBannerNamed(
        response: GetSearchPageSDUIFilteredComponentsResponse,
        componentName: String,
    ): Component {
        return webBannerComponents(response).single { it.loggingData?.componentName == componentName }
    }

    private fun assertInsiderMessagingBannerAboveFilters(response: GetSearchPageSDUIFilteredComponentsResponse) {
        val orderedComponents = response.aboveFilterBarLayoutComponents!!.getComponentsInRenderedOrder()
        assertInsiderMessagingBanner(
            orderedComponents.mobileAndAbove.single { it.loggingData?.componentName == INSIDER_COMPONENT_NAME },
        )
        assertThat(orderedComponents.tabletAndAbove.mapNotNull { it.loggingData?.componentName })
            .contains(INSIDER_COMPONENT_NAME)
    }

    private fun assertInsiderMessagingBanner(component: Component) {
        with(component) {
            assertThat(loggingData!!.componentName).isEqualTo(INSIDER_COMPONENT_NAME)
            assertThat(messagingBannerComponent).isNotNull()
            assertThat(alertBannerComponent).isNull()
        }
    }

    private fun overrideSearchProductsForQuery(query: String) {
        searchServiceClient.overrideProductsForQuery(
            query = query,
            filterKeys = listOf(),
            productTokens = listOf(searchProductToken),
            productImpressionIds = listOf(impressionsRecorder.generateImpressionId()),
        )
    }

    private fun stubProcessQueryText(requestQuery: String, processedQuery: String) {
        searchServiceClient.setProcessQueryTextResponse(
            ProcessQueryTextResponse(
                rawQueryText = processedQuery,
                rawUserQueryText = requestQuery,
                rawQueryLanguage = Language.ENG.name,
                processedQueryTexts = ProcessedQueryTexts(
                    trimSpaceQuery = processedQuery,
                    englishQuery = processedQuery,
                    normalizedQuery = processedQuery,
                    normalizedRequestQuery = processedQuery,
                    normalizedUnaccentedRequestQuery = processedQuery,
                ),
            ),
        )
    }

    private fun overrideSearchResultsForQuery(query: String) {
        overrideSearchProductsForQuery(query)
        stubProcessQueryText(requestQuery = query, processedQuery = query)
    }
}
