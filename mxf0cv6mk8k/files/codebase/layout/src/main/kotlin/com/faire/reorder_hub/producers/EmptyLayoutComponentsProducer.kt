package com.faire.reorder_hub.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.session.SessionData
import com.faire.layout.SDUISectionFactory
import com.faire.layout.general_components.HeaderCommunityComponentResolver
import com.faire.layout.general_components.NoResultsHeaderComponentBuilder
import com.faire.layout.page_template.PageTemplateSelector
import com.faire.layout.server_driven_ui_converters.utils.SDUITextSiblingDualWriter
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Action
import com.faire.proto.data.ClearFilterAction
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutComponents
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.RequestPaginationData
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

@Singleton
internal class EmptyLayoutComponentsProducer @Inject constructor(
    private val pageTemplateSelector: PageTemplateSelector,
    private val stringTranslator: StringTranslator,
    private val headerCommunityComponentResolver: HeaderCommunityComponentResolver,
    private val sduiTextSiblingDualWriter: SDUITextSiblingDualWriter,
) : Producer {
    @Produces
    fun produces(
        @RequestId requestId: String,
        @Query query: String?,
        @FilterKeys filterKeys: List<String>,
        paginationData: RequestPaginationData,
        productTokens: List<Token<PRODUCT>>,
        flowLayoutSpacing: ReorderHubFlowLayoutSpacing,
        sessionData: SessionData,
    ): LayoutComponents? {
        if (productTokens.isNotEmpty()) return null
        val pageNumber = requireNotNull(paginationData.pageNumber) { "Fetching reorder hub empty state without page number" }

        val noResultsHeaderComponent = buildNoResultsHeaderComponent(
            query = query,
            filterKeys = filterKeys,
            requestId = requestId,
            useHeaderCommunityComponent = headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(sessionData),
        )

        val emptyPageTemplate = pageTemplateSelector.getEmptyTemplate(pageNumber.toInt())
        val layoutConfig = emptyPageTemplate.getFPSLayoutConfig(
            aboveFilterBarLayoutComponents = null,
            components = listOf(noResultsHeaderComponent),
        ).layoutConfig

        return LayoutComponents(
            components = listOf(noResultsHeaderComponent),
            layout = SDUISectionFactory.createFlowLayout(
                responsiveComponentLayoutConfigs = layoutConfig,
                rowSpacing = flowLayoutSpacing.rowSpacing,
                columnSpacing = flowLayoutSpacing.columnSpacing,
            ),
        )
    }

    private fun buildNoResultsHeaderComponent(
        query: String?,
        filterKeys: List<String>,
        requestId: String,
        useHeaderCommunityComponent: Boolean,
    ): Component {
        return when {
            filterKeys.isNotEmpty() -> {
                NoResultsHeaderComponentBuilder.buildNoResultsHeader(
                    titleText = stringTranslator.get("layout.server_driven_ui.empty_filter_component_with_filters.title"),
                    subTitleText = stringTranslator.get(
                        key = "layout.server_driven_ui.empty_filter_component_with_filters.description",
                    ),
                    subTitleCtaText = stringTranslator.get("layout.server_driven_ui.empty_filter_component_with_filters.cta"),
                    suffixCTAOnClick = listOf(
                        Action(clearFilter = ClearFilterAction()),
                        Action(
                            logEvent = LoggingAction(
                                eventName = "retailers-filter_clear-click",
                                parameters = listOf("Reorder Hub", "no_results_clear_all", ""),
                            ),
                        ),
                    ),
                    requestId = requestId,
                    settingsToAssignOnNoResults = setOf(),
                    useHeaderCommunityComponent = useHeaderCommunityComponent,
                    sduiTextSiblingDualWriter = sduiTextSiblingDualWriter,
                )
            }
            !query.isNullOrEmpty() -> {
                NoResultsHeaderComponentBuilder.buildNoResultsHeader(
                    titleText = stringTranslator.get(
                        key = "layout.server_driven_ui.empty_filter_component_without_filters.title",
                        query,
                    ),
                    subTitleText = stringTranslator.get(
                        key = "layout.server_driven_ui.empty_filter_component_without_filters.sub_title",
                    ),
                    requestId = requestId,
                    settingsToAssignOnNoResults = setOf(),
                    useHeaderCommunityComponent = useHeaderCommunityComponent,
                    sduiTextSiblingDualWriter = sduiTextSiblingDualWriter,
                )
            }
            else -> {
                NoResultsHeaderComponentBuilder.buildNoResultsHeader(
                    titleText = stringTranslator.get("reorder_hub.empty_state.title"),
                    subTitleText = stringTranslator.get("reorder_hub.empty_state.subtitle"),
                    requestId = requestId,
                    settingsToAssignOnNoResults = setOf(),
                    useHeaderCommunityComponent = useHeaderCommunityComponent,
                    sduiTextSiblingDualWriter = sduiTextSiblingDualWriter,
                )
            }
        }
    }
}

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class EmptyLayoutComponents
