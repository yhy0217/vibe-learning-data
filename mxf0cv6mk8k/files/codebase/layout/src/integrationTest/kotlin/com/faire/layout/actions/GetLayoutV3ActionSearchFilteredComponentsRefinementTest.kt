package com.faire.layout.actions

import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.events.ImpressionsRecorder
import com.faire.layout.CoreLayoutSetting.ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001
import com.faire.layout.LayoutServiceSetting.SEARCH_GRID_END_REFINEMENT_CARDS_260820
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponentsInRenderedOrder
import com.faire.layout.layout_template.TestSearchPageTemplate
import com.faire.layout.page_template.PageTemplates
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SPELLCHECK_HEADER_COMPONENT
import com.faire.layout.page_template.utils.ProductSearchPageTemplateGridEndRefinementUtils.SEARCH_GRID_END_REFINEMENT_CARDS_ASSIGNMENT_SPACER
import com.faire.layout.page_template.utils.ProductSearchPageTemplateGridEndRefinementUtils.SEARCH_GRID_END_REFINEMENT_CARDS_DESKTOP_PREFIX
import com.faire.layout.page_template.utils.ProductSearchPageTemplateGridEndRefinementUtils.SEARCH_GRID_END_REFINEMENT_CARDS_LINE_BOTTOM
import com.faire.layout.page_template.utils.ProductSearchPageTemplateGridEndRefinementUtils.SEARCH_GRID_END_REFINEMENT_CARDS_LINE_TOP
import com.faire.layout.page_template.utils.ProductSearchPageTemplateGridEndRefinementUtils.SEARCH_GRID_END_REFINEMENT_CARDS_MOBILE_PREFIX
import com.faire.layout.page_template.utils.ProductSearchPageTemplateGridEndRefinementUtils.SEARCH_GRID_END_REFINEMENT_CARDS_PREFIX
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.GetSearchRefinementSuggestionsResponse
import com.faire.proto.data.ProductSearchTopRelevantProductsRpcResponse
import com.faire.proto.data.QuerySpellCheckResponse
import com.faire.proto.data.Refinement
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextElement
import com.faire.proto.data.TextJustification
import com.faire.proto.data.TextStyleType
import com.faire.retailers.discovery_speed.DiscoverySpeedXpSetting
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH)
internal class GetLayoutV3ActionSearchFilteredComponentsRefinementTest {
    @MiskTestModule
    val module = Modules
        .override(TestLayoutAppModule())
        .with(
            object : KAbstractModule() {
                @Provides
                @Singleton
                @Named("searchPageTemplates")
                fun providesSearchPageTemplates(): PageTemplates<*> = TestSearchPageTemplate()
            },
        )

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var impressionsRecorder: ImpressionsRecorder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var retailerUser: RetailerUserTester

    private var refinementTestProductTokens: List<String> = listOf()

    @BeforeEach
    fun beforeEach() {
        retailerUser = retailerUserTesterFactory.create()
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, false)
        settingsMutator.writeSingleValue(SEARCH_GRID_END_REFINEMENT_CARDS_260820, false)
        refinementTestProductTokens = setupProducts("test")
        searchServiceClient.getSearchRefinementSuggestionsResponse =
            GetSearchRefinementSuggestionsResponse(
                refinements = listOf(
                    Refinement(query = "test A", displayText = "A"),
                    Refinement(query = "test B", displayText = "B"),
                    Refinement(query = "test C", displayText = "C"),
                    Refinement(query = "test D", displayText = "D"),
                ),
            )
        searchServiceClient.productSearchTopRelevantProductsResponseByQuery.clear()
        searchServiceClient.productSearchTopRelevantProductsResponseByQuery["test A"] =
            ProductSearchTopRelevantProductsRpcResponse(
                products = listOf(RpcProduct(token = refinementTestProductTokens[0])),
            )
        searchServiceClient.productSearchTopRelevantProductsResponseByQuery["test B"] =
            ProductSearchTopRelevantProductsRpcResponse(
                products = listOf(RpcProduct(token = refinementTestProductTokens[1])),
            )
        searchServiceClient.productSearchTopRelevantProductsResponseByQuery["test C"] =
            ProductSearchTopRelevantProductsRpcResponse(
                products = listOf(RpcProduct(token = refinementTestProductTokens[2])),
            )
        searchServiceClient.productSearchTopRelevantProductsResponseByQuery["test D"] =
            ProductSearchTopRelevantProductsRpcResponse(
                products = listOf(RpcProduct(token = refinementTestProductTokens[3])),
            )
    }

    @Test
    fun `spell check header is hidden when request referrer is SUGGESTIONS_SEARCH_REFINEMENT_TILES`() {
        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = refinementTestProductTokens.map { it.toToken<PRODUCT>() },
            productImpressionIds = refinementTestProductTokens.map { impressionsRecorder.generateImpressionId() },
            querySpellCheckResponse = QuerySpellCheckResponse(
                escapeHatchPrefix = "escape",
                spellCorrectedQuery = "spell",
            ),
        )
        val componentNames = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            pageNumber = 1L,
            referrerType = SearchRequestReferrerType.SUGGESTIONS_SEARCH_REFINEMENT_TILES,
        ).aboveFilterBarLayoutComponents!!.components.map { it.loggingData?.componentName }
        assertThat(componentNames).doesNotContain(SPELLCHECK_HEADER_COMPONENT)
    }

    @ParameterizedTest(name = "grid end refinement cards showCards={0}")
    @ValueSource(booleans = [true, false])
    fun `grid end refinement cards render after the product grid only in treatment`(showCards: Boolean) {
        settingsMutator.writeSingleValue(DiscoverySpeedXpSetting.DISCOVERY_SPEED_BUNDLE_XP_261203, false)
        settingsMutator.writeSingleValue(DiscoverySpeedXpSetting.DISCOVERY_SPEED_BUNDLE_H127_XP_261215, false)
        settingsMutator.writeSingleValue(SEARCH_GRID_END_REFINEMENT_CARDS_260820, showCards)

        val gridEndComponents = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        ).layoutComponents!!.components
            .filter { it.loggingData?.componentName?.startsWith(SEARCH_GRID_END_REFINEMENT_CARDS_PREFIX) == true }

        val assignmentSpacer = gridEndComponents
            .single { it.loggingData?.componentName == SEARCH_GRID_END_REFINEMENT_CARDS_ASSIGNMENT_SPACER }
        assertThat(assignmentSpacer.onView.map { it.assignSetting?.settingName })
            .containsExactly(SEARCH_GRID_END_REFINEMENT_CARDS_260820.name)

        val gridEndComponentNames = gridEndComponents.mapNotNull { it.loggingData?.componentName }
        if (showCards) {
            assertThat(gridEndComponentNames).containsExactly(
                SEARCH_GRID_END_REFINEMENT_CARDS_ASSIGNMENT_SPACER,
                "${SEARCH_GRID_END_REFINEMENT_CARDS_MOBILE_PREFIX}title",
                "${SEARCH_GRID_END_REFINEMENT_CARDS_DESKTOP_PREFIX}title",
                "${SEARCH_GRID_END_REFINEMENT_CARDS_PREFIX}carousel",
            )
        } else {
            // The control arm still records exposure via the spacer, even with no carousel to show.
            assertThat(gridEndComponentNames).containsExactly(SEARCH_GRID_END_REFINEMENT_CARDS_ASSIGNMENT_SPACER)
        }
    }

    @Test
    fun `grid end refinement cards and assignment spacer are skipped in discovery speed treatment when disabled`() {
        settingsMutator.writeSingleValue(DiscoverySpeedXpSetting.DISCOVERY_SPEED_BUNDLE_XP_261203, true)
        settingsMutator.writeSingleValue(SEARCH_GRID_END_REFINEMENT_CARDS_260820, false)

        val gridEndComponents = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        ).layoutComponents!!.components
            .filter { it.loggingData?.componentName?.startsWith(SEARCH_GRID_END_REFINEMENT_CARDS_PREFIX) == true }

        assertThat(gridEndComponents).isEmpty()
    }
    @Test
    fun `mobile app frames the grid end carousel with dividers, web does not`() {
        settingsMutator.writeSingleValue(SEARCH_GRID_END_REFINEMENT_CARDS_260820, true)

        val appComponents = actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                filterKeys = listOf(),
                pageNumber = 1L,
            )
        }.layoutComponents!!.getComponentsInRenderedOrder().mobileAndAbove
            .mapNotNull { it.loggingData?.componentName }
            .filter {
                it.startsWith(SEARCH_GRID_END_REFINEMENT_CARDS_PREFIX) &&
                    it != SEARCH_GRID_END_REFINEMENT_CARDS_ASSIGNMENT_SPACER
            }

        assertThat(appComponents).containsExactly(
            SEARCH_GRID_END_REFINEMENT_CARDS_LINE_TOP,
            "${SEARCH_GRID_END_REFINEMENT_CARDS_MOBILE_PREFIX}title",
            "${SEARCH_GRID_END_REFINEMENT_CARDS_PREFIX}carousel",
            SEARCH_GRID_END_REFINEMENT_CARDS_LINE_BOTTOM,
        )

        val webComponents = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        ).layoutComponents!!.getComponentsInRenderedOrder().desktopAndAbove
            .mapNotNull { it.loggingData?.componentName }
            .filter {
                it.startsWith(SEARCH_GRID_END_REFINEMENT_CARDS_PREFIX) &&
                    it != SEARCH_GRID_END_REFINEMENT_CARDS_ASSIGNMENT_SPACER
            }

        assertThat(webComponents).containsExactly(
            "${SEARCH_GRID_END_REFINEMENT_CARDS_DESKTOP_PREFIX}title",
            "${SEARCH_GRID_END_REFINEMENT_CARDS_PREFIX}carousel",
        )
    }

    @Test
    fun `grid end carousel sits flush against its dividers and titles use subheading`() {
        settingsMutator.writeSingleValue(SEARCH_GRID_END_REFINEMENT_CARDS_260820, true)

        val gridEnd = actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getSearchPageSDUIFilteredComponents(query = "test", filterKeys = listOf(), pageNumber = 1L)
        }.layoutComponents!!.components.associateBy { it.loggingData?.componentName }

        val carousel = gridEnd.getValue("${SEARCH_GRID_END_REFINEMENT_CARDS_PREFIX}carousel")
        assertThat(carousel.style?.responsiveTopSpacing?.mobileAndAbove).isEqualTo(Spacing.SPACING_NONE)
        assertThat(carousel.style?.responsiveBottomSpacing?.mobileAndAbove).isEqualTo(Spacing.SPACING_NONE)

        // Web has no dividers to sit flush against, so it keeps its own spacing.
        val webCarousel = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        ).layoutComponents!!.components
            .single { it.loggingData?.componentName == "${SEARCH_GRID_END_REFINEMENT_CARDS_PREFIX}carousel" }
        assertThat(webCarousel.style?.responsiveTopSpacing?.mobileAndAbove).isEqualTo(Spacing.XXS)
        assertThat(webCarousel.style?.responsiveBottomSpacing?.mobileAndAbove).isEqualTo(Spacing.XS)

        val mobileTitle = gridEnd.getValue("${SEARCH_GRID_END_REFINEMENT_CARDS_MOBILE_PREFIX}title")
        assertThat(mobileTitle.headerComponent?.title?.style?.type).isEqualTo(TextStyleType.SUBHEADING)
        assertThat(mobileTitle.headerComponent?.title?.style?.decorator).isEqualTo(TextElement.TextDecorator.EMPHASIS)
    }
    @Test
    fun `grid end titles use header community component when enabled`() {
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, true)
        settingsMutator.writeSingleValue(SEARCH_GRID_END_REFINEMENT_CARDS_260820, true)

        val gridEnd = actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getSearchPageSDUIFilteredComponents(query = "test", filterKeys = listOf(), pageNumber = 1L)
        }.layoutComponents!!.components.associateBy { it.loggingData?.componentName }

        val mobileTitle = gridEnd.getValue("${SEARCH_GRID_END_REFINEMENT_CARDS_MOBILE_PREFIX}title")
        assertThat(mobileTitle.headerComponent).isNull()
        with(mobileTitle.headerCommunityComponent!!.text!!) {
            val titleSegment = title!!.slateTextSegments.single()
            assertThat(titleSegment.content).isEqualTo("Related to your search")
            assertThat(titleSegment.type).isEqualTo(TextStyleType.SUBHEADING)
            assertThat(titleSegment.decorators).containsExactly(TextDecorator.EMPHASIS)
            assertThat(title!!.textJustification).isNull()
            assertThat(textJustification).isEqualTo(TextJustification.START)
        }
    }

    private fun setupProducts(query: String): List<String> {
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val products = List(7) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        val mainGridImpressionIds = products.map { impressionsRecorder.generateImpressionId() }
        searchServiceClient.overrideProductsForQuery(
            query = query,
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = mainGridImpressionIds,
        )
        return products.map { it.token.id }
    }
}
