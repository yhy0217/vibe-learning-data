package com.faire.layout_compiler.page_template

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutSectionEnums.ComponentWidths.ONE_QUARTER
import com.faire.layout.ResponsiveValue
import com.faire.layout.resolveForViewport
import com.faire.layout_compiler.ComponentRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.proto.data.WebClientSize
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.reflect.KClass

@TagProductArea(ProductArea.SDUI)
internal class TemplateSectionRendererTest {

    private object TestSources : RecommenderSource() {
        val grid = source { recommender<FakeGridRecommender>() }
    }

    private fun component(name: String): Component = Component(
        loggingData = ComponentLoggingData(componentName = name),
    )

    private fun makeMap(components: List<Component>): SourceComponentMap {
        val producerOutput: Map<KClass<out ComponentRecommender<*, *>>, List<Component>> = mapOf(
            FakeGridRecommender::class to components,
        )
        return SourceComponentMap.create(
            producerOutput = producerOutput,
            sources = listOf(TestSources.grid),
        )
    }

    @Test
    fun `render returns empty ViewLayout for no sections`() {
        val map = makeMap(listOf())

        val result = TemplateSectionRenderer.render(listOf(), map, displayPageType = DisplayPageType.DISPLAY_PAGE_TYPE_UNKNOWN, viewInstanceIdentifier = "test", requestId = "test-request-id")

        assertThat(result.content).isEmpty()
    }

    @Test
    fun `section ordering is preserved in output`() {
        val firstGroupComponents = (1..4).map { component("a$it") }
        val secondGroupComponents = (5..8).map { component("b$it") }
        val allComponents = firstGroupComponents + secondGroupComponents

        val sections = pageTemplate(TestSources) { sources, _ ->
            flowSection(isRequiredForInteractivity = false) {
                componentGroup(source = sources.grid) {
                    responsive(
                        mobileAndAbove = display(count = 4, width = ONE_QUARTER),
                        tabletAndAbove = display(count = 4, width = ONE_QUARTER),
                        desktopAndAbove = display(count = 4, width = ONE_QUARTER),
                        xLargeAndAbove = display(count = 4, width = ONE_QUARTER),
                    )
                }
            }
            flowSection(isRequiredForInteractivity = false) {
                componentGroup(source = sources.grid) {
                    responsive(
                        mobileAndAbove = display(count = 4, width = ONE_QUARTER),
                        tabletAndAbove = display(count = 4, width = ONE_QUARTER),
                        desktopAndAbove = display(count = 4, width = ONE_QUARTER),
                        xLargeAndAbove = display(count = 4, width = ONE_QUARTER),
                    )
                }
            }
        }.sectionsBuilder(SourceComponentMap.empty())
        val map = makeMap(allComponents)

        val result = TemplateSectionRenderer.render(sections, map, displayPageType = DisplayPageType.DISPLAY_PAGE_TYPE_UNKNOWN, viewInstanceIdentifier = "test", requestId = "test-request-id")

        assertThat(result.content[0].layoutSection!!.components)
            .extracting<String> { it.loggingData!!.componentName!! }
            .containsExactly("a1", "a2", "a3", "a4")
        assertThat(result.content[1].layoutSection!!.components)
            .extracting<String> { it.loggingData!!.componentName!! }
            .containsExactly("b5", "b6", "b7", "b8")
    }

    @Test
    fun `resolveForViewport returns mobile value for MOBILE`() {
        val responsiveValue = ResponsiveValue.responsive(
            mobileAndAbove = 1,
            tabletAndAbove = 2,
            desktopAndAbove = 3,
            xLargeAndAbove = 4,
        )
        assertThat(responsiveValue.resolveForViewport(WebClientSize.MOBILE)).isEqualTo(1)
    }

    @Test
    fun `resolveForViewport returns tablet value for TABLET`() {
        val responsiveValue = ResponsiveValue.responsive(
            mobileAndAbove = 1,
            tabletAndAbove = 2,
            desktopAndAbove = 3,
            xLargeAndAbove = 4,
        )
        assertThat(responsiveValue.resolveForViewport(WebClientSize.TABLET)).isEqualTo(2)
    }

    @Test
    fun `resolveForViewport returns desktop value for DESKTOP`() {
        val responsiveValue = ResponsiveValue.responsive(
            mobileAndAbove = 1,
            tabletAndAbove = 2,
            desktopAndAbove = 3,
            xLargeAndAbove = 4,
        )
        assertThat(responsiveValue.resolveForViewport(WebClientSize.DESKTOP)).isEqualTo(3)
    }

    @Test
    fun `resolveForViewport returns xLarge value for XLARGE_DESKTOP`() {
        val responsiveValue = ResponsiveValue.responsive(
            mobileAndAbove = 1,
            tabletAndAbove = 2,
            desktopAndAbove = 3,
            xLargeAndAbove = 4,
        )
        assertThat(responsiveValue.resolveForViewport(WebClientSize.XLARGE_DESKTOP)).isEqualTo(4)
    }

    @Test
    fun `render with Flow section produces section with responsive layout`() {
        val components = (1..4).map { component("c$it") }
        val sections = pageTemplate(TestSources) { sources, _ ->
            flowSection(isRequiredForInteractivity = false) {
                componentGroup(source = sources.grid) {
                    responsive(
                        mobileAndAbove = display(count = 4, width = ONE_QUARTER),
                        tabletAndAbove = display(count = 4, width = ONE_QUARTER),
                        desktopAndAbove = display(count = 4, width = ONE_QUARTER),
                        xLargeAndAbove = display(count = 4, width = ONE_QUARTER),
                    )
                }
            }
        }.sectionsBuilder(SourceComponentMap.empty())
        val map = makeMap(components)

        val result = TemplateSectionRenderer.render(sections, map, displayPageType = DisplayPageType.DISPLAY_PAGE_TYPE_UNKNOWN, viewInstanceIdentifier = "test", requestId = "test-request-id")

        assertThat(result.content).isNotEmpty()
        val flowLayout = result.content[0].layoutSection!!.layout!!.flowLayout!!
        assertThat(flowLayout.responsiveComponentLayoutConfigs!!.mobileAndAbove).isNotEmpty()
        assertThat(flowLayout.responsiveComponentLayoutConfigs!!.desktopAndAbove).isNotEmpty()
    }

    @Test
    fun `render with Stack section produces section with stackLayout`() {
        val components = (1..4).map { component("c$it") }
        val sections = pageTemplate(TestSources) { sources, _ ->
            stackSection(
                isRequiredForInteractivity = false,
                style = SectionStyle(),
                rowSpacing = responsive(mobileAndAbove = Spacing.S, tabletAndAbove = Spacing.S, desktopAndAbove = Spacing.S, xLargeAndAbove = Spacing.S),
            ) {
                componentGroup(source = sources.grid) {
                    responsive(
                        mobileAndAbove = 4,
                        tabletAndAbove = 4,
                        desktopAndAbove = 4,
                        xLargeAndAbove = 4,
                    )
                }
            }
        }.sectionsBuilder(SourceComponentMap.empty())
        val map = makeMap(components)

        val result = TemplateSectionRenderer.render(sections, map, displayPageType = DisplayPageType.DISPLAY_PAGE_TYPE_UNKNOWN, viewInstanceIdentifier = "test", requestId = "test-request-id")

        assertThat(result.content).isNotEmpty()
        assertThat(result.content[0].layoutSection!!.layout!!.stackLayout).isNotNull()
        assertThat(result.content[0].layoutSection!!.components)
            .extracting<String> { it.loggingData!!.componentName!! }
            .containsExactly("c1", "c2", "c3", "c4")
    }

    @Test
    fun `mixed Flow and Stack sections preserve ordering`() {
        val flowComponents = (1..4).map { component("f$it") }
        val stackComponents = (5..8).map { component("s$it") }
        val allComponents = flowComponents + stackComponents

        val sections = pageTemplate(TestSources) { sources, _ ->
            flowSection(isRequiredForInteractivity = false) {
                componentGroup(source = sources.grid) {
                    responsive(
                        mobileAndAbove = display(count = 4, width = ONE_QUARTER),
                        tabletAndAbove = display(count = 4, width = ONE_QUARTER),
                        desktopAndAbove = display(count = 4, width = ONE_QUARTER),
                        xLargeAndAbove = display(count = 4, width = ONE_QUARTER),
                    )
                }
            }
            stackSection(
                isRequiredForInteractivity = false,
                style = SectionStyle(),
                rowSpacing = responsive(mobileAndAbove = Spacing.S, tabletAndAbove = Spacing.S, desktopAndAbove = Spacing.S, xLargeAndAbove = Spacing.S),
            ) {
                componentGroup(source = sources.grid) {
                    responsive(
                        mobileAndAbove = 4,
                        tabletAndAbove = 4,
                        desktopAndAbove = 4,
                        xLargeAndAbove = 4,
                    )
                }
            }
        }.sectionsBuilder(SourceComponentMap.empty())
        val map = makeMap(allComponents)

        val result = TemplateSectionRenderer.render(sections, map, displayPageType = DisplayPageType.DISPLAY_PAGE_TYPE_UNKNOWN, viewInstanceIdentifier = "test", requestId = "test-request-id")

        assertThat(result.content).hasSize(2)
        assertThat(result.content[0].layoutSection!!.layout!!.flowLayout).isNotNull()
        assertThat(result.content[0].layoutSection!!.components)
            .extracting<String> { it.loggingData!!.componentName!! }
            .containsExactly("f1", "f2", "f3", "f4")
        assertThat(result.content[1].layoutSection!!.layout!!.stackLayout).isNotNull()
        assertThat(result.content[1].layoutSection!!.components)
            .extracting<String> { it.loggingData!!.componentName!! }
            .containsExactly("s5", "s6", "s7", "s8")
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

    private class FakeGridRecommender : StubRecommender()
}
