package com.faire.layout.brand_page.producers

import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.brand_page.producers.qualifiers.PageNumber
import com.faire.layout.brand_page.producers.qualifiers.RequestId
import com.faire.layout.brand_page.producers.qualifiers.SearchQuery
import com.faire.layout.general_components.HeaderCommunityComponentResolver
import com.faire.layout.generateLayoutID
import com.faire.layout.server_driven_ui_converters.utils.SDUIHeaderCommunityComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextSiblingDualWriter
import com.faire.layout.server_driven_ui_converters.utils.ifEnabled
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.Component
import com.faire.proto.data.Component.ComponentStyle
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextAccessibilityAttribute.TEXT_ACCESSIBILITY_ATTRIBUTE_H1
import com.faire.proto.data.TextElement
import com.faire.proto.data.TextElement.TextElementStyle
import com.faire.proto.data.TextStyleType
import com.faire.search.SearchBrandProductsClient
import com.faire.search.settings.BrandPageCategoryNavigationUxEligibility
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

private const val BRAND_PAGE_RESULTS_HEADER_COMPONENT_NAME = "brand_page_results_header"
private const val QUERY_RESULTS_MESSAGE_KEY = "layout.brand_page.query_results_message.v2"

@Singleton
internal class BrandPageResultsHeaderProducer @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val settings: Settings,
    private val headerCommunityComponentResolver: HeaderCommunityComponentResolver,
    private val sduiTextSiblingDualWriter: SDUITextSiblingDualWriter,
) : Producer {
    @Produces
    fun produces(
        @SearchQuery query: String?,
        @PageNumber pageNumber: Long,
        searchResponse: SearchBrandProductsClient.SearchBrandProductResponse,
        @RequestId requestId: String,
        sessionData: SessionData,
    ): Component? {
        val trimmedQuery = query?.takeIf { it.isNotBlank() } ?: return null
        if (pageNumber != 1L) return null
        if ((searchResponse.paginationData.totalResults ?: 0L) <= 0L) return null

        val isInNavUxTreatment = BrandPageCategoryNavigationUxEligibility.isEnabled(settings, sessionData)
        if (!isInNavUxTreatment) return null

        val text = stringTranslator.get(
            QUERY_RESULTS_MESSAGE_KEY,
            mapOf("query" to trimmedQuery),
        )
        val isGridImmersionEnabled = RetailerSessionData.fromSessionData(sessionData)
            ?.let { settings.get(it, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103) }
            ?: false
        return buildResultsHeaderComponent(
            requestId = requestId,
            text = text,
            sessionData = sessionData,
            horizontalSpacing = if (isGridImmersionEnabled) Spacing.R else Spacing.SPACING_NONE,
        )
    }

    private fun buildResultsHeaderComponent(
        requestId: String,
        text: String,
        sessionData: SessionData,
        horizontalSpacing: Spacing,
    ): Component {
        val useHeaderCommunityComponent =
            headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(sessionData)

        return Component(
            id = generateLayoutID(),
            style = ComponentStyle(
                contentWidth = ContentWidth.DESKTOP_XLARGE,
                responsiveHorizontalSpacing = ResponsiveSpacing(mobileAndAbove = horizontalSpacing),
                responsiveTopSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.S),
                responsiveBottomSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.S),
            ),
            headerComponent = if (useHeaderCommunityComponent) {
                null
            } else {
                HeaderComponent(
                    // TODO: Remove the legacy title at SDUIText dual-write cleanup.
                    title = TextElement(
                        style = TextElementStyle(type = TextStyleType.PAGE_HEADER),
                        text = text,
                    ),
                    titleElement = sduiTextSiblingDualWriter.ifEnabled {
                        SDUITextFactory.createSDUIText(
                            content = text,
                            type = TextStyleType.PAGE_HEADER,
                            textAccessibilityAttribute = TEXT_ACCESSIBILITY_ATTRIBUTE_H1,
                        )
                    },
                )
            },
            headerCommunityComponent = if (useHeaderCommunityComponent) {
                SDUIHeaderCommunityComponentFactory.buildHeaderCommunityComponent(
                    title = SDUITextFactory.createSDUIText(
                        content = text,
                        type = TextStyleType.PAGE_HEADER,
                    ),
                )
            } else {
                null
            },
            loggingData = ComponentLoggingData(
                componentName = BRAND_PAGE_RESULTS_HEADER_COMPONENT_NAME,
                requestId = requestId,
                componentContainerDefinition = null,
            ),
        )
    }
}

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
internal annotation class BrandPageResultsHeader
