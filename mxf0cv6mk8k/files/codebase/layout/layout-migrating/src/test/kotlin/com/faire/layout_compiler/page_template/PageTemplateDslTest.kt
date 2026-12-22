package com.faire.layout_compiler.page_template

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutSectionEnums.ComponentWidths.FULL_WIDTH
import com.faire.layout.LayoutSectionEnums.ComponentWidths.ONE_FIFTH
import com.faire.layout.LayoutSectionEnums.ComponentWidths.ONE_HALF
import com.faire.layout.LayoutSectionEnums.ComponentWidths.ONE_QUARTER
import com.faire.layout.LayoutSectionEnums.ComponentWidths.ONE_THIRD
import com.faire.layout.ResponsiveValue.Companion.uniform
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private fun PageTemplate.sections(): List<TemplateSection> = sectionsBuilder(SourceComponentMap.empty())

@TagProductArea(ProductArea.SDUI)
internal class PageTemplateDslTest {

    private object TestSources : RecommenderSource() {
        val sourceA = source {}
        val sourceB = source {}
        val sourceC = source {}
    }

    private fun testContext() = object : UnimplementedLayoutCompilerContext() {
        override val layoutCompilerName: String = "test"
    }

    @Test
    fun `flowSection produces Flow with component groups in order`() {
        val template = pageTemplate(TestSources) { sources, _ ->
            flowSection(isRequiredForInteractivity = false) {
                componentGroup(source = sources.sourceA) {
                    responsive(
                        mobileAndAbove = display(count = 2, width = ONE_HALF),
                        tabletAndAbove = display(count = 3, width = ONE_THIRD),
                        desktopAndAbove = display(count = 4, width = ONE_QUARTER),
                        xLargeAndAbove = display(count = 5, width = ONE_FIFTH),
                    )
                }
                componentGroup(source = sources.sourceB) {
                    responsive(
                        mobileAndAbove = display(count = 1, width = FULL_WIDTH),
                        tabletAndAbove = display(count = 1, width = FULL_WIDTH),
                        desktopAndAbove = display(count = 1, width = FULL_WIDTH),
                        xLargeAndAbove = display(count = 1, width = FULL_WIDTH),
                    )
                }
            }
        }

        assertThat(template.sections()).hasSize(1)
        val flow = template.sections()[0] as TemplateSection.Flow
        assertThat(flow.componentGroups).hasSize(2)
        assertThat(flow.componentGroups[0].source).isSameAs(TestSources.sourceA)
        assertThat(flow.componentGroups[0].responsive.mobileAndAbove).isEqualTo(display(count = 2, width = ONE_HALF))
        assertThat(flow.componentGroups[0].responsive.xLargeAndAbove).isEqualTo(display(count = 5, width = ONE_FIFTH))
        assertThat(flow.componentGroups[1].source).isSameAs(TestSources.sourceB)
    }

    @Test
    fun `stackSection produces Stack with StackComponentGroup`() {
        val template = pageTemplate(TestSources) { sources, _ ->
            stackSection(
                isRequiredForInteractivity = false,
                style = SectionStyle(),
                rowSpacing = responsive(mobileAndAbove = Spacing.S, tabletAndAbove = Spacing.S, desktopAndAbove = Spacing.S, xLargeAndAbove = Spacing.S),
            ) {
                componentGroup(source = sources.sourceA) {
                    responsive(
                        mobileAndAbove = 2,
                        tabletAndAbove = 3,
                        desktopAndAbove = 4,
                        xLargeAndAbove = 4,
                    )
                }
            }
        }

        assertThat(template.sections()).hasSize(1)
        val stack = template.sections()[0] as TemplateSection.Stack
        assertThat(stack.componentGroups).hasSize(1)
        assertThat(stack.componentGroups[0].source).isSameAs(TestSources.sourceA)
        assertThat(stack.componentGroups[0].maxComponents.mobileAndAbove).isEqualTo(2)
        assertThat(stack.componentGroups[0].maxComponents.tabletAndAbove).isEqualTo(3)
        assertThat(stack.componentGroups[0].maxComponents.desktopAndAbove).isEqualTo(4)
        assertThat(stack.componentGroups[0].maxComponents.xLargeAndAbove).isEqualTo(4)
    }

    @Test
    fun `stackSection produces Stack with multiple component groups in declaration order`() {
        val template = pageTemplate(TestSources) { sources, _ ->
            stackSection(
                isRequiredForInteractivity = false,
                style = SectionStyle(),
                rowSpacing = responsive(mobileAndAbove = Spacing.S, tabletAndAbove = Spacing.S, desktopAndAbove = Spacing.S, xLargeAndAbove = Spacing.S),
            ) {
                componentGroup(source = sources.sourceA)
                componentGroup(source = sources.sourceB)
                componentGroup(source = sources.sourceC)
            }
        }

        val stack = template.sections()[0] as TemplateSection.Stack
        assertThat(stack.componentGroups).hasSize(3)
        assertThat(stack.componentGroups[0].source).isSameAs(TestSources.sourceA)
        assertThat(stack.componentGroups[1].source).isSameAs(TestSources.sourceB)
        assertThat(stack.componentGroups[2].source).isSameAs(TestSources.sourceC)
    }

    @Test
    fun `columnListSection produces ColumnList with responsive columns and spacing`() {
        val template = pageTemplate(TestSources) { sources, _ ->
            columnListSection(isRequiredForInteractivity = false) {
                responsiveColumns = responsive(
                    mobileAndAbove = columns(column { componentGroup(sources.sourceA); componentGroup(sources.sourceB) }),
                    desktopAndAbove = columns(column { componentGroup(sources.sourceA) }, column { componentGroup(sources.sourceB) }),
                    xLargeAndAbove = columns(column { componentGroup(sources.sourceA) }, column { componentGroup(sources.sourceB) }),
                )
                componentSpacing = responsive(
                    mobileAndAbove = Spacing.R,
                    tabletAndAbove = Spacing.S,
                    desktopAndAbove = Spacing.S,
                    xLargeAndAbove = Spacing.S,
                )
                columnSpacing = uniform(Spacing.S)
            }
        }

        assertThat(template.sections()).hasSize(1)
        val columnList = template.sections()[0] as TemplateSection.ColumnList
        assertThat(columnList.responsiveColumns.mobileAndAbove).hasSize(1)
        assertThat(columnList.responsiveColumns.mobileAndAbove[0].sources)
            .containsExactly(ColumnComponentGroup(TestSources.sourceA), ColumnComponentGroup(TestSources.sourceB))
        assertThat(columnList.responsiveColumns.desktopAndAbove).hasSize(2)
        assertThat(columnList.responsiveColumns.desktopAndAbove[0].sources).containsExactly(ColumnComponentGroup(TestSources.sourceA))
        assertThat(columnList.componentSpacing.mobileAndAbove).isEqualTo(Spacing.R)
        assertThat(columnList.componentSpacing.tabletAndAbove).isEqualTo(Spacing.S)
        assertThat(columnList.columnSpacing.mobileAndAbove).isEqualTo(Spacing.S)
    }

    @Test
    fun `mixed template produces sections in declaration order and allows reusing sources`() {
        val template = pageTemplate(TestSources) { sources, _ ->
            stackSection(
                isRequiredForInteractivity = false,
                style = SectionStyle(),
                rowSpacing = responsive(mobileAndAbove = Spacing.S, tabletAndAbove = Spacing.S, desktopAndAbove = Spacing.S, xLargeAndAbove = Spacing.S),
            ) {
                componentGroup(source = sources.sourceA) {
                    responsive(mobileAndAbove = 2, tabletAndAbove = 2, desktopAndAbove = 2, xLargeAndAbove = 2)
                }
            }
            flowSection(isRequiredForInteractivity = false) {
                componentGroup(source = sources.sourceB) {
                    responsive(
                        mobileAndAbove = display(count = 6, width = ONE_HALF),
                        tabletAndAbove = display(count = 6, width = ONE_THIRD),
                        desktopAndAbove = display(count = 6, width = ONE_QUARTER),
                        xLargeAndAbove = display(count = 6, width = ONE_FIFTH),
                    )
                }
                componentGroup(source = sources.sourceC) {
                    responsive(
                        mobileAndAbove = display(count = 1, width = FULL_WIDTH),
                        tabletAndAbove = display(count = 1, width = FULL_WIDTH),
                        desktopAndAbove = display(count = 1, width = FULL_WIDTH),
                        xLargeAndAbove = display(count = 1, width = FULL_WIDTH),
                    )
                }
                componentGroup(source = sources.sourceB) {
                    responsive(
                        mobileAndAbove = display(count = 6, width = ONE_HALF),
                        tabletAndAbove = display(count = 6, width = ONE_THIRD),
                        desktopAndAbove = display(count = 6, width = ONE_QUARTER),
                        xLargeAndAbove = display(count = 6, width = ONE_FIFTH),
                    )
                }
            }
        }

        assertThat(template.config).isSameAs(TestSources)
        assertThat(template.sections()).hasSize(2)
        assertThat(template.sections()[0]).isInstanceOf(TemplateSection.Stack::class.java)
        val flow = template.sections()[1] as TemplateSection.Flow
        assertThat(flow.componentGroups).hasSize(3)
        assertThat(flow.componentGroups[0].source).isSameAs(TestSources.sourceB)
        assertThat(flow.componentGroups[1].source).isSameAs(TestSources.sourceC)
        assertThat(flow.componentGroups[2].source).isSameAs(TestSources.sourceB)
    }

    @Test
    fun `dynamic template adds sections conditionally based on page number and flags`() {
        fun buildTemplate(pageNumber: Int, extraSectionEnabled: Boolean): PageTemplate {
            val context = testContext().apply { setPageNumber(pageNumber) }
            return pageTemplate(TestSources) { sources, _ ->
                if (context.pageNumber == 1) {
                    stackSection(
                        isRequiredForInteractivity = false,
                        style = SectionStyle(),
                        rowSpacing = responsive(mobileAndAbove = Spacing.S, tabletAndAbove = Spacing.S, desktopAndAbove = Spacing.S, xLargeAndAbove = Spacing.S),
                    ) {
                        componentGroup(source = sources.sourceA) {
                            responsive(mobileAndAbove = 2, tabletAndAbove = 2, desktopAndAbove = 2, xLargeAndAbove = 2)
                        }
                    }
                    if (extraSectionEnabled) {
                        stackSection(
                            isRequiredForInteractivity = false,
                            style = SectionStyle(),
                            rowSpacing = responsive(mobileAndAbove = Spacing.S, tabletAndAbove = Spacing.S, desktopAndAbove = Spacing.S, xLargeAndAbove = Spacing.S),
                        ) {
                            componentGroup(source = sources.sourceC) {
                                responsive(mobileAndAbove = 1, tabletAndAbove = 1, desktopAndAbove = 1, xLargeAndAbove = 1)
                            }
                        }
                    }
                }
                flowSection(isRequiredForInteractivity = false) {
                    componentGroup(source = sources.sourceB) {
                        responsive(
                            mobileAndAbove = display(count = 12, width = ONE_HALF),
                            tabletAndAbove = display(count = 12, width = ONE_THIRD),
                            desktopAndAbove = display(count = 12, width = ONE_QUARTER),
                            xLargeAndAbove = display(count = 12, width = ONE_FIFTH),
                        )
                    }
                }
            }
        }

        val page1WithExtra = buildTemplate(pageNumber = 1, extraSectionEnabled = true)
        assertThat(page1WithExtra.sections()).hasSize(3)
        assertThat((page1WithExtra.sections()[0] as TemplateSection.Stack).componentGroups[0].source)
            .isSameAs(TestSources.sourceA)
        assertThat((page1WithExtra.sections()[1] as TemplateSection.Stack).componentGroups[0].source)
            .isSameAs(TestSources.sourceC)
        assertThat(page1WithExtra.sections()[2]).isInstanceOf(TemplateSection.Flow::class.java)

        val page1WithoutExtra = buildTemplate(pageNumber = 1, extraSectionEnabled = false)
        assertThat(page1WithoutExtra.sections()).hasSize(2)
        assertThat(page1WithoutExtra.sections()[0]).isInstanceOf(TemplateSection.Stack::class.java)

        val page2 = buildTemplate(pageNumber = 2, extraSectionEnabled = true)
        assertThat(page2.sections()).hasSize(1)
        assertThat(page2.sections()[0]).isInstanceOf(TemplateSection.Flow::class.java)
    }
}
