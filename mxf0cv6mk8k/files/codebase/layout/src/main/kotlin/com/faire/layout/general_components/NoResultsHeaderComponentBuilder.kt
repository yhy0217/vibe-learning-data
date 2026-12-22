package com.faire.layout.general_components

import com.faire.layout.generateLayoutID
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextSiblingDualWriter
import com.faire.layout.server_driven_ui_converters.utils.ifEnabled
import com.faire.layout.server_driven_ui_converters.utils.toSDUITextSibling
import com.faire.proto.data.Action
import com.faire.proto.data.Component
import com.faire.proto.data.Component.ComponentStyle
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.HeaderCommunityComponent
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextAccessibilityAttribute.TEXT_ACCESSIBILITY_ATTRIBUTE_H1
import com.faire.proto.data.TextAccessibilityAttribute.TEXT_ACCESSIBILITY_ATTRIBUTE_P
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextElement
import com.faire.proto.data.TextElement.TextElementStyle
import com.faire.proto.data.TextJustification
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.TextElement.TextDecorator as LegacyTextDecorator

internal object NoResultsHeaderComponentBuilder {
    fun buildNoResultsHeader(
        titleText: String,
        subTitleText: String,
        subTitleCtaText: String? = null,
        suffixCTAOnClick: List<Action> = listOf(),
        requestId: String,
        settingsToAssignOnNoResults: Set<String>,
        useHeaderCommunityComponent: Boolean,
        sduiTextSiblingDualWriter: SDUITextSiblingDualWriter,
    ): Component {
        return if (useHeaderCommunityComponent) {
            buildNoResultsHeaderCommunityComponent(
                titleText = titleText,
                subTitleText = subTitleText,
                subTitleCtaText = subTitleCtaText,
                suffixCTAOnClick = suffixCTAOnClick,
                requestId = requestId,
                settingsToAssignOnNoResults = settingsToAssignOnNoResults,
            )
        } else {
            buildNoResultsHeaderComponent(
                titleText = titleText,
                subTitleText = subTitleText,
                subTitleCtaText = subTitleCtaText,
                suffixCTAOnClick = suffixCTAOnClick,
                requestId = requestId,
                settingsToAssignOnNoResults = settingsToAssignOnNoResults,
                sduiTextSiblingDualWriter = sduiTextSiblingDualWriter,
            )
        }
    }

    fun buildNoResultsHeaderComponent(
        titleText: String,
        subTitleText: String,
        subTitleCtaText: String? = null,
        suffixCTAOnClick: List<Action> = listOf(),
        requestId: String,
        settingsToAssignOnNoResults: Set<String>,
        sduiTextSiblingDualWriter: SDUITextSiblingDualWriter,
    ): Component {
        val subTitle = TextElement(
            style = TextElementStyle(
                type = TextStyleType.PARAGRAPH,
                textJustification = TextJustification.CENTER,
            ),
            text = subTitleText,
            suffixCTA = subTitleCtaText,
            suffixCTAOnClick = suffixCTAOnClick,
        )
        val titleElement = sduiTextSiblingDualWriter.ifEnabled {
            SDUITextFactory.createSDUIText(
                content = titleText,
                type = TextStyleType.SUBHEADING,
                decorators = listOf(TextDecorator.EMPHASIS),
                textAccessibilityAttribute = TEXT_ACCESSIBILITY_ATTRIBUTE_H1,
                textJustification = TextJustification.CENTER,
            )
        }
        val subTitleElement = sduiTextSiblingDualWriter.ifEnabled {
            subTitle.toSDUITextSibling(TEXT_ACCESSIBILITY_ATTRIBUTE_P)
        }

        return wrapNoResultsHeader(
            requestId = requestId,
            settingsToAssignOnNoResults = settingsToAssignOnNoResults,
            headerComponent = HeaderComponent(
                // TODO: Remove the legacy title and subTitle at SDUIText dual-write cleanup.
                title = TextElement(
                    style = TextElementStyle(
                        type = TextStyleType.SUBHEADING,
                        decorator = LegacyTextDecorator.EMPHASIS,
                        textJustification = TextJustification.CENTER,
                    ),
                    text = titleText,
                ),
                subTitle = subTitle,
                titleElement = titleElement,
                subTitleElement = subTitleElement,
            ),
        )
    }

    private fun buildNoResultsHeaderCommunityComponent(
        titleText: String,
        subTitleText: String,
        subTitleCtaText: String? = null,
        suffixCTAOnClick: List<Action> = listOf(),
        requestId: String,
        settingsToAssignOnNoResults: Set<String>,
    ): Component {
        return wrapNoResultsHeader(
            requestId = requestId,
            settingsToAssignOnNoResults = settingsToAssignOnNoResults,
            headerCommunityComponent = NoResultsHeaderCommunityComponentFactory.buildHeaderCommunityComponent(
                titleText = titleText,
                subTitleText = subTitleText,
                subTitleCtaText = subTitleCtaText,
                suffixCTAOnClick = suffixCTAOnClick,
            ),
        )
    }

    private fun wrapNoResultsHeader(
        requestId: String,
        settingsToAssignOnNoResults: Set<String>,
        headerComponent: HeaderComponent? = null,
        headerCommunityComponent: HeaderCommunityComponent? = null,
    ): Component {
        return Component(
            id = generateLayoutID(),
            style = ComponentStyle(
                bottomSpacing = Spacing.XXXL,
                contentWidth = ContentWidth.DESKTOP_XLARGE,
                topSpacing = Spacing.XXXL,
                horizontalSpacing = Spacing.R,
            ),
            isRequiredForInteractivity = true,
            headerComponent = headerComponent,
            headerCommunityComponent = headerCommunityComponent,
            loggingData = ComponentLoggingData(
                componentName = "NO_RESULTS_HEADER_COMPONENT",
                componentPosition = 1,
                requestId = requestId,
                componentContainerDefinition = null, // Doesn't contain product or brand tiles
            ),
            onView = settingsToAssignOnNoResults.toAssignSettingActions(),
        )
    }
}
