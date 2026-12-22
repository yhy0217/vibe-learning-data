package com.faire.search_suggestions

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.events.ImpressionsRecorder
import com.faire.layout.LayoutSearchSuggestionSettings.BSR_SEARCH_BAR_REFRESH_XP_261126
import com.faire.layout.SDUISectionFactory
import com.faire.layout.SDUIViewLayoutFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory.ComponentContainerStyleSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory.ComponentLoggingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory.VerticalSpacing
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.localization.StringTranslator
import com.faire.proto.data.Component
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.GetLayoutV3SearchSuggestionsRequest
import com.faire.proto.data.GetLayoutV3SearchSuggestionsResponse
import com.faire.proto.data.LayoutElement.Platform
import com.faire.proto.data.ResponsiveComponentLayoutConfig
import com.faire.proto.data.ResponsiveComponentLayoutConfigs
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SearchSuggestionItem
import com.faire.proto.data.SearchSuggestionsComponent
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.ServerColor
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextJustification
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.ViewLayout
import com.faire.proto.slate.foundations.Color
import com.faire.search_suggestions.producers.SearchSuggestionsFetcher
import com.faire.search_suggestions.producers.typeahead.EmptyStateSuggestionGroups
import com.faire.search_suggestions.producers.typeahead.HeterogeneousRankingGate
import com.faire.search_suggestions.producers.typeahead.IndependentBrandCapGate
import com.faire.search_suggestions.producers.typeahead.IndependentBrandCapGate.MAX_RECENT_AND_QUERY_SUGGESTIONS
import com.faire.search_suggestions.producers.typeahead.TypeaheadMaxResultsResolver
import com.faire.search_suggestions.producers.typeahead.TypeaheadSuggestionGroups
import com.faire.settings.Settings
import com.faire.suggestions.SearchSuggestionsImpressionRecorder
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.jvm.jvmName

private const val FULL_WIDTH = 100f
private const val SECTION_ID = "search_suggestions_main"
private const val COMPONENT_NAME_TYPEAHEAD = "typeahead_suggestions"
private const val COMPONENT_NAME_TYPEAHEAD_BRANDS = "typeahead_brand_suggestions"
private const val COMPONENT_NAME_EMPTY_STATE = "empty_state_suggestions"
private const val VIEW_INSTANCE_IDENTIFIER_TYPEAHEAD = "search_typeahead_suggestions"
private const val VIEW_INSTANCE_IDENTIFIER_EMPTY_STATE = "search_empty_state_suggestions"
private const val BRANDS_HEADER_KEY = "search_suggestions.typeahead.brands_header"
private const val RECENT_HEADER_KEY = "search_suggestions.empty_page.recent"
private val BSR_TITLE_COLOR = ServerColor(slateColor = Color.TEXT_SUBDUED)

/**
 * Fetches and builds SDUI response for search suggestions.
 *
 * Supports two modes based on query presence:
 *
 * **When query is empty/null (empty state)**:
 * - Returns empty state suggestions (recent searches + recent brand visits)
 * - Sorted by actual timestamp (most recent first)
 *
 * **When query is provided (typeahead)**:
 * - Returns heterogeneous typeahead suggestions:
 *   - Recent searches (up to 3)
 *   - Brand suggestions (up to 3)
 *   - Query suggestions (remaining slots)
 */
@Singleton
@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
internal class SearchSuggestionsLayoutFetcher @Inject constructor(
    private val searchSuggestionsFetcher: SearchSuggestionsFetcher,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
    private val searchSuggestionsImpressionRecorder: SearchSuggestionsImpressionRecorder,
    private val stringTranslator: StringTranslator,
) {
    fun getSuggestions(
        retailerToken: Token<RETAILER>,
        request: GetLayoutV3SearchSuggestionsRequest,
    ): GetLayoutV3SearchSuggestionsResponse {
        val requestId = ImpressionsRecorder.generateRequestId()
        val platform = getPlatform()
        val query = request.query

        return if (query.isNullOrBlank()) {
            getEmptyStateSuggestions(retailerToken, platform, requestId, request, sessionDataProvider.get())
        } else {
            getTypeaheadSuggestions(query, platform, requestId, request, sessionDataProvider.get())
        }
    }

    private fun getEmptyStateSuggestions(
        retailerToken: Token<RETAILER>,
        platform: Platform,
        requestId: String,
        request: GetLayoutV3SearchSuggestionsRequest,
        sessionData: SessionData?,
    ): GetLayoutV3SearchSuggestionsResponse {
        val groups = searchSuggestionsFetcher.fetchForEmptyState(
            sessionData = sessionData,
            retailerToken = retailerToken,
            platform = platform,
        )

        searchSuggestionsImpressionRecorder.maybeRecordEventAndImpressionForItems(
            request = request,
            requestId = requestId,
            items = groups.mainItems,
        )

        if (groups.mainItems.isEmpty()) {
            return GetLayoutV3SearchSuggestionsResponse(
                requestId = requestId,
            )
        }

        val viewLayout = buildEmptyStateViewLayout(
            groups = groups,
            requestId = requestId,
            platform = platform,
        )

        return GetLayoutV3SearchSuggestionsResponse(
            viewLayout = viewLayout,
            requestId = requestId,
        )
    }

    private fun getTypeaheadSuggestions(
        query: String,
        platform: Platform,
        requestId: String,
        request: GetLayoutV3SearchSuggestionsRequest,
        sessionData: SessionData?,
    ): GetLayoutV3SearchSuggestionsResponse {
        val groups = searchSuggestionsFetcher.fetchForTypeahead(
            sessionData = sessionData,
            query = query,
            platform = platform,
            requestId = requestId,
        )

        val allItems = groups.mainItems + groups.brandItems

        searchSuggestionsImpressionRecorder.maybeRecordEventAndImpressionForItems(
            request = request,
            requestId = requestId,
            items = allItems,
            rankerScores = groups.rankerScores,
        )

        if (allItems.isEmpty()) {
            return GetLayoutV3SearchSuggestionsResponse(
                requestId = requestId,
                showR2BBanner = groups.showR2BBanner,
            )
        }

        val viewLayout = buildTypeaheadViewLayout(
            groups = groups,
            requestId = requestId,
            platform = platform,
        )

        return GetLayoutV3SearchSuggestionsResponse(
            viewLayout = viewLayout,
            requestId = requestId,
            showR2BBanner = groups.showR2BBanner,
        )
    }

    private fun getPlatform(): Platform {
        return if (actionScopedRequestInformation.getOrThrow().isMobileApp) {
            Platform.APP
        } else {
            Platform.WEB
        }
    }

    private fun buildTypeaheadViewLayout(
        groups: TypeaheadSuggestionGroups,
        requestId: String,
        platform: Platform,
    ): ViewLayout {
        val isMobile = platform == Platform.APP
        val isHeterogeneous = isHeterogeneousRankingEnabled()
        val webIndependentBrandCap = !isMobile && IndependentBrandCapGate.isEnabled(
            settings,
            RetailerSessionData.fromSessionData(sessionDataProvider.get()),
        )

        val suggestionComponents = buildList {
            if (groups.mainItems.isNotEmpty()) {
                add(
                    buildSuggestionsComponent(
                        items = groups.mainItems,
                        requestId = requestId,
                        isMobile = isMobile,
                        componentName = COMPONENT_NAME_TYPEAHEAD,
                        smallViewportCap = MAX_RECENT_AND_QUERY_SUGGESTIONS.takeIf { webIndependentBrandCap },
                        isHeterogeneous = isHeterogeneous,
                    ),
                )
            }
            if (groups.brandItems.isNotEmpty()) {
                add(
                    buildSuggestionsComponent(
                        items = groups.brandItems,
                        requestId = requestId,
                        isMobile = isMobile,
                        componentName = COMPONENT_NAME_TYPEAHEAD_BRANDS,
                        title = stringTranslator.get(BRANDS_HEADER_KEY),
                        isHeterogeneous = false,
                    ),
                )
            }
        }

        return buildViewLayoutFromComponents(
            components = suggestionComponents,
            viewInstanceIdentifier = VIEW_INSTANCE_IDENTIFIER_TYPEAHEAD,
            requestId = requestId,
            isMobile = isMobile,
        )
    }

    private fun buildEmptyStateViewLayout(
        groups: EmptyStateSuggestionGroups,
        requestId: String,
        platform: Platform,
    ): ViewLayout {
        val isMobile = platform == Platform.APP

        val suggestionComponents = listOf(
            buildSuggestionsComponent(
                items = groups.mainItems,
                requestId = requestId,
                isMobile = isMobile,
                componentName = COMPONENT_NAME_EMPTY_STATE,
                isHeterogeneous = false,
                title = if (isBsrSearchBar(isMobile)) stringTranslator.get(RECENT_HEADER_KEY) else null,
            ),
        )

        return buildViewLayoutFromComponents(
            components = suggestionComponents,
            viewInstanceIdentifier = VIEW_INSTANCE_IDENTIFIER_EMPTY_STATE,
            requestId = requestId,
            isMobile = isMobile,
        )
    }

    private fun isHeterogeneousRankingEnabled(): Boolean {
        return HeterogeneousRankingGate.isEnabled(settings, RetailerSessionData.fromSessionData(sessionDataProvider.get()))
    }

    private fun buildViewLayoutFromComponents(
        components: List<Component>,
        viewInstanceIdentifier: String,
        requestId: String,
        isMobile: Boolean,
    ): ViewLayout {
        val componentLayoutConfigs = components.indices.map { index ->
            ResponsiveComponentLayoutConfig(componentIndex = index, componentWidth = FULL_WIDTH)
        }
        val layout = SDUISectionFactory.createFlowLayout(
            responsiveComponentLayoutConfigs = ResponsiveComponentLayoutConfigs(
                mobileAndAbove = componentLayoutConfigs,
                tabletAndAbove = componentLayoutConfigs,
                desktopAndAbove = componentLayoutConfigs,
                xLargeAndAbove = componentLayoutConfigs,
            ),
            rowSpacing = ResponsiveSpacing(
                mobileAndAbove = Spacing.R,
                tabletAndAbove = Spacing.S,
            ),
            columnSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE),
        )

        val section = SDUISectionFactory.createLayoutSection(
            components = components,
            layout = layout,
            sectionPosition = 0,
            isRequiredForInteractivity = true,
            style = SectionStyle(
                responsiveHorizontalPadding = ResponsiveSpacing(mobileAndAbove = Spacing.R),
                responsiveTopPadding = if (isBsrSearchBar(isMobile)) {
                    ResponsiveSpacing(mobileAndAbove = Spacing.XS)
                } else {
                    ResponsiveSpacing(mobileAndAbove = Spacing.S, tabletAndAbove = Spacing.R)
                },
                responsiveBottomPadding = ResponsiveSpacing(
                    mobileAndAbove = Spacing.S,
                    tabletAndAbove = Spacing.R,
                ),
            ),
            sectionId = SECTION_ID,
        )

        return SDUIViewLayoutFactory.createViewLayout(
            sections = listOf(section),
            displayPageType = DisplayPageType.SEARCH_SUGGESTIONS_EMPTY_PAGE,
            viewInstanceIdentifier = viewInstanceIdentifier,
            requestId = requestId,
        )
    }

    private fun buildSuggestionsComponent(
        items: List<SearchSuggestionItem>,
        requestId: String,
        isMobile: Boolean,
        componentName: String,
        isHeterogeneous: Boolean,
        title: String? = null,
        smallViewportCap: Int? = null,
    ): Component {
        val variant = SearchSuggestionsComponent.SearchSuggestionVariant.COLUMN

        val maxResultsMobile = TypeaheadMaxResultsResolver.mobile(settings, isHeterogeneous)
        val maxResultsWeb = TypeaheadMaxResultsResolver.web(settings, isHeterogeneous)
        val responsivePillsConfig = if (isMobile) {
            ResponsiveInt(
                mobileAndAbove = maxResultsMobile,
                tabletAndAbove = maxResultsMobile,
            )
        } else {
            ResponsiveInt(
                mobileAndAbove = smallViewportCap,
                // Pins tablet to the full list so it does not inherit the mobile cap.
                tabletAndAbove = maxResultsWeb.takeIf { smallViewportCap != null },
                desktopAndAbove = maxResultsWeb,
                xLargeAndAbove = maxResultsWeb,
            )
        }

        val container = SDUIComponentContainerFactory.createContainer(
            componentType = SearchSuggestionsComponent::class.jvmName,
            styleSpec = ComponentContainerStyleSpec(
                verticalSpacing = VerticalSpacing.SimpleSpacing(
                    topSpacing = Spacing.SPACING_NONE,
                    bottomSpacing = Spacing.SPACING_NONE,
                ),
                contentWidth = ContentWidth.DESKTOP_XLARGE,
            ),
            loggingSpec = ComponentLoggingSpec(
                componentName = componentName,
                componentInstanceIdentifier = null,
                requiredForPageLoadAnalytics = true,
                requestId = requestId,
                componentContainerData = null,
            ),
        )

        val titleText = title?.let { titleContent ->
            val isBsrSearchBar = isBsrSearchBar(isMobile)
            SDUITextFactory.createSDUIText(
                content = titleContent,
                type = if (isBsrSearchBar) TextStyleType.LABEL else TextStyleType.PARAGRAPH,
                decorators = listOf(TextDecorator.EMPHASIS),
                textJustification = TextJustification.START,
                textColor = BSR_TITLE_COLOR.takeIf { isBsrSearchBar },
            )
        }

        return container.copy(
            searchSuggestionsComponent = SearchSuggestionsComponent(
                title = titleText,
                items = items.withInferredReferrer(),
                responsivePillsConfig = responsivePillsConfig,
                variant = variant,
            ),
        )
    }

    private fun isBsrSearchBar(isMobile: Boolean): Boolean {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get())
        return !isMobile &&
            retailerSessionData != null &&
            settings.get(retailerSessionData, BSR_SEARCH_BAR_REFRESH_XP_261126)
    }
}
