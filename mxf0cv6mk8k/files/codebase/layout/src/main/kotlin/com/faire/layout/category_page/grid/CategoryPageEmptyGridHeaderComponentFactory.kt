package com.faire.layout.category_page.grid

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.general_components.NoResultsHeaderCommunityComponentFactory
import com.faire.layout.general_components.toAssignSettingActions
import com.faire.layout.server_driven_ui_converters.components.SDUIHeaderComponentConverter
import com.faire.layout.server_driven_ui_converters.components.buildHeaderComponentWithSDUIText
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.proto.data.Action
import com.faire.proto.data.ClearFilterAction
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextElement
import com.faire.proto.data.TextJustification
import com.faire.proto.data.TextStyleType

private const val SIMPLE_TEXT_BANNER_COMPONENT_TYPE = "SIMPLE_TEXT_BANNER"

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal object CategoryPageEmptyGridHeaderComponentFactory {
    data class EmptyGridCopy(
        val title: String,
        val description: String,
        val clearFiltersCta: String?,
    )

    fun buildComponent(
        copy: EmptyGridCopy,
        requestId: String,
        settingNamesToAssignOnView: Set<String>,
        useHeaderCommunityComponent: Boolean,
        isMobileApp: Boolean,
    ): Component {
        val componentName = SDUIHeaderComponentConverter.CATEGORY_PAGE_EMPTY_FILTERABLE_PRODUCT_GRID
        val container = SDUIComponentContainerFactory.createContainer(
            componentType = SIMPLE_TEXT_BANNER_COMPONENT_TYPE,
            styleSpec = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                verticalSpacing = SDUIComponentContainerFactory.VerticalSpacing.SimpleSpacing(
                    topSpacing = Spacing.XXXL,
                    bottomSpacing = Spacing.XXXL,
                ),
                horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.SimpleSpacing(Spacing.R),
            ),
            loggingSpec = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = componentName,
                componentInstanceIdentifier = null,
                requiredForPageLoadAnalytics = true,
                requestId = requestId,
                componentContainerData = ComponentContainerDefinitionConverter.toComponentContainerData(componentName),
            ),
            onView = settingNamesToAssignOnView.toAssignSettingActions(),
        )
        val clearFiltersOnClick = listOf(Action(clearFilter = ClearFilterAction()))

        return if (useHeaderCommunityComponent) {
            container.copy(
                headerCommunityComponent = NoResultsHeaderCommunityComponentFactory.buildHeaderCommunityComponent(
                    titleText = copy.title,
                    subTitleText = copy.description,
                    subTitleCtaText = copy.clearFiltersCta,
                    suffixCTAOnClick = clearFiltersOnClick,
                ),
            )
        } else {
            container.copy(
                headerComponent = buildHeaderComponentWithSDUIText(
                    title = TextElement(
                        text = copy.title,
                        style = TextElement.TextElementStyle(
                            type = if (isMobileApp) TextStyleType.SUBHEADING else TextStyleType.PARAGRAPH,
                            decorator = TextElement.TextDecorator.EMPHASIS,
                            textJustification = TextJustification.CENTER,
                            color = ColorTokenKey.CORE_TEXT_PRIMARY,
                        ),
                    ),
                    subtitle = TextElement(
                        text = copy.description,
                        style = TextElement.TextElementStyle(
                            type = TextStyleType.PARAGRAPH,
                            textJustification = TextJustification.CENTER,
                            color = ColorTokenKey.CORE_TEXT_PRIMARY,
                        ),
                        suffixCTA = copy.clearFiltersCta,
                        suffixCTAOnClick = if (copy.clearFiltersCta != null) clearFiltersOnClick else listOf(),
                    ),
                    tagline = null,
                ),
            )
        }
    }
}
