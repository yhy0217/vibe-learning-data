package com.faire.layout.category_page.grid

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionsRecorder
import com.faire.layout.general_components.HeaderCommunityComponentResolver
import com.faire.layout.server_driven_ui_converters.components.SDUIHeaderComponentConverter
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.search.BrandsCatNavClient
import com.faire.search.ProductsCatNavClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val EMPTY_TITLE_STRING_KEY = "layout.server_driven_ui.empty_filter_component.title"
private const val EMPTY_DESCRIPTION_STRING_KEY = "layout.server_driven_ui.empty_filter_component.description"
private const val EMPTY_WITH_FILTERS_TITLE_STRING_KEY =
    "layout.server_driven_ui.empty_filter_component_with_filters.title"
private const val EMPTY_WITH_FILTERS_DESCRIPTION_STRING_KEY =
    "layout.server_driven_ui.empty_filter_component_with_filters.description"
private const val EMPTY_WITH_FILTERS_CTA_STRING_KEY = "layout.server_driven_ui.empty_filter_component_with_filters.cta"

@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CategoryPageEmptyGridProducerRecommender @Inject constructor(
    private val catNavInteractionRecorder: CategoryPageCatNavInteractionRecorder,
    private val headerCommunityComponentResolver: HeaderCommunityComponentResolver,
    private val stringTranslator: StringTranslator,
) : ComponentProducerRecommender<CategoryPageEmptyGridData>() {
    @Produces
    fun produces(
        context: LayoutCompilerContext,
        searchInput: CategoryPageCatNavSearchInput?,
        productsCatNavResponse: ProductsCatNavClient.ProductsCatNavResponse?,
        brandsCatNavResponse: BrandsCatNavClient.BrandsCatNavResponse?,
    ): RecommenderData? {
        return produced(context) {
            if (searchInput == null) return@produced null

            if (searchInput.isBrandBased) {
                val searchResponse = brandsCatNavResponse?.takeIf { it.brandTokens.isEmpty() } ?: return@produced null
                return@produced CategoryPageEmptyGridData(
                    searchInput = searchInput,
                    requestId = searchResponse.requestId ?: ImpressionsRecorder.generateRequestId(),
                    settingsToAssignOnGridView = setOf(),
                )
            }

            val searchResponse = productsCatNavResponse?.takeIf { it.productTokens.isEmpty() } ?: return@produced null
            CategoryPageEmptyGridData(
                searchInput = searchInput,
                requestId = searchResponse.requestId ?: ImpressionsRecorder.generateRequestId(),
                settingsToAssignOnGridView = searchResponse.settingsToAssignOnGridView,
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: CategoryPageEmptyGridData,
        batch: TileBatch,
    ): List<Component> {
        val searchInput = data.searchInput
        if (!searchInput.isBrandBased) {
            catNavInteractionRecorder.record(
                categoryPathIdentifier = searchInput.categoryPathIdentifier,
                pageNumber = searchInput.pageNumber,
                filterKeys = searchInput.filterKeys,
            )
        }

        return listOf(
            CategoryPageEmptyGridHeaderComponentFactory.buildComponent(
                copy = emptyGridCopy(withFiltersApplied = searchInput.filterKeys.isNotEmpty()),
                requestId = data.requestId,
                settingNamesToAssignOnView = data.settingsToAssignOnGridView,
                useHeaderCommunityComponent = headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(
                    context.sessionData,
                ),
                isMobileApp = context.requestInformation.isMobileApp,
            ),
        )
    }

    private fun emptyGridCopy(withFiltersApplied: Boolean): CategoryPageEmptyGridHeaderComponentFactory.EmptyGridCopy {
        return if (withFiltersApplied) {
            CategoryPageEmptyGridHeaderComponentFactory.EmptyGridCopy(
                title = stringTranslator.get(EMPTY_WITH_FILTERS_TITLE_STRING_KEY),
                description = stringTranslator.get(EMPTY_WITH_FILTERS_DESCRIPTION_STRING_KEY),
                clearFiltersCta = stringTranslator.get(EMPTY_WITH_FILTERS_CTA_STRING_KEY),
            )
        } else {
            CategoryPageEmptyGridHeaderComponentFactory.EmptyGridCopy(
                title = stringTranslator.get(EMPTY_TITLE_STRING_KEY),
                description = stringTranslator.get(EMPTY_DESCRIPTION_STRING_KEY),
                clearFiltersCta = null,
            )
        }
    }
}

internal data class CategoryPageEmptyGridData(
    override val recommenderClassName: String? = null,
    val searchInput: CategoryPageCatNavSearchInput,
    val requestId: String,
    val settingsToAssignOnGridView: Set<String>,
) : RecommenderData {
    override val identifier: String? = null
    override val onClickEventName: String? = SDUIHeaderComponentConverter.CATEGORY_PAGE_EMPTY_FILTERABLE_PRODUCT_GRID
    override val type: ComponentType? = ComponentType.SIMPLE_TEXT_BANNER
}
