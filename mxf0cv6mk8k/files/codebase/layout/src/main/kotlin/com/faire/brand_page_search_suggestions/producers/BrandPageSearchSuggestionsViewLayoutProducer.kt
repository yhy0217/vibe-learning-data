package com.faire.brand_page_search_suggestions.producers

import com.faire.layout.LayoutSectionEnums.ComponentWidths
import com.faire.layout.SDUISectionFactory
import com.faire.layout.SDUIViewLayoutFactory
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.ResponsiveFloats
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.proto.data.ViewLayout
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val VIEW_INSTANCE_IDENTIFIER = "brand_page_search_suggestions"

@Singleton
internal class BrandPageSearchSuggestionsViewLayoutProducer @Inject constructor() : Producer {
    @Produces
    fun produce(
        containers: List<Component>,
        @RequestId requestId: String,
    ): ViewLayout {
        val fullWidthPerComponent = List(containers.size) { ComponentWidths.FULL_WIDTH.width }
        val layout = SDUISectionFactory.createFlowLayout(
            componentWidths = ResponsiveFloats(
                mobileAndAbove = fullWidthPerComponent,
                tabletAndAbove = fullWidthPerComponent,
                desktopAndAbove = fullWidthPerComponent,
                xLargeAndAbove = fullWidthPerComponent,
            ),
            rowSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.XS),
            columnSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE),
        )

        val section = SDUISectionFactory.createLayoutSection(
            components = containers,
            layout = layout,
            sectionPosition = 0,
            isRequiredForInteractivity = false,
            style = SectionStyle(
                responsiveHorizontalPadding = ResponsiveSpacing(mobileAndAbove = Spacing.R),
            ),
        )

        return SDUIViewLayoutFactory.createViewLayout(
            sections = listOf(section),
            displayPageType = DisplayPageType.BRAND_PAGE_SEARCH_SUGGESTIONS,
            viewInstanceIdentifier = VIEW_INSTANCE_IDENTIFIER,
            requestId = requestId,
        )
    }
}
