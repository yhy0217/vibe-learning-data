package com.faire.layout.general_components

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.server_driven_ui_converters.utils.testSDUITextSiblingDualWriter
import com.faire.proto.data.Action
import com.faire.proto.data.Component
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.TextAccessibilityAttribute.TEXT_ACCESSIBILITY_ATTRIBUTE_H1
import com.faire.proto.data.TextAccessibilityAttribute.TEXT_ACCESSIBILITY_ATTRIBUTE_P
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val TITLE_TEXT = "Title"
private const val SUBTITLE_TEXT = "Subtitle"
private const val SUBTITLE_CTA_TEXT = "Subtitle CTA"
private const val REQUEST_ID = "request-id"
private val CLEAR_FILTERS_ACTION = Action(navigate = NavigateAction(link = "/search"))

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class NoResultsHeaderComponentBuilderTest {
    @Test
    fun `header sends SDUIText siblings when dual write is enabled`() {
        val header = buildHeader(isDualWriteEnabled = true).headerComponent!!

        with(header) {
            assertThat(titleElement)
                .isEqualTo(SDUITextFactory.convertTextElementToSDUIText(title!!, TEXT_ACCESSIBILITY_ATTRIBUTE_H1))
            assertThat(subTitleElement)
                .isEqualTo(SDUITextFactory.convertTextElementToSDUIText(subTitle!!, TEXT_ACCESSIBILITY_ATTRIBUTE_P))
        }
        with(header.subTitleElement!!.slateTextSegments.last()) {
            assertThat(content).isEqualTo("\n$SUBTITLE_CTA_TEXT")
            assertThat(textOnClick).containsExactly(CLEAR_FILTERS_ACTION)
        }
    }

    @Test
    fun `header sends only legacy text when dual write is disabled`() {
        val header = buildHeader(isDualWriteEnabled = false).headerComponent!!

        with(header) {
            assertThat(title!!.text).isEqualTo(TITLE_TEXT)
            assertThat(titleElement).isNull()
            assertThat(subTitleElement).isNull()
        }
    }

    private fun buildHeader(isDualWriteEnabled: Boolean): Component {
        return NoResultsHeaderComponentBuilder.buildNoResultsHeader(
            titleText = TITLE_TEXT,
            subTitleText = SUBTITLE_TEXT,
            subTitleCtaText = SUBTITLE_CTA_TEXT,
            suffixCTAOnClick = listOf(CLEAR_FILTERS_ACTION),
            requestId = REQUEST_ID,
            settingsToAssignOnNoResults = setOf(),
            useHeaderCommunityComponent = false,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(isEnabled = isDualWriteEnabled),
        )
    }
}
