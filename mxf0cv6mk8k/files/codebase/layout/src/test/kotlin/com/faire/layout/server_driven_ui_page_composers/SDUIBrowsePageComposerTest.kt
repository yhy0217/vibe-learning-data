package com.faire.layout.server_driven_ui_page_composers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.server_driven_ui_converters.utils.SDUIHeaderCommunityComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.proto.data.Component
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.Spacing
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val MULTI_IMAGE_TITLE_BANNER_HEADER_STYLE = Component.ComponentStyle(
    horizontalSpacing = Spacing.R,
    topSpacing = Spacing.SPACING_NONE,
    bottomSpacing = Spacing.R,
)

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class SDUIBrowsePageComposerTest {
    private val composer = SDUIBrowsePageComposer(
        browsePageTitleProvider = mockk(relaxed = true),
        actionScopedRequestInformation = mockk(relaxed = true),
        navigationTreeService = mockk(relaxed = true),
        tracer = mockk(relaxed = true),
        pageTemplateSelector = mockk(relaxed = true),
        headerCommunityComponentResolver = mockk(relaxed = true),
        categoryPageGridHelper = mockk(relaxed = true),
        scrollAwayFilterBarModeResolver = mockk(relaxed = true),
    )

    @Test
    fun `a community header right above the product grid sits flush against it like a legacy header`() {
        val legacyHeader = Component(
            headerComponent = HeaderComponent(),
            style = MULTI_IMAGE_TITLE_BANNER_HEADER_STYLE,
        )
        val communityHeader = Component(
            headerCommunityComponent = SDUIHeaderCommunityComponentFactory.buildHeaderCommunityComponent(
                title = SDUITextFactory.createSDUIText(content = "Community"),
            ),
            style = MULTI_IMAGE_TITLE_BANNER_HEADER_STYLE,
        )

        val legacyHeaderStyle = adjustedStyleFor(legacyHeader)
        val communityHeaderStyle = adjustedStyleFor(communityHeader)

        assertThat(communityHeaderStyle).isEqualTo(legacyHeaderStyle)
        assertThat(communityHeaderStyle.bottomSpacing).isEqualTo(Spacing.SPACING_NONE)
    }

    private fun adjustedStyleFor(header: Component): Component.ComponentStyle =
        composer.maybeAdjustSpacingForPage(listOf(header), request = null).single().style!!
}
