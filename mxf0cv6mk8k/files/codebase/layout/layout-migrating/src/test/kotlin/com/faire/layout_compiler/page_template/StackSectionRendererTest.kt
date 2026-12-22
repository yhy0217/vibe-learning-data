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
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.proto.data.WebClientSize
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.reflect.KClass

@TagProductArea(ProductArea.SDUI)
internal class StackSectionRendererTest {

    private object TestSources : RecommenderSource() {
        val grid = source { recommender<FakeGridRecommender>() }
        val banner = source { recommender<FakeBannerRecommender>() }
    }

    private fun component(name: String): Component = Component(
        loggingData = ComponentLoggingData(componentName = name),
    )

    private fun makeConsumers(
        gridComponents: List<Component> = listOf(),
    ): ViewportConsumers {
        val producerOutput: Map<KClass<out ComponentRecommender<*, *>>, List<Component>> = mapOf(
            FakeGridRecommender::class to gridComponents,
        )
        val sourceComponentMap = SourceComponentMap.create(
            producerOutput = producerOutput,
            sources = listOf(TestSources.grid),
        )
        return ViewportConsumers(sourceComponentMap)
    }

    @Test
    fun `uniform count - produces section with all components`() {
        val components = (1..4).map { component("c$it") }
        val section = pageTemplate(TestSources) { sources, _ ->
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
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Stack
        val consumers = makeConsumers(gridComponents = components)

        val result = renderStackSection(section, consumers, sectionPosition = 1)

        assertThat(result).isNotNull()
        assertThat(result!!.layoutSection!!.components)
            .extracting<String> { it.loggingData!!.componentName!! }
            .containsExactly("c1", "c2", "c3", "c4")
        assertThat(result.layoutSection!!.components)
            .extracting<Int?> { it.loggingData?.componentPosition }
            .containsExactly(1, 2, 3, 4)
        assertThat(result.layoutSection!!.components).allMatch { it.loadingState == Component.LoadingState.LOADED }
        assertThat(result.layoutSection!!.layout!!.stackLayout).isNotNull()
    }

    @Test
    fun `different counts per viewport - canonical list uses largest viewport count`() {
        val components = (1..8).map { component("c$it") }
        val section = pageTemplate(TestSources) { sources, _ ->
            stackSection(
                isRequiredForInteractivity = false,
                style = SectionStyle(),
                rowSpacing = responsive(mobileAndAbove = Spacing.S, tabletAndAbove = Spacing.S, desktopAndAbove = Spacing.S, xLargeAndAbove = Spacing.S),
            ) {
                componentGroup(source = sources.grid) {
                    responsive(
                        mobileAndAbove = 2,
                        tabletAndAbove = 4,
                        desktopAndAbove = 6,
                        xLargeAndAbove = 8,
                    )
                }
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Stack
        val consumers = makeConsumers(gridComponents = components)

        val result = renderStackSection(section, consumers, sectionPosition = 1)

        assertThat(result).isNotNull()
        assertThat(result!!.layoutSection!!.components)
            .extracting<String> { it.loggingData!!.componentName!! }
            .containsExactly("c1", "c2", "c3", "c4", "c5", "c6", "c7", "c8")
    }

    @Test
    fun `zero count for all viewports - returns null`() {
        val components = (1..4).map { component("c$it") }
        val section = pageTemplate(TestSources) { sources, _ ->
            stackSection(
                isRequiredForInteractivity = false,
                style = SectionStyle(),
                rowSpacing = responsive(mobileAndAbove = Spacing.S, tabletAndAbove = Spacing.S, desktopAndAbove = Spacing.S, xLargeAndAbove = Spacing.S),
            ) {
                componentGroup(source = sources.grid) {
                    responsive(
                        mobileAndAbove = 0,
                        tabletAndAbove = 0,
                        desktopAndAbove = 0,
                        xLargeAndAbove = 0,
                    )
                }
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Stack
        val consumers = makeConsumers(gridComponents = components)

        val result = renderStackSection(section, consumers, sectionPosition = 1)

        assertThat(result).isNull()
    }

    @Test
    fun `empty source - returns null`() {
        val section = pageTemplate(TestSources) { sources, _ ->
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
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Stack
        val consumers = makeConsumers(gridComponents = listOf())

        val result = renderStackSection(section, consumers, sectionPosition = 1)

        assertThat(result).isNull()
    }

    @Test
    fun `gated components keep their source position in the stack`() {
        val components = listOf(
            component("all_1"),
            component("mobile_only").copy(viewports = listOf(WebClientSize.MOBILE)),
            component("tablet_and_up").copy(
                viewports = listOf(WebClientSize.TABLET, WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP),
            ),
            component("all_2"),
        )
        val section = pageTemplate(TestSources) { sources, _ ->
            stackSection(
                isRequiredForInteractivity = false,
                style = SectionStyle(),
                rowSpacing = responsive(mobileAndAbove = Spacing.S, tabletAndAbove = Spacing.S, desktopAndAbove = Spacing.S, xLargeAndAbove = Spacing.S),
            ) {
                componentGroup(sources.grid)
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Stack

        val rendered = renderStackSection(section, makeConsumers(components), sectionPosition = 1)!!
            .layoutSection!!.components

        assertThat(rendered.map { it.loggingData?.componentName })
            .containsExactly("all_1", "mobile_only", "tablet_and_up", "all_2")
        assertThat(rendered.map { it.viewports }).containsExactlyElementsOf(components.map { it.viewports })
    }

    @Test
    fun `gated components take an interactivity slot only where they show, like the homepage Grow with Faire banners`() {
        val banners = listOf(
            listOf(WebClientSize.MOBILE),
            listOf(WebClientSize.TABLET),
            listOf(WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP),
        ).mapIndexed { index, viewports -> component("banner_$index").copy(viewports = viewports) }
        val rest = (1..3).map { component("rest_$it") }
        val section = pageTemplate(TestSources) { sources, _ ->
            stackSection(
                isRequiredForInteractivity = true,
                style = SectionStyle(),
                rowSpacing = responsive(mobileAndAbove = Spacing.S, tabletAndAbove = Spacing.S, desktopAndAbove = Spacing.S, xLargeAndAbove = Spacing.S),
            ) {
                numComponentsRequiredForInteractivity = 3
                componentGroup(sources.grid)
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Stack

        val components = renderStackSection(section, makeConsumers(banners + rest), sectionPosition = 1)!!
            .layoutSection!!.components

        assertThat(components.map { it.loggingData?.componentName to (it.isRequiredForInteractivity == true) }).containsExactly(
            "banner_0" to true,
            "banner_1" to true,
            "banner_2" to true,
            "rest_1" to true,
            "rest_2" to true,
            "rest_3" to false,
        )
    }

    @Test
    fun `each viewport marks its own top components, like the PDP redesign mini shop header`() {
        val tabletAndUp = listOf(WebClientSize.TABLET, WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP)
        val miniShop = listOf(
            component("header_mobile").copy(viewports = listOf(WebClientSize.MOBILE)),
            component("header_tablet_and_up").copy(viewports = tabletAndUp),
            component("shop_all_mobile").copy(viewports = listOf(WebClientSize.MOBILE)),
            component("more_from_brand"),
            component("bestsellers"),
        )
        val section = pageTemplate(TestSources) { sources, _ ->
            stackSection(
                isRequiredForInteractivity = true,
                style = SectionStyle(),
                rowSpacing = responsive(mobileAndAbove = Spacing.S, tabletAndAbove = Spacing.S, desktopAndAbove = Spacing.S, xLargeAndAbove = Spacing.S),
            ) {
                numComponentsRequiredForInteractivity = 3
                componentGroup(sources.grid)
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Stack

        val components = renderStackSection(section, makeConsumers(miniShop), sectionPosition = 1)!!
            .layoutSection!!.components

        assertThat(components.map { it.loggingData?.componentName to (it.isRequiredForInteractivity == true) }).containsExactly(
            "header_mobile" to true,
            "header_tablet_and_up" to true,
            "shop_all_mobile" to true,
            "more_from_brand" to true,
            "bestsellers" to true,
        )
    }

    @Test
    fun `components the stack restricts to fewer viewports count toward interactivity on the viewports they show on`() {
        val components = (1..3).map { component("c$it") }
        val section = pageTemplate(TestSources) { sources, _ ->
            stackSection(
                isRequiredForInteractivity = true,
                style = SectionStyle(),
                rowSpacing = responsive(mobileAndAbove = Spacing.S, tabletAndAbove = Spacing.S, desktopAndAbove = Spacing.S, xLargeAndAbove = Spacing.S),
            ) {
                numComponentsRequiredForInteractivity = 2
                componentGroup(source = sources.grid) {
                    responsive(mobileAndAbove = 1, tabletAndAbove = 3, desktopAndAbove = 3, xLargeAndAbove = 3)
                }
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Stack

        val rendered = renderStackSection(section, makeConsumers(components), sectionPosition = 1)!!
            .layoutSection!!.components

        assertThat(rendered.map { Triple(it.loggingData?.componentName, it.viewports, it.isRequiredForInteractivity == true) })
            .containsExactly(
                Triple("c1", listOf(), true),
                Triple("c2", listOf(WebClientSize.TABLET, WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP), true),
                Triple("c3", listOf(WebClientSize.TABLET, WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP), false),
            )
    }

    @Test
    fun `rowSpacing is wired to StackLayout`() {
        val components = (1..4).map { component("c$it") }
        val section = pageTemplate(TestSources) { sources, _ ->
            stackSection(
                isRequiredForInteractivity = false,
                style = SectionStyle(),
                rowSpacing = responsive(
                    mobileAndAbove = Spacing.S,
                    tabletAndAbove = Spacing.R,
                    desktopAndAbove = Spacing.L,
                    xLargeAndAbove = Spacing.L,
                ),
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
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Stack
        val consumers = makeConsumers(gridComponents = components)

        val result = renderStackSection(section, consumers, sectionPosition = 1)

        val stackLayout = result!!.layoutSection!!.layout!!.stackLayout!!
        assertThat(stackLayout.rowSpacing!!.mobileAndAbove).isEqualTo(Spacing.S)
        assertThat(stackLayout.rowSpacing!!.tabletAndAbove).isEqualTo(Spacing.R)
        assertThat(stackLayout.rowSpacing!!.desktopAndAbove).isEqualTo(Spacing.L)
    }

    @Test
    fun `fewer components than requested - returns available components`() {
        val components = (1..2).map { component("c$it") }
        val section = pageTemplate(TestSources) { sources, _ ->
            stackSection(
                isRequiredForInteractivity = false,
                style = SectionStyle(),
                rowSpacing = responsive(mobileAndAbove = Spacing.S, tabletAndAbove = Spacing.S, desktopAndAbove = Spacing.S, xLargeAndAbove = Spacing.S),
            ) {
                componentGroup(source = sources.grid) {
                    responsive(
                        mobileAndAbove = 10,
                        tabletAndAbove = 10,
                        desktopAndAbove = 10,
                        xLargeAndAbove = 10,
                    )
                }
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Stack
        val consumers = makeConsumers(gridComponents = components)

        val result = renderStackSection(section, consumers, sectionPosition = 1)

        assertThat(result).isNotNull()
        assertThat(result!!.layoutSection!!.components).hasSize(2)
        assertThat(result.layoutSection!!.components)
            .extracting<String> { it.loggingData!!.componentName!! }
            .containsExactly("c1", "c2")
    }

    @Test
    fun `each viewport consumer advances by its own count`() {
        val components = (1..8).map { component("c$it") }
        val section = pageTemplate(TestSources) { sources, _ ->
            stackSection(
                isRequiredForInteractivity = false,
                style = SectionStyle(),
                rowSpacing = responsive(mobileAndAbove = Spacing.S, tabletAndAbove = Spacing.S, desktopAndAbove = Spacing.S, xLargeAndAbove = Spacing.S),
            ) {
                componentGroup(source = sources.grid) {
                    responsive(
                        mobileAndAbove = 2,
                        tabletAndAbove = 4,
                        desktopAndAbove = 6,
                        xLargeAndAbove = 8,
                    )
                }
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Stack

        val producerOutput: Map<KClass<out ComponentRecommender<*, *>>, List<Component>> = mapOf(
            FakeGridRecommender::class to components,
        )
        val sourceComponentMap = SourceComponentMap.create(
            producerOutput = producerOutput,
            sources = listOf(TestSources.grid),
        )
        val consumers = ViewportConsumers(sourceComponentMap)

        val result = renderStackSection(section, consumers, sectionPosition = 1)

        assertThat(result).isNotNull()
        assertThat(result!!.layoutSection!!.components)
            .extracting<String> { it.loggingData!!.componentName!! }
            .containsExactly("c1", "c2", "c3", "c4", "c5", "c6", "c7", "c8")
    }

    @Test
    fun `viewport visibility - components restricted to viewports where they appear`() {
        // mobile=2, tablet=4, desktop=6, xlarge=8: only c7 and c8 are xlarge-only
        val components = (1..8).map { component("c$it") }
        val section = pageTemplate(TestSources) { sources, _ ->
            stackSection(
                isRequiredForInteractivity = false,
                style = SectionStyle(),
                rowSpacing = responsive(mobileAndAbove = Spacing.S, tabletAndAbove = Spacing.S, desktopAndAbove = Spacing.S, xLargeAndAbove = Spacing.S),
            ) {
                componentGroup(source = sources.grid) {
                    responsive(
                        mobileAndAbove = 2,
                        tabletAndAbove = 4,
                        desktopAndAbove = 6,
                        xLargeAndAbove = 8,
                    )
                }
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Stack
        val consumers = makeConsumers(gridComponents = components)

        val result = renderStackSection(section, consumers, sectionPosition = 1)

        val outputComponents = result!!.layoutSection!!.components
        // c1 and c2 appear on all viewports — no constraint needed
        assertThat(outputComponents[0].viewports).isEmpty()
        assertThat(outputComponents[1].viewports).isEmpty()
        // c3 and c4 appear on tablet, desktop, xlarge
        assertThat(outputComponents[2].viewports).containsExactlyInAnyOrder(
            WebClientSize.TABLET,
            WebClientSize.DESKTOP,
            WebClientSize.XLARGE_DESKTOP,
        )
        // c5 and c6 appear on desktop and xlarge
        assertThat(outputComponents[4].viewports).containsExactlyInAnyOrder(
            WebClientSize.DESKTOP,
            WebClientSize.XLARGE_DESKTOP,
        )
        // c7 and c8 appear only on xlarge
        assertThat(outputComponents[6].viewports).containsExactly(WebClientSize.XLARGE_DESKTOP)
        assertThat(outputComponents[7].viewports).containsExactly(WebClientSize.XLARGE_DESKTOP)
    }

    @Test
    fun `viewport visibility - components with existing viewports are not overwritten`() {
        val existingViewports = listOf(WebClientSize.DESKTOP)
        val componentWithViewport = component("c1").copy(viewports = existingViewports)
        val components = listOf(componentWithViewport) + (2..4).map { component("c$it") }
        val section = pageTemplate(TestSources) { sources, _ ->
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
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Stack
        val consumers = makeConsumers(gridComponents = components)

        val result = renderStackSection(section, consumers, sectionPosition = 1)

        val outputComponents = result!!.layoutSection!!.components
        assertThat(outputComponents[0].viewports).containsExactlyElementsOf(existingViewports)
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
    private class FakeBannerRecommender : StubRecommender()

    @Test
    fun `multiple component groups - concatenates components in declaration order`() {
        val gridComponents = (1..2).map { component("grid$it") }
        val bannerComponents = (1..2).map { component("banner$it") }
        val section = pageTemplate(TestSources) { sources, _ ->
            stackSection(
                isRequiredForInteractivity = false,
                style = SectionStyle(),
                rowSpacing = responsive(mobileAndAbove = Spacing.S, tabletAndAbove = Spacing.S, desktopAndAbove = Spacing.S, xLargeAndAbove = Spacing.S),
            ) {
                componentGroup(source = sources.grid)
                componentGroup(source = sources.banner)
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Stack

        val producerOutput: Map<KClass<out ComponentRecommender<*, *>>, List<Component>> = mapOf(
            FakeGridRecommender::class to gridComponents,
            FakeBannerRecommender::class to bannerComponents,
        )
        val sourceComponentMap = SourceComponentMap.create(
            producerOutput = producerOutput,
            sources = listOf(TestSources.grid, TestSources.banner),
        )
        val consumers = ViewportConsumers(sourceComponentMap)

        val result = renderStackSection(section, consumers, sectionPosition = 1)

        assertThat(result).isNotNull()
        assertThat(result!!.layoutSection!!.components)
            .extracting<String> { it.loggingData!!.componentName!! }
            .containsExactly("grid1", "grid2", "banner1", "banner2")
    }
}
