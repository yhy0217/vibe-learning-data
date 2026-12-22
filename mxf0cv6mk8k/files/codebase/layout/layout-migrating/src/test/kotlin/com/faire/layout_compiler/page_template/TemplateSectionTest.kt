package com.faire.layout_compiler.page_template

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutSectionEnums.ComponentWidths
import com.faire.layout.ResponsiveValue.Companion.responsive
import com.faire.layout.ResponsiveValue.Companion.uniform
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SDUI)
internal class TemplateSectionTest {

    private object TestSources : RecommenderSource() {
        val a: Source = source {}
        val b: Source = source {}
    }

    // region Flow

    @Test
    fun `Flow construction and field access`() {
        val group = FlowComponentGroup(
            source = TestSources.a,
            responsive = responsive(
                mobileAndAbove = display(count = 1, width = ComponentWidths.FULL_WIDTH),
                tabletAndAbove = display(count = 3, width = ComponentWidths.ONE_THIRD),
                desktopAndAbove = display(count = 3, width = ComponentWidths.ONE_THIRD),
                xLargeAndAbove = display(count = 3, width = ComponentWidths.ONE_THIRD),
            ),
        )
        val section = TemplateSection.Flow(componentGroups = listOf(group), isRequiredForInteractivity = false)

        assertThat(section.componentGroups).hasSize(1)
        assertThat(section.componentGroups[0].source).isSameAs(TestSources.a)
        assertThat(section.componentGroups[0].responsive.mobileAndAbove.count).isEqualTo(1)
        assertThat(section.componentGroups[0].responsive.mobileAndAbove.width).isEqualTo(ComponentWidths.FULL_WIDTH)
        assertThat(section.componentGroups[0].responsive.tabletAndAbove.count).isEqualTo(3)
        assertThat(section.componentGroups[0].responsive.tabletAndAbove.width).isEqualTo(ComponentWidths.ONE_THIRD)
    }

    // endregion

    // region Stack

    @Test
    fun `Stack construction and field access`() {
        val maxComponents = responsive(
            mobileAndAbove = 4,
            tabletAndAbove = 4,
            desktopAndAbove = 4,
            xLargeAndAbove = 4,
        )
        val componentGroup = StackComponentGroup(source = TestSources.a, maxComponents = maxComponents)
        val section = TemplateSection.Stack(
            componentGroups = listOf(componentGroup),
            isRequiredForInteractivity = false,
            style = SectionStyle(),
            rowSpacing = uniform(Spacing.S),
        )

        assertThat(section.componentGroups[0].source).isSameAs(TestSources.a)
        assertThat(section.componentGroups[0].maxComponents.mobileAndAbove).isEqualTo(4)
        assertThat(section.componentGroups[0].maxComponents.xLargeAndAbove).isEqualTo(4)
    }

    // endregion

    // region ColumnList

    @Test
    fun `ColumnList construction and field access`() {
        val responsiveColumns = responsive(
            mobileAndAbove = columns(column { componentGroup(TestSources.a); componentGroup(TestSources.b) }),
            tabletAndAbove = columns(column { componentGroup(TestSources.a) }, column { componentGroup(TestSources.b) }),
            desktopAndAbove = columns(column { componentGroup(TestSources.a) }, column { componentGroup(TestSources.b) }),
            xLargeAndAbove = columns(column { componentGroup(TestSources.a) }, column { componentGroup(TestSources.b) }),
        )
        val section = TemplateSection.ColumnList(
            responsiveColumns = responsiveColumns,
            componentSpacing = responsive(
                mobileAndAbove = Spacing.R,
                tabletAndAbove = Spacing.S,
                desktopAndAbove = Spacing.S,
                xLargeAndAbove = Spacing.S,
            ),
            columnSpacing = uniform(Spacing.S),
            isRequiredForInteractivity = false,
        )

        assertThat(section.responsiveColumns.mobileAndAbove).hasSize(1)
        assertThat(section.responsiveColumns.mobileAndAbove[0].sources).containsExactly(ColumnComponentGroup(TestSources.a), ColumnComponentGroup(TestSources.b))
        assertThat(section.responsiveColumns.desktopAndAbove).hasSize(2)
        assertThat(section.responsiveColumns.desktopAndAbove[0].sources).containsExactly(ColumnComponentGroup(TestSources.a))
        assertThat(section.responsiveColumns.desktopAndAbove[1].sources).containsExactly(ColumnComponentGroup(TestSources.b))
        assertThat(section.componentSpacing.mobileAndAbove).isEqualTo(Spacing.R)
        assertThat(section.columnSpacing.mobileAndAbove).isEqualTo(Spacing.S)
    }

    @Test
    fun `Column construction and field access`() {
        val col = TemplateSection.ColumnList.Column(sources = listOf(ColumnComponentGroup(TestSources.a), ColumnComponentGroup(TestSources.b)))
        assertThat(col.sources).containsExactly(ColumnComponentGroup(TestSources.a), ColumnComponentGroup(TestSources.b))
    }

    @Test
    fun `columns and column helpers`() {
        val cols = columns(column { componentGroup(TestSources.a) }, column { componentGroup(TestSources.b) })
        assertThat(cols).hasSize(2)
        assertThat(cols[0].sources).containsExactly(ColumnComponentGroup(TestSources.a))
        assertThat(cols[1].sources).containsExactly(ColumnComponentGroup(TestSources.b))
    }

    // endregion
}
