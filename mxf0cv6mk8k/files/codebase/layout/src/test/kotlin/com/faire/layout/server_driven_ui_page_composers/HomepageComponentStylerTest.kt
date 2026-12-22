package com.faire.layout.server_driven_ui_page_composers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.Spacing
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SDUI)
internal class HomepageComponentStylerTest {
    @Test
    fun `applyContentWidth returns components unchanged for mobile clients`() {
        val components = listOf(
            componentNamed("homepage_shortcuts"),
            componentNamed("homepage_grow_with_faire_banner"),
            componentNamed("recently_visited_products_jump_back_in"),
        )

        assertThat(HomepageComponentStyler.applyContentWidth(components, isMobileApp = true))
            .isEqualTo(components)
    }

    @Test
    fun `applyContentWidth sets DESKTOP_XLARGE on web components`() {
        val components = listOf(
            componentNamed("homepage_shortcuts"),
            componentNamed("recently_visited_products_jump_back_in"),
        )

        val styled = HomepageComponentStyler.applyContentWidth(components, isMobileApp = false)

        assertThat(styled).hasSize(2)
        assertThat(styled.map { it.style?.contentWidth })
            .containsOnly(ContentWidth.DESKTOP_XLARGE)
    }

    @Test
    fun `applyContentWidth leaves grow-with-faire banner contentWidth null on web`() {
        val components = listOf(
            componentNamed("homepage_shortcuts"),
            componentNamed("homepage_grow_with_faire_banner"),
        )

        val styled = HomepageComponentStyler.applyContentWidth(components, isMobileApp = false)

        assertThat(styled[0].style?.contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
        assertThat(styled[1].style?.contentWidth).isNull()
    }

    @Test
    fun `applyContentWidth leaves any grow-with-faire-banner-prefixed component contentWidth null on web`() {
        val components = listOf(
            componentNamed("homepage_grow_with_faire_banner_variant_a"),
            componentNamed("homepage_grow_with_faire_banner"),
        )

        val styled = HomepageComponentStyler.applyContentWidth(components, isMobileApp = false)

        assertThat(styled.map { it.style?.contentWidth }).containsOnly(null)
    }

    @Test
    fun `applyContentWidth preserves existing component style fields`() {
        val existingStyle = Component.ComponentStyle(horizontalSpacing = Spacing.XL)
        val component = Component(
            loggingData = ComponentLoggingData(componentName = "homepage_shortcuts"),
            style = existingStyle,
        )

        val styled = HomepageComponentStyler.applyContentWidth(listOf(component), isMobileApp = false)

        with(styled.single().style!!) {
            assertThat(contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
            assertThat(horizontalSpacing).isEqualTo(Spacing.XL)
        }
    }

    @Test
    fun `applyContentWidth creates style when component has none on web`() {
        val component = Component(
            loggingData = ComponentLoggingData(componentName = "homepage_shortcuts"),
            style = null,
        )

        val styled = HomepageComponentStyler.applyContentWidth(listOf(component), isMobileApp = false)

        assertThat(styled.single().style?.contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
    }

    @Test
    fun `applyContentWidth tolerates components with null loggingData on web`() {
        val component = Component(loggingData = null)

        val styled = HomepageComponentStyler.applyContentWidth(listOf(component), isMobileApp = false)

        assertThat(styled.single().style?.contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
    }

    private fun componentNamed(name: String): Component {
        return Component(loggingData = ComponentLoggingData(componentName = name))
    }
}
