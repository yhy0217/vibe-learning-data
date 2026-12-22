package com.faire.layout

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.SDUISectionFactory
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutComponents
import com.faire.proto.data.ResponsiveComponentLayoutConfig
import com.faire.proto.data.ResponsiveComponentLayoutConfigs
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SDUI)
internal class LayoutComponentsExtensionsTest {
    @Test
    fun `flow layout rendered correctly`() {
        val layoutComponent = LayoutComponents(
            components = listOf(
                Component(id = "idx_0"),
                Component(id = "idx_1"),
                Component(id = "idx_2"),
                Component(id = "idx_3"),
                Component(id = "idx_4"),
            ),
            layout = SDUISectionFactory.createFlowLayout(
                responsiveComponentLayoutConfigs = ResponsiveComponentLayoutConfigs(
                    mobileAndAbove = listOf(
                        ResponsiveComponentLayoutConfig(componentIndex = 3),
                        ResponsiveComponentLayoutConfig(componentIndex = 1),
                        ResponsiveComponentLayoutConfig(componentIndex = 4),
                    ),
                    tabletAndAbove = listOf(
                        ResponsiveComponentLayoutConfig(componentIndex = 0),
                        ResponsiveComponentLayoutConfig(componentIndex = 2),
                    ),
                    desktopAndAbove = listOf(
                        ResponsiveComponentLayoutConfig(componentIndex = 4),
                        ResponsiveComponentLayoutConfig(componentIndex = 2),
                    ),
                    xLargeAndAbove = listOf(
                        ResponsiveComponentLayoutConfig(componentIndex = 0),
                        ResponsiveComponentLayoutConfig(componentIndex = 1),
                        ResponsiveComponentLayoutConfig(componentIndex = 2),
                        ResponsiveComponentLayoutConfig(componentIndex = 3),
                        ResponsiveComponentLayoutConfig(componentIndex = 4),

                    ),
                ),
            ),
        )

        val components = layoutComponent.getComponentsInRenderedOrder()

        // Renders specified elements first, then elements not specified in the original order
        assertThat(components.mobileAndAbove.map { it.id }).containsExactly("idx_3", "idx_1", "idx_4")
        assertThat(components.tabletAndAbove.map { it.id }).containsExactly("idx_0", "idx_2")
        assertThat(components.desktopAndAbove.map { it.id }).containsExactly("idx_4", "idx_2")
        assertThat(components.xLargeAndAbove.map { it.id }).containsExactly("idx_0", "idx_1", "idx_2", "idx_3", "idx_4")
    }
}
