package com.faire.brand_page_search_suggestions.producers

import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory.ComponentContainerStyleSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory.ComponentLoggingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory.VerticalSpacing
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.GetBrandPageSearchSuggestionsSduiResponse
import com.faire.proto.data.SDUIText
import com.faire.proto.data.SearchSuggestionItem
import com.faire.proto.data.SearchSuggestionsComponent
import com.faire.proto.data.SearchSuggestionsComponent.SearchSuggestionVariant
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextJustification
import com.faire.proto.data.TextStyleType
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val RECENT_COMPONENT_NAME = "brand_page_search_suggestions_recent_searches"
private const val TRENDING_COMPONENT_NAME = "brand_page_search_suggestions_top_searches"
private const val TYPEAHEAD_COMPONENT_NAME = "brand_page_search_suggestions_typeahead"
private const val PRODUCTS_COMPONENT_NAME = "brand_page_search_suggestions_products"
private const val PRODUCTS_TITLE_KEY = "layout.brand_page_search_suggestions.products"

@Singleton
internal class BrandPageSearchSuggestionsContainerProducer @Inject constructor(
    private val stringTranslator: StringTranslator,
) : Producer {
    @Produces
    fun produce(
        @BrandPageRecentSearchSuggestionItems recentSearchItemsRaw: List<SearchSuggestionItem>,
        @BrandPageTrendingSearchSuggestionItems trendingSearchItemsRaw: List<SearchSuggestionItem>,
        @BrandPageProductSuggestionItems productItemsResult: Result<List<SearchSuggestionItem>>,
        response: GetBrandPageSearchSuggestionsSduiResponse,
        @RequestId requestId: String,
    ): List<Component> {
        val isEmptyState = BrandPageSearchSuggestionsEmptyStateResolver.isEmptyState(response)
        val productItems = productItemsResult.getOrElse { listOf() }
        val recentSearchItems = if (isEmptyState) recentSearchItemsRaw else listOf()
        val trendingSearchItems = if (isEmptyState) trendingSearchItemsRaw else listOf()
        val typeaheadItems = if (isEmptyState) {
            listOf()
        } else {
            recentSearchItemsRaw + trendingSearchItemsRaw + productItems
        }
        val productSectionItems = if (isEmptyState) productItems else listOf()

        return listOfNotNull(
            recentSearchItems.takeIf { it.isNotEmpty() }?.let { itemsForContainer ->
                createContainer(
                    items = itemsForContainer,
                    requestId = requestId,
                    componentName = RECENT_COMPONENT_NAME,
                    title = SDUITextFactory.createSDUIText(
                        content = stringTranslator.get("layout.brand_page_search_suggestions.recent_searches"),
                        type = TextStyleType.PARAGRAPH,
                        decorators = listOf(TextDecorator.EMPHASIS),
                        textJustification = TextJustification.START,
                    ),
                )
            },
            trendingSearchItems.takeIf { it.isNotEmpty() }?.let { itemsForContainer ->
                createContainer(
                    items = itemsForContainer,
                    requestId = requestId,
                    componentName = TRENDING_COMPONENT_NAME,
                    title = SDUITextFactory.createSDUIText(
                        content = stringTranslator.get("layout.brand_page_search_suggestions.top_searches"),
                        type = TextStyleType.PARAGRAPH,
                        decorators = listOf(TextDecorator.EMPHASIS),
                        textJustification = TextJustification.START,
                    ),
                )
            },
            typeaheadItems.takeIf { it.isNotEmpty() }?.let { itemsForContainer ->
                createContainer(
                    items = itemsForContainer,
                    requestId = requestId,
                    componentName = TYPEAHEAD_COMPONENT_NAME,
                    title = null,
                )
            },
            productSectionItems.takeIf { it.isNotEmpty() }?.let { itemsForContainer ->
                createContainer(
                    items = itemsForContainer,
                    requestId = requestId,
                    componentName = PRODUCTS_COMPONENT_NAME,
                    title = SDUITextFactory.createSDUIText(
                        content = stringTranslator.get(PRODUCTS_TITLE_KEY),
                        type = TextStyleType.PARAGRAPH,
                        decorators = listOf(TextDecorator.EMPHASIS),
                        textJustification = TextJustification.START,
                    ),
                )
            },
        )
    }

    private fun createContainer(
        items: List<SearchSuggestionItem>,
        requestId: String,
        componentName: String,
        title: SDUIText?,
    ): Component {
        val component = SearchSuggestionsComponent(
            title = title,
            items = items,
            variant = SearchSuggestionVariant.COLUMN,
        )
        return SDUIComponentContainerFactory.createContainer(
            componentType = SearchSuggestionsComponent::class.simpleName!!,
            styleSpec = ComponentContainerStyleSpec(
                verticalSpacing = VerticalSpacing.SimpleSpacing(
                    topSpacing = Spacing.XXS,
                    bottomSpacing = Spacing.SPACING_NONE,
                ),
                contentWidth = ContentWidth.DESKTOP_XLARGE,
            ),
            loggingSpec = ComponentLoggingSpec(
                componentName = componentName,
                componentInstanceIdentifier = null,
                requiredForPageLoadAnalytics = false,
                requestId = requestId,
                componentContainerData = null,
            ),
        ).copy(searchSuggestionsComponent = component)
    }
}
