package com.faire.layout_compiler.page_template

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout_compiler.ComponentRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.Spacing
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.reflect.KClass

@TagProductArea(ProductArea.SDUI)
internal class ColumnSectionRendererTest {

    private object TestSources : RecommenderSource() {
        val suggestions = source { recommender<FakeSuggestionsRecommender>() }
        val missions = source { recommender<FakeMissionsRecommender>() }
    }

    private fun component(name: String): Component = Component(
        loggingData = ComponentLoggingData(componentName = name),
    )

    private fun makeConsumers(
        suggestionComponents: List<Component> = listOf(),
        missionComponents: List<Component> = listOf(),
    ): ViewportConsumers {
        val producerOutput: Map<KClass<out ComponentRecommender<*, *>>, List<Component>> = mapOf(
            FakeSuggestionsRecommender::class to suggestionComponents,
            FakeMissionsRecommender::class to missionComponents,
        )
        val sourceComponentMap = SourceComponentMap.create(
            producerOutput = producerOutput,
            sources = listOf(TestSources.suggestions, TestSources.missions),
        )
        return ViewportConsumers(sourceComponentMap)
    }

    @Test
    fun `single column - all components placed in one column for all viewports`() {
        val components = (1..3).map { component("c$it") }
        val section = pageTemplate(TestSources) { sources, _ ->
            columnListSection(isRequiredForInteractivity = false) {
                responsiveColumns = responsive(
                    mobileAndAbove = columns(column { componentGroup(sources.suggestions) }),
                )
                componentSpacing = responsive(
                    mobileAndAbove = Spacing.S,
                    tabletAndAbove = Spacing.S,
                    desktopAndAbove = Spacing.S,
                    xLargeAndAbove = Spacing.S,
                )
                columnSpacing = responsive(
                    mobileAndAbove = Spacing.S,
                    tabletAndAbove = Spacing.S,
                    desktopAndAbove = Spacing.S,
                    xLargeAndAbove = Spacing.S,
                )
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.ColumnList
        val consumers = makeConsumers(suggestionComponents = components)

        val result = renderColumnSection(section, consumers, sectionPosition = 1)

        assertThat(result).isNotNull()
        val layoutSection = result!!.layoutSection!!
        assertThat(layoutSection.components)
            .extracting<String> { it.loggingData!!.componentName!! }
            .containsExactly("c1", "c2", "c3")

        val cols = layoutSection.layout!!.columnListLayout!!.responsiveColumns!!
        assertThat(cols.mobileAndAbove).hasSize(1)
        assertThat(cols.mobileAndAbove[0].componentIndices).containsExactly(0, 1, 2)
        assertThat(cols.desktopAndAbove[0].componentIndices).containsExactly(0, 1, 2)
    }

    @Test
    fun `two columns with different source assignments`() {
        val suggestions = (1..3).map { component("s$it") }
        val missions = (1..2).map { component("m$it") }
        val section = pageTemplate(TestSources) { sources, _ ->
            columnListSection(isRequiredForInteractivity = false) {
                responsiveColumns = responsive(
                    mobileAndAbove = columns(column { componentGroup(sources.suggestions) }, column { componentGroup(sources.missions) }),
                )
                componentSpacing = responsive(
                    mobileAndAbove = Spacing.S,
                    tabletAndAbove = Spacing.S,
                    desktopAndAbove = Spacing.S,
                    xLargeAndAbove = Spacing.S,
                )
                columnSpacing = responsive(
                    mobileAndAbove = Spacing.R,
                    tabletAndAbove = Spacing.R,
                    desktopAndAbove = Spacing.R,
                    xLargeAndAbove = Spacing.R,
                )
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.ColumnList
        val consumers = makeConsumers(suggestionComponents = suggestions, missionComponents = missions)

        val result = renderColumnSection(section, consumers, sectionPosition = 1)

        assertThat(result).isNotNull()
        val layoutSection = result!!.layoutSection!!
        // canonical list: suggestions first (0,1,2) then missions (3,4)
        assertThat(layoutSection.components)
            .extracting<String> { it.loggingData!!.componentName!! }
            .containsExactly("s1", "s2", "s3", "m1", "m2")

        val mobileColumns = layoutSection.layout!!.columnListLayout!!.responsiveColumns!!.mobileAndAbove
        assertThat(mobileColumns).hasSize(2)
        assertThat(mobileColumns[0].componentIndices).containsExactly(0, 1, 2)
        assertThat(mobileColumns[1].componentIndices).containsExactly(3, 4)
    }

    @Test
    fun `responsive - mobile single column merges sources, desktop splits into two columns with swapped order`() {
        // suggestions = s1(2), s2(3), s3(4); missions = m1(0), m2(1) in canonical order
        // because mobile processes missions first → canonical: m1=0, m2=1, s1=2, s2=3, s3=4
        val suggestions = (1..3).map { component("s$it") }
        val missions = (1..2).map { component("m$it") }
        val section = pageTemplate(TestSources) { sources, _ ->
            columnListSection(isRequiredForInteractivity = false) {
                responsiveColumns = responsive(
                    // mobile/tablet: single column with missions first then suggestions
                    mobileAndAbove = columns(column { componentGroup(sources.missions); componentGroup(sources.suggestions) }),
                    // desktop/xlarge: suggestions column left, missions column right
                    desktopAndAbove = columns(column { componentGroup(sources.suggestions) }, column { componentGroup(sources.missions) }),
                )
                componentSpacing = responsive(
                    mobileAndAbove = Spacing.S,
                    tabletAndAbove = Spacing.S,
                    desktopAndAbove = Spacing.S,
                    xLargeAndAbove = Spacing.S,
                )
                columnSpacing = responsive(
                    mobileAndAbove = Spacing.S,
                    tabletAndAbove = Spacing.S,
                    desktopAndAbove = Spacing.S,
                    xLargeAndAbove = Spacing.S,
                )
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.ColumnList
        val consumers = makeConsumers(suggestionComponents = suggestions, missionComponents = missions)

        val result = renderColumnSection(section, consumers, sectionPosition = 1)

        assertThat(result).isNotNull()
        val layoutSection = result!!.layoutSection!!
        // canonical built from MOBILE first: missions(m1=0,m2=1) then suggestions(s1=2,s2=3,s3=4)
        assertThat(layoutSection.components).hasSize(5)

        val cols = layoutSection.layout!!.columnListLayout!!.responsiveColumns!!
        // mobile: single column, all 5 components in missions-then-suggestions order
        assertThat(cols.mobileAndAbove).hasSize(1)
        assertThat(cols.mobileAndAbove[0].componentIndices).containsExactly(0, 1, 2, 3, 4)
        // tablet: same column layout as mobile
        assertThat(cols.tabletAndAbove).hasSize(1)
        assertThat(cols.tabletAndAbove[0].componentIndices).containsExactly(0, 1, 2, 3, 4)
        // desktop: suggestions column (indices 2,3,4) left; missions column (indices 0,1) right
        assertThat(cols.desktopAndAbove).hasSize(2)
        assertThat(cols.desktopAndAbove[0].componentIndices).containsExactly(2, 3, 4)
        assertThat(cols.desktopAndAbove[1].componentIndices).containsExactly(0, 1)
        // xlarge: same as desktop
        assertThat(cols.xLargeAndAbove).hasSize(2)
        assertThat(cols.xLargeAndAbove[0].componentIndices).containsExactly(2, 3, 4)
        assertThat(cols.xLargeAndAbove[1].componentIndices).containsExactly(0, 1)
    }

    @Test
    fun `responsive - mobile shows fewer components than desktop via per-viewport maxComponents`() {
        val suggestions = (1..5).map { component("s$it") }
        val missions = (1..2).map { component("m$it") }
        val section = pageTemplate(TestSources) { sources, _ ->
            columnListSection(isRequiredForInteractivity = false) {
                responsiveColumns = responsive(
                    // mobile: single column, capped at 2 suggestions
                    mobileAndAbove = columns(column { componentGroup(sources.suggestions, maxComponents = 2) }),
                    // desktop: two columns with all suggestions and all missions
                    desktopAndAbove = columns(column { componentGroup(sources.suggestions) }, column { componentGroup(sources.missions) }),
                )
                componentSpacing = responsive(
                    mobileAndAbove = Spacing.S,
                    tabletAndAbove = Spacing.S,
                    desktopAndAbove = Spacing.S,
                    xLargeAndAbove = Spacing.S,
                )
                columnSpacing = responsive(
                    mobileAndAbove = Spacing.S,
                    tabletAndAbove = Spacing.S,
                    desktopAndAbove = Spacing.S,
                    xLargeAndAbove = Spacing.S,
                )
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.ColumnList
        val consumers = makeConsumers(suggestionComponents = suggestions, missionComponents = missions)

        val result = renderColumnSection(section, consumers, sectionPosition = 1)

        assertThat(result).isNotNull()
        val layoutSection = result!!.layoutSection!!
        // canonical: mobile adds s1=0,s2=1; desktop adds s3=2,s4=3,s5=4,m1=5,m2=6
        assertThat(layoutSection.components).hasSize(7)

        val cols = layoutSection.layout!!.columnListLayout!!.responsiveColumns!!
        // mobile: 1 column, only 2 suggestions shown
        assertThat(cols.mobileAndAbove).hasSize(1)
        assertThat(cols.mobileAndAbove[0].componentIndices).containsExactly(0, 1)
        // desktop: suggestions column (all 5) + missions column (all 2)
        assertThat(cols.desktopAndAbove).hasSize(2)
        assertThat(cols.desktopAndAbove[0].componentIndices).containsExactly(0, 1, 2, 3, 4)
        assertThat(cols.desktopAndAbove[1].componentIndices).containsExactly(5, 6)
    }

    @Test
    fun `column builder DSL - componentGroup inside column block`() {
        val suggestions = (1..3).map { component("s$it") }
        val missions = (1..2).map { component("m$it") }
        val section = pageTemplate(TestSources) { sources, _ ->
            columnListSection(isRequiredForInteractivity = false) {
                responsiveColumns = responsive(
                    mobileAndAbove = columns(
                        column {
                            componentGroup(sources.suggestions, maxComponents = 2)
                            componentGroup(sources.missions)
                        },
                    ),
                )
                componentSpacing = responsive(
                    mobileAndAbove = Spacing.S,
                    tabletAndAbove = Spacing.S,
                    desktopAndAbove = Spacing.S,
                    xLargeAndAbove = Spacing.S,
                )
                columnSpacing = responsive(
                    mobileAndAbove = Spacing.S,
                    tabletAndAbove = Spacing.S,
                    desktopAndAbove = Spacing.S,
                    xLargeAndAbove = Spacing.S,
                )
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.ColumnList
        val consumers = makeConsumers(suggestionComponents = suggestions, missionComponents = missions)

        val result = renderColumnSection(section, consumers, sectionPosition = 1)

        assertThat(result).isNotNull()
        val layoutSection = result!!.layoutSection!!
        // 2 bounded suggestions + 2 unbounded missions = 4 canonical components: s1=0,s2=1,m1=2,m2=3
        assertThat(layoutSection.components).hasSize(4)

        val mobileColumn = layoutSection.layout!!.columnListLayout!!.responsiveColumns!!.mobileAndAbove[0]
        assertThat(mobileColumn.componentIndices).containsExactly(0, 1, 2, 3)
    }

    @Test
    fun `spacing is applied per viewport`() {
        val components = (1..2).map { component("c$it") }
        val section = pageTemplate(TestSources) { sources, _ ->
            columnListSection(isRequiredForInteractivity = false) {
                responsiveColumns = responsive(
                    mobileAndAbove = columns(column { componentGroup(sources.suggestions) }),
                )
                componentSpacing = responsive(
                    mobileAndAbove = Spacing.XS,
                    tabletAndAbove = Spacing.S,
                    desktopAndAbove = Spacing.R,
                    xLargeAndAbove = Spacing.L,
                )
                columnSpacing = responsive(
                    mobileAndAbove = Spacing.S,
                    tabletAndAbove = Spacing.R,
                    desktopAndAbove = Spacing.L,
                    xLargeAndAbove = Spacing.XL,
                )
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.ColumnList
        val consumers = makeConsumers(suggestionComponents = components)

        val result = renderColumnSection(section, consumers, sectionPosition = 1)

        assertThat(result).isNotNull()
        val columnListLayout = result!!.layoutSection!!.layout!!.columnListLayout!!
        assertThat(columnListLayout.componentSpacing!!.mobileAndAbove).isEqualTo(Spacing.XS)
        assertThat(columnListLayout.componentSpacing!!.tabletAndAbove).isEqualTo(Spacing.S)
        assertThat(columnListLayout.componentSpacing!!.desktopAndAbove).isEqualTo(Spacing.R)
        assertThat(columnListLayout.columnSpacing!!.mobileAndAbove).isEqualTo(Spacing.S)
        assertThat(columnListLayout.columnSpacing!!.tabletAndAbove).isEqualTo(Spacing.R)
        assertThat(columnListLayout.columnSpacing!!.desktopAndAbove).isEqualTo(Spacing.L)
    }

    @Test
    fun `maps to ColumnListLayout ResponsiveColumns - mobile single column missions first, desktop two columns swapped`() {
        // mobile: column(missions, suggestions) → m1=0, s1=1, s2=2 in canonical order
        val suggestions = (1..2).map { component("s$it") }
        val missions = listOf(component("m1"))
        val section = pageTemplate(TestSources) { sources, _ ->
            columnListSection(isRequiredForInteractivity = false) {
                responsiveColumns = responsive(
                    mobileAndAbove = columns(column { componentGroup(sources.missions); componentGroup(sources.suggestions) }),
                    desktopAndAbove = columns(column { componentGroup(sources.suggestions) }, column { componentGroup(sources.missions) }),
                )
                componentSpacing = responsive(
                    mobileAndAbove = Spacing.S,
                    tabletAndAbove = Spacing.S,
                    desktopAndAbove = Spacing.S,
                    xLargeAndAbove = Spacing.S,
                )
                columnSpacing = responsive(
                    mobileAndAbove = Spacing.S,
                    tabletAndAbove = Spacing.S,
                    desktopAndAbove = Spacing.S,
                    xLargeAndAbove = Spacing.S,
                )
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.ColumnList
        val consumers = makeConsumers(suggestionComponents = suggestions, missionComponents = missions)

        val result = renderColumnSection(section, consumers, sectionPosition = 1)

        assertThat(result).isNotNull()
        val cols = result!!.layoutSection!!.layout!!.columnListLayout!!.responsiveColumns!!

        // mobile: 1 column, missions first then suggestions → [0(m1), 1(s1), 2(s2)]
        assertThat(cols.mobileAndAbove).hasSize(1)
        assertThat(cols.mobileAndAbove[0].componentIndices).containsExactly(0, 1, 2)
        // tablet: same as mobile
        assertThat(cols.tabletAndAbove).hasSize(1)
        assertThat(cols.tabletAndAbove[0].componentIndices).containsExactly(0, 1, 2)
        // desktop: suggestions column [1,2], missions column [0]
        assertThat(cols.desktopAndAbove).hasSize(2)
        assertThat(cols.desktopAndAbove[0].componentIndices).containsExactly(1, 2)
        assertThat(cols.desktopAndAbove[1].componentIndices).containsExactly(0)
        // xlarge: same as desktop
        assertThat(cols.xLargeAndAbove).hasSize(2)
        assertThat(cols.xLargeAndAbove[0].componentIndices).containsExactly(1, 2)
        assertThat(cols.xLargeAndAbove[1].componentIndices).containsExactly(0)
    }

    @Test
    fun `empty sources - returns null`() {
        val section = pageTemplate(TestSources) { sources, _ ->
            columnListSection(isRequiredForInteractivity = false) {
                responsiveColumns = responsive(
                    mobileAndAbove = columns(column { componentGroup(sources.suggestions) }),
                )
                componentSpacing = responsive(
                    mobileAndAbove = Spacing.S,
                    tabletAndAbove = Spacing.S,
                    desktopAndAbove = Spacing.S,
                    xLargeAndAbove = Spacing.S,
                )
                columnSpacing = responsive(
                    mobileAndAbove = Spacing.S,
                    tabletAndAbove = Spacing.S,
                    desktopAndAbove = Spacing.S,
                    xLargeAndAbove = Spacing.S,
                )
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.ColumnList
        val consumers = makeConsumers(suggestionComponents = listOf())

        val result = renderColumnSection(section, consumers, sectionPosition = 1)

        assertThat(result).isNull()
    }

    @Test
    fun `maxComponents limits how many components a source contributes to a column`() {
        val suggestions = (1..5).map { component("s$it") }
        val missions = (1..3).map { component("m$it") }
        val section = pageTemplate(TestSources) { sources, _ ->
            columnListSection(isRequiredForInteractivity = false) {
                responsiveColumns = responsive(
                    mobileAndAbove = columns(
                        column {
                            componentGroup(sources.suggestions, maxComponents = 2)
                            componentGroup(sources.missions, maxComponents = 1)
                        },
                    ),
                )
                componentSpacing = responsive(
                    mobileAndAbove = Spacing.S,
                    tabletAndAbove = Spacing.S,
                    desktopAndAbove = Spacing.S,
                    xLargeAndAbove = Spacing.S,
                )
                columnSpacing = responsive(
                    mobileAndAbove = Spacing.S,
                    tabletAndAbove = Spacing.S,
                    desktopAndAbove = Spacing.S,
                    xLargeAndAbove = Spacing.S,
                )
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.ColumnList
        val consumers = makeConsumers(suggestionComponents = suggestions, missionComponents = missions)

        val result = renderColumnSection(section, consumers, sectionPosition = 1)

        assertThat(result).isNotNull()
        val layoutSection = result!!.layoutSection!!
        // only 2 suggestions + 1 mission = 3 canonical components: s1=0, s2=1, m1=2
        assertThat(layoutSection.components).hasSize(3)
        val mobileColumn = layoutSection.layout!!.columnListLayout!!.responsiveColumns!!.mobileAndAbove[0]
        assertThat(mobileColumn.componentIndices).containsExactly(0, 1, 2)
    }

    @Test
    fun `mixed column sources - bounded source followed by unbounded source in separate columns`() {
        val suggestions = (1..4).map { component("s$it") }
        val missions = (1..3).map { component("m$it") }
        val section = pageTemplate(TestSources) { sources, _ ->
            columnListSection(isRequiredForInteractivity = false) {
                responsiveColumns = responsive(
                    // column 1: bounded suggestions (2); column 2: all missions (3)
                    mobileAndAbove = columns(
                        column { componentGroup(sources.suggestions, maxComponents = 2) },
                        column { componentGroup(sources.missions) },
                    ),
                )
                componentSpacing = responsive(
                    mobileAndAbove = Spacing.S,
                    tabletAndAbove = Spacing.S,
                    desktopAndAbove = Spacing.S,
                    xLargeAndAbove = Spacing.S,
                )
                columnSpacing = responsive(
                    mobileAndAbove = Spacing.S,
                    tabletAndAbove = Spacing.S,
                    desktopAndAbove = Spacing.S,
                    xLargeAndAbove = Spacing.S,
                )
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.ColumnList
        val consumers = makeConsumers(suggestionComponents = suggestions, missionComponents = missions)

        val result = renderColumnSection(section, consumers, sectionPosition = 1)

        assertThat(result).isNotNull()
        val layoutSection = result!!.layoutSection!!
        // 2 bounded suggestions + 3 unbounded missions = 5 canonical: s1=0, s2=1, m1=2, m2=3, m3=4
        assertThat(layoutSection.components).hasSize(5)
        val mobileColumns = layoutSection.layout!!.columnListLayout!!.responsiveColumns!!.mobileAndAbove
        assertThat(mobileColumns[0].componentIndices).containsExactly(0, 1)
        assertThat(mobileColumns[1].componentIndices).containsExactly(2, 3, 4)
    }

    @Test
    fun `empty column is dropped - populated column is not squeezed by a blank column`() {
        val suggestions = (1..3).map { component("s$it") }
        val section = pageTemplate(TestSources) { sources, _ ->
            columnListSection(isRequiredForInteractivity = false) {
                responsiveColumns = responsive(
                    // desktop: two columns configured, but missions source is empty
                    mobileAndAbove = columns(column { componentGroup(sources.suggestions) }),
                    desktopAndAbove = columns(column { componentGroup(sources.suggestions) }, column { componentGroup(sources.missions) }),
                )
                componentSpacing = responsive(
                    mobileAndAbove = Spacing.S,
                    tabletAndAbove = Spacing.S,
                    desktopAndAbove = Spacing.S,
                    xLargeAndAbove = Spacing.S,
                )
                columnSpacing = responsive(
                    mobileAndAbove = Spacing.S,
                    tabletAndAbove = Spacing.S,
                    desktopAndAbove = Spacing.S,
                    xLargeAndAbove = Spacing.S,
                )
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.ColumnList
        val consumers = makeConsumers(suggestionComponents = suggestions, missionComponents = listOf())

        val result = renderColumnSection(section, consumers, sectionPosition = 1)

        assertThat(result).isNotNull()
        val cols = result!!.layoutSection!!.layout!!.columnListLayout!!.responsiveColumns!!
        // mobile: one column with all suggestions
        assertThat(cols.mobileAndAbove).hasSize(1)
        assertThat(cols.mobileAndAbove[0].componentIndices).containsExactly(0, 1, 2)
        // desktop: missions column is empty so it is dropped; only the suggestions column remains
        assertThat(cols.desktopAndAbove).hasSize(1)
        assertThat(cols.desktopAndAbove[0].componentIndices).containsExactly(0, 1, 2)
    }

    private data class FakeRecommenderData(
        override val recommenderClassName: String? = null,
        override val identifier: String? = null,
        override val onClickEventName: String? = null,
        override val type: ComponentType? = null,
    ) : RecommenderData

    private abstract class StubRecommender : ComponentRecommender<FakeRecommenderData, FakeRecommenderData> {
        override fun generate(context: LayoutCalculatorContext, identifier: String): Nothing? = null
        override fun update(context: LayoutCompilerContext, data: FakeRecommenderData): Nothing? = null
        override fun convert(
            context: LayoutCompilerContext,
            data: FakeRecommenderData,
            batch: TileBatch,
        ): List<Component> = listOf<Component>()
    }

    private class FakeSuggestionsRecommender : StubRecommender()
    private class FakeMissionsRecommender : StubRecommender()
}
