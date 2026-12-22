package com.faire.layout.category_page.grid

import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.layout.LayoutSetting.SDUI_BROWSE_DATA_LOGGING_PARALLELIZE
import com.faire.layout.general_components.HeaderCommunityComponentResolver
import com.faire.layout.server_driven_ui_converters.components.SDUIHeaderComponentConverter
import com.faire.layout.server_driven_ui_converters.components.buildHeaderComponentWithSDUIText
import com.faire.layout_compiler.TileBatch
import com.faire.localization.NoopStringTranslator
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.ClearFilterAction
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextElement
import com.faire.proto.data.TextJustification
import com.faire.proto.data.TextStyleType
import com.faire.search.BrandsCatNavClient
import com.faire.search.ProductCatNavApiInteractionRecorder
import com.faire.search.ProductsCatNavClient
import com.faire.search.client.utils.ResponsePaginationData
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.ExecutorService

private const val EMPTY_TITLE_KEY = "layout.server_driven_ui.empty_filter_component.title"
private const val EMPTY_DESCRIPTION_KEY = "layout.server_driven_ui.empty_filter_component.description"
private const val FILTERED_TITLE_KEY = "layout.server_driven_ui.empty_filter_component_with_filters.title"
private const val FILTERED_DESCRIPTION_KEY = "layout.server_driven_ui.empty_filter_component_with_filters.description"
private const val FILTERED_CTA_KEY = "layout.server_driven_ui.empty_filter_component_with_filters.cta"
private val PAGINATION = ResponsePaginationData(
    pageNumber = 1L,
    pageSize = GridFixtures.PAGE_SIZE,
    pageCount = 0L,
    totalResults = 0L,
)
private val BRAND_SEARCH_INPUT = GridFixtures.searchInput(
    categoryPathIdentifier = GridFixtures.BRAND_CATEGORY,
    isBrandBased = true,
)
private val FILTERED_SEARCH_INPUT = GridFixtures.searchInput(filterKeys = listOf("maker_minimum:100"))

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CategoryPageEmptyGridProducerRecommenderTest {
    private val settings = mockk<Settings>()
    private val productCatNavApiInteractionRecorder = mockk<ProductCatNavApiInteractionRecorder>(relaxed = true)
    private val headerCommunityComponentResolver = mockk<HeaderCommunityComponentResolver>()

    private val recommender = CategoryPageEmptyGridProducerRecommender(
        catNavInteractionRecorder = CategoryPageCatNavInteractionRecorder(
            productCatNavApiInteractionRecorder = productCatNavApiInteractionRecorder,
            settings = settings,
            executor = mockk<ExecutorService>(),
            actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>> {
                every { getIfInScope() } returns null
            },
        ),
        headerCommunityComponentResolver = headerCommunityComponentResolver,
        stringTranslator = NoopStringTranslator(),
    )

    @BeforeEach
    fun setUp() {
        every { settings.get(SDUI_BROWSE_DATA_LOGGING_PARALLELIZE) } returns false
        every { headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(any()) } returns false
    }

    @Test
    fun `produces returns null without a search input`() {
        assertThat(recommender.produces(context(), null, productsResponse(count = 0), null)).isNull()
    }

    @Test
    fun `produces returns null when the search for the category type has results or is missing`() {
        val context = context()
        val productInput = GridFixtures.searchInput()

        assertThat(recommender.produces(context, productInput, productsResponse(count = 1), null)).isNull()
        assertThat(recommender.produces(context, productInput, null, brandsResponse())).isNull()
        assertThat(recommender.produces(context, BRAND_SEARCH_INPUT, null, brandsResponse(count = 1))).isNull()
        assertThat(recommender.produces(context, BRAND_SEARCH_INPUT, productsResponse(count = 0), null)).isNull()
    }

    @Test
    fun `produces for an empty product search keeps its settings`() {
        val searchInput = GridFixtures.searchInput(filterKeys = listOf("maker_minimum:100"), pageNumber = 2L)

        val data = recommender.produces(
            context(),
            searchInput,
            productsResponse(count = 0, settingsToAssignOnGridView = setOf("SEARCH_SETTING")),
            null,
        ) as CategoryPageEmptyGridData

        assertThat(data).isEqualTo(
            CategoryPageEmptyGridData(
                recommenderClassName = CategoryPageEmptyGridProducerRecommender::class.simpleName,
                searchInput = searchInput,
                requestId = GridFixtures.SEARCH_REQUEST_ID,
                settingsToAssignOnGridView = setOf("SEARCH_SETTING"),
            ),
        )
    }

    @Test
    fun `convert records catnav interactions for an empty product search`() {
        val searchInput = GridFixtures.searchInput(filterKeys = listOf("maker_minimum:100"), pageNumber = 2L)

        recommender.convert(context(), emptyData(searchInput), TileBatch.EMPTY)

        verify {
            productCatNavApiInteractionRecorder.recordInteractions(
                categoryPathIdentifier = GridFixtures.PRODUCT_CATEGORY,
                pageNumber = 2L,
                filterKeys = listOf("maker_minimum:100"),
                productTokenToBrandToken = mapOf(),
                promotedProductsIndices = listOf(),
                productTokens = listOf(),
                parallelExecutor = null,
            )
        }
    }

    @Test
    fun `produces for an empty brand search has no settings and generates a missing request id`() {
        val data = recommender.produces(context(), BRAND_SEARCH_INPUT, null, brandsResponse(requestId = null))
            as CategoryPageEmptyGridData

        assertThat(data.settingsToAssignOnGridView).isEmpty()
        assertThat(data.requestId).isNotBlank().isNotEqualTo(GridFixtures.SEARCH_REQUEST_ID)
    }

    @Test
    fun `convert records no product interactions for an empty brand search`() {
        recommender.convert(context(), emptyData(BRAND_SEARCH_INPUT), TileBatch.EMPTY)

        verify(exactly = 0) {
            productCatNavApiInteractionRecorder.recordInteractions(any(), any(), any(), any(), any(), any(), any())
        }
    }

    @Test
    fun `convert builds the same web empty banner the legacy composer builds without filters`() {
        val component = recommender.convert(context(), emptyData(GridFixtures.searchInput()), TileBatch.EMPTY).single()

        val expected = Component(
            id = component.id,
            isRequiredForInteractivity = true,
            loggingData = ComponentLoggingData(
                componentType = "SIMPLE_TEXT_BANNER",
                componentName = SDUIHeaderComponentConverter.CATEGORY_PAGE_EMPTY_FILTERABLE_PRODUCT_GRID,
                requestId = GridFixtures.SEARCH_REQUEST_ID,
            ),
            onView = listOf(Action(assignSetting = AssignSettingAction(settingName = "SEARCH_SETTING"))),
            style = Component.ComponentStyle(
                horizontalSpacing = Spacing.R,
                topSpacing = Spacing.XXXL,
                bottomSpacing = Spacing.XXXL,
            ),
            headerComponent = buildHeaderComponentWithSDUIText(
                title = legacyTitle(EMPTY_TITLE_KEY, TextStyleType.PARAGRAPH),
                subtitle = TextElement(
                    text = EMPTY_DESCRIPTION_KEY,
                    style = TextElement.TextElementStyle(
                        type = TextStyleType.PARAGRAPH,
                        textJustification = TextJustification.CENTER,
                        color = ColorTokenKey.CORE_TEXT_PRIMARY,
                    ),
                ),
                tagline = null,
            ),
        )
        assertThat(component).isEqualTo(expected)
    }

    @Test
    fun `convert adds the clear filters cta when filters are applied`() {
        val header = recommender.convert(context(), emptyData(FILTERED_SEARCH_INPUT), TileBatch.EMPTY)
            .single()
            .headerComponent!!

        assertThat(header.title!!.text).isEqualTo(FILTERED_TITLE_KEY)
        with(header.subTitle!!) {
            assertThat(text).isEqualTo(FILTERED_DESCRIPTION_KEY)
            assertThat(suffixCTA).isEqualTo(FILTERED_CTA_KEY)
            assertThat(suffixCTAOnClick).containsExactly(Action(clearFilter = ClearFilterAction()))
        }
    }

    @Test
    fun `convert uses a subheading title on app`() {
        val header = recommender.convert(
            context(isMobileApp = true),
            emptyData(GridFixtures.searchInput()),
            TileBatch.EMPTY,
        ).single().headerComponent!!

        assertThat(header.title).isEqualTo(legacyTitle(EMPTY_TITLE_KEY, TextStyleType.SUBHEADING))
    }

    @Test
    fun `convert uses the header community component when enabled`() {
        every {
            headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(GridFixtures.RETAILER_SESSION_DATA)
        } returns true

        val component = recommender.convert(context(), emptyData(FILTERED_SEARCH_INPUT), TileBatch.EMPTY).single()

        assertThat(component.headerComponent).isNull()
        assertThat(component.headerCommunityComponent).isNotNull()
        assertThat(component.assignedSettingNames()).containsExactly("SEARCH_SETTING")
    }

    private fun context(isMobileApp: Boolean = false): CategoryPageGridTestContext {
        return CategoryPageGridTestContext(isMobileApp = isMobileApp, navigationPath = GridFixtures.PRODUCT_CATEGORY)
    }

    private fun legacyTitle(text: String, type: TextStyleType): TextElement {
        return TextElement(
            text = text,
            style = TextElement.TextElementStyle(
                type = type,
                decorator = TextElement.TextDecorator.EMPHASIS,
                textJustification = TextJustification.CENTER,
                color = ColorTokenKey.CORE_TEXT_PRIMARY,
            ),
        )
    }

    private fun emptyData(searchInput: CategoryPageCatNavSearchInput): CategoryPageEmptyGridData {
        return CategoryPageEmptyGridData(
            searchInput = searchInput,
            requestId = GridFixtures.SEARCH_REQUEST_ID,
            settingsToAssignOnGridView = setOf("SEARCH_SETTING"),
        )
    }

    private fun productsResponse(
        count: Int,
        settingsToAssignOnGridView: Set<String> = setOf(),
    ): ProductsCatNavClient.ProductsCatNavResponse {
        return ProductsCatNavClient.ProductsCatNavResponse(
            productTokens = (0 until count).map { "p_$it".toToken() },
            paginationData = PAGINATION,
            promotedTypesByIndex = mapOf(),
            retrievalAndRankingDebugInfo = null,
            impressionIdByIndex = mapOf(),
            requestId = GridFixtures.SEARCH_REQUEST_ID,
            cachedRequestId = null,
            settingsToAssignOnGridView = settingsToAssignOnGridView,
        )
    }

    private fun brandsResponse(
        count: Int = 0,
        requestId: String? = GridFixtures.SEARCH_REQUEST_ID,
    ): BrandsCatNavClient.BrandsCatNavResponse {
        return BrandsCatNavClient.BrandsCatNavResponse(
            brandTokens = (0 until count).map { "b_$it".toToken() },
            brandTokenAndImpressionIds = listOf(),
            paginationData = PAGINATION,
            requestId = requestId,
        )
    }
}
