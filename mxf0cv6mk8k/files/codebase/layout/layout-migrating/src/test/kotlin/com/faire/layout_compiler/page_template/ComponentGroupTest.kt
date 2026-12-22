package com.faire.layout_compiler.page_template

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutSectionEnums.ComponentWidths.ONE_HALF
import com.faire.layout.LayoutSectionEnums.ComponentWidths.ONE_QUARTER
import com.faire.layout.ResponsiveValue
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SDUI)
internal class ComponentGroupTest {

    private object TestSources : RecommenderSource() {
        val grid = source {}
        val carousels = source {}
    }

    @Test
    fun `FlowComponentGroup stores source and responsive display`() {
        val responsive = ResponsiveValue.responsive(
            mobileAndAbove = display(count = 4, width = ONE_HALF),
            tabletAndAbove = display(count = 4, width = ONE_QUARTER),
            desktopAndAbove = display(count = 4, width = ONE_QUARTER),
            xLargeAndAbove = display(count = 4, width = ONE_QUARTER),
        )
        val group = FlowComponentGroup(source = TestSources.grid, responsive = responsive)

        assertThat(group.source).isSameAs(TestSources.grid)
        assertThat(group.responsive.mobileAndAbove).isEqualTo(display(count = 4, width = ONE_HALF))
        assertThat(group.responsive.tabletAndAbove).isEqualTo(display(count = 4, width = ONE_QUARTER))
    }

    @Test
    fun `StackComponentGroup stores source and maxComponents`() {
        val maxComponents = ResponsiveValue.responsive(
            mobileAndAbove = 2,
            tabletAndAbove = 3,
            desktopAndAbove = 4,
            xLargeAndAbove = 5,
        )
        val group = StackComponentGroup(source = TestSources.carousels, maxComponents = maxComponents)

        assertThat(group.source).isSameAs(TestSources.carousels)
        assertThat(group.maxComponents.mobileAndAbove).isEqualTo(2)
        assertThat(group.maxComponents.xLargeAndAbove).isEqualTo(5)
    }

    @Test
    fun `FlowComponentGroup with zero count on a viewport is valid`() {
        val responsive = ResponsiveValue.responsive(
            mobileAndAbove = display(count = 0, width = ONE_HALF),
            tabletAndAbove = display(count = 4, width = ONE_QUARTER),
            desktopAndAbove = display(count = 4, width = ONE_QUARTER),
            xLargeAndAbove = display(count = 4, width = ONE_QUARTER),
        )
        val group = FlowComponentGroup(source = TestSources.grid, responsive = responsive)
        assertThat(group.responsive.mobileAndAbove.count).isEqualTo(0)
    }
}
