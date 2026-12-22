package com.faire.layout_compiler.page_template

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutSectionEnums.ComponentWidths.FULL_WIDTH
import com.faire.layout.LayoutSectionEnums.ComponentWidths.ONE_HALF
import com.faire.layout.LayoutSectionEnums.ComponentWidths.ONE_QUARTER
import com.faire.layout.LayoutSectionEnums.ComponentWidths.ONE_THIRD
import com.faire.layout_compiler.ComponentRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.Spacing
import com.faire.proto.data.WebClientSize
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.tuple
import org.junit.jupiter.api.Test
import kotlin.reflect.KClass

@TagProductArea(ProductArea.SDUI)
internal class FlowSectionRendererTest {

    private object TestSources : RecommenderSource() {
        val grid = source { recommender<FakeGridRecommender>() }
        val carousels = source { recommender<FakeCarouselRecommender>() }
    }

    private val viewportsInOrder = listOf(
        WebClientSize.MOBILE,
        WebClientSize.TABLET,
        WebClientSize.DESKTOP,
        WebClientSize.XLARGE_DESKTOP,
    )

    private fun component(name: String): Component = Component(
        loggingData = ComponentLoggingData(componentName = name),
    )

    private fun makeConsumers(
        gridComponents: List<Component> = listOf(),
        carouselComponents: List<Component> = listOf(),
    ): ViewportConsumers {
        val producerOutput: Map<KClass<out ComponentRecommender<*, *>>, List<Component>> = mapOf(
            FakeGridRecommender::class to gridComponents,
            FakeCarouselRecommender::class to carouselComponents,
        )
        val sourceComponentMap = SourceComponentMap.create(
            producerOutput = producerOutput,
            sources = listOf(TestSources.grid, TestSources.carousels),
        )
        return ViewportConsumers(sourceComponentMap)
    }

    @Test
    fun `single component group - produces one section with responsive widths`() {
        val components = (1..4).map { component("c$it") }
        val section = pageTemplate(TestSources) { sources, _ ->
            flowSection(isRequiredForInteractivity = false) {
                componentGroup(source = sources.grid) {
                    responsive(
                        mobileAndAbove = display(count = 2, width = ONE_HALF),
                        tabletAndAbove = display(count = 4, width = ONE_QUARTER),
                        desktopAndAbove = display(count = 4, width = ONE_QUARTER),
                        xLargeAndAbove = display(count = 4, width = ONE_QUARTER),
                    )
                }
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Flow
        val consumers = makeConsumers(gridComponents = components)

        val result = renderFlowSection(section, consumers, sectionPosition = 1)

        assertThat(result).isNotNull()
        val layoutSection = result!!.layoutSection!!
        assertThat(layoutSection.components).hasSize(4)
        val layoutConfigs = layoutSection.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
        assertThat(layoutConfigs.mobileAndAbove).hasSize(2)
        assertThat(layoutConfigs.mobileAndAbove.map { it.componentWidth }).containsExactly(50f, 50f)
        assertThat(layoutConfigs.desktopAndAbove).hasSize(4)
        assertThat(layoutConfigs.desktopAndAbove.map { it.componentWidth }).containsExactly(25f, 25f, 25f, 25f)
    }

    @Test
    fun `single component group - all viewports show same count`() {
        val components = (1..4).map { component("c$it") }
        val section = pageTemplate(TestSources) { sources, _ ->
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
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Flow
        val consumers = makeConsumers(gridComponents = components)

        val result = renderFlowSection(section, consumers, sectionPosition = 1)

        val layoutConfigs = result!!.layoutSection!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
        assertThat(layoutConfigs.mobileAndAbove.map { it.componentWidth }).containsExactly(25f, 25f, 25f, 25f)
        assertThat(layoutConfigs.tabletAndAbove.map { it.componentWidth }).containsExactly(25f, 25f, 25f, 25f)
        assertThat(layoutConfigs.desktopAndAbove.map { it.componentWidth }).containsExactly(25f, 25f, 25f, 25f)
        assertThat(layoutConfigs.xLargeAndAbove.map { it.componentWidth }).containsExactly(25f, 25f, 25f, 25f)
    }

    @Test
    fun `component indices reference canonical list`() {
        val components = (1..4).map { component("c$it") }
        val section = pageTemplate(TestSources) { sources, _ ->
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
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Flow
        val consumers = makeConsumers(gridComponents = components)

        val result = renderFlowSection(section, consumers, sectionPosition = 1)

        val layoutSection = result!!.layoutSection!!
        val layoutConfigs = layoutSection.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
        assertThat(layoutConfigs.mobileAndAbove.map { it.componentIndex }).containsExactly(0, 1, 2, 3)
        assertThat(layoutConfigs.desktopAndAbove.map { it.componentIndex }).containsExactly(0, 1, 2, 3)
    }

    @Test
    fun `different counts per viewport - layout configs have viewport-specific lengths`() {
        val components = (1..16).map { component("c$it") }
        val section = pageTemplate(TestSources) { sources, _ ->
            flowSection(isRequiredForInteractivity = false) {
                componentGroup(source = sources.grid) {
                    responsive(
                        mobileAndAbove = display(count = 4, width = ONE_HALF),
                        tabletAndAbove = display(count = 8, width = ONE_QUARTER),
                        desktopAndAbove = display(count = 12, width = ONE_THIRD),
                        xLargeAndAbove = display(count = 16, width = ONE_QUARTER),
                    )
                }
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Flow
        val consumers = makeConsumers(gridComponents = components)

        val result = renderFlowSection(section, consumers, sectionPosition = 1)

        val layoutConfigs = result!!.layoutSection!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
        assertThat(layoutConfigs.mobileAndAbove).hasSize(4)
        assertThat(layoutConfigs.tabletAndAbove).hasSize(8)
        assertThat(layoutConfigs.desktopAndAbove).hasSize(12)
        assertThat(layoutConfigs.xLargeAndAbove).hasSize(16)
        assertThat(result.layoutSection!!.components).hasSize(16)
    }

    @Test
    fun `multi-group sequential consumption from same source`() {
        val gridComponents = (1..8).map { component("g$it") }
        val section = pageTemplate(TestSources) { sources, _ ->
            flowSection(isRequiredForInteractivity = false) {
                componentGroup(source = sources.grid) {
                    responsive(
                        mobileAndAbove = display(count = 4, width = ONE_QUARTER),
                        tabletAndAbove = display(count = 4, width = ONE_QUARTER),
                        desktopAndAbove = display(count = 4, width = ONE_QUARTER),
                        xLargeAndAbove = display(count = 4, width = ONE_QUARTER),
                    )
                }
                componentGroup(source = sources.grid) {
                    responsive(
                        mobileAndAbove = display(count = 4, width = ONE_QUARTER),
                        tabletAndAbove = display(count = 4, width = ONE_QUARTER),
                        desktopAndAbove = display(count = 4, width = ONE_QUARTER),
                        xLargeAndAbove = display(count = 4, width = ONE_QUARTER),
                    )
                }
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Flow
        val consumers = makeConsumers(gridComponents = gridComponents)

        val result = renderFlowSection(section, consumers, sectionPosition = 1)

        assertThat(result!!.layoutSection!!.components)
            .extracting<String> { it.loggingData!!.componentName!! }
            .containsExactly("g1", "g2", "g3", "g4", "g5", "g6", "g7", "g8")
    }

    @Test
    fun `shared source Mixed Grid pattern - each viewport has independent cursor`() {
        val gridComponents = (1..20).map { component("g$it") }
        val carouselComponents = listOf(component("carousel1"))
        val section = pageTemplate(TestSources) { sources, _ ->
            flowSection(isRequiredForInteractivity = false) {
                componentGroup(source = sources.grid) {
                    responsive(
                        mobileAndAbove = display(count = 4, width = ONE_QUARTER),
                        tabletAndAbove = display(count = 4, width = ONE_QUARTER),
                        desktopAndAbove = display(count = 4, width = ONE_QUARTER),
                        xLargeAndAbove = display(count = 4, width = ONE_QUARTER),
                    )
                }
                componentGroup(source = sources.carousels) {
                    responsive(
                        mobileAndAbove = display(count = 1, width = FULL_WIDTH),
                        tabletAndAbove = display(count = 1, width = FULL_WIDTH),
                        desktopAndAbove = display(count = 1, width = FULL_WIDTH),
                        xLargeAndAbove = display(count = 1, width = FULL_WIDTH),
                    )
                }
                componentGroup(source = sources.grid) {
                    responsive(
                        mobileAndAbove = display(count = 0, width = ONE_QUARTER),
                        tabletAndAbove = display(count = 0, width = ONE_QUARTER),
                        desktopAndAbove = display(count = 16, width = ONE_QUARTER),
                        xLargeAndAbove = display(count = 16, width = ONE_QUARTER),
                    )
                }
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Flow
        val consumers = makeConsumers(gridComponents = gridComponents, carouselComponents = carouselComponents)

        val result = renderFlowSection(section, consumers, sectionPosition = 1)

        val layoutConfigs = result!!.layoutSection!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
        // mobile: 4 grid + 1 carousel = 5 entries (no third group on mobile)
        assertThat(layoutConfigs.mobileAndAbove).hasSize(5)
        // desktop: 4 grid + 1 carousel + 16 grid = 21 entries
        assertThat(layoutConfigs.desktopAndAbove).hasSize(21)

        val allComponents = result.layoutSection!!.components
        // canonical components come from desktop/xlarge (21 items)
        assertThat(allComponents).hasSize(21)
        // first 4 are grid items 1-4
        assertThat(allComponents.subList(0, 4))
            .extracting<String> { it.loggingData!!.componentName!! }
            .containsExactly("g1", "g2", "g3", "g4")
        // 5th is the carousel
        assertThat(allComponents[4].loggingData!!.componentName).isEqualTo("carousel1")
        // next 16 are grid items 5-20 (cursor continues from offset 4)
        assertThat(allComponents.subList(5, 21))
            .extracting<String> { it.loggingData!!.componentName!! }
            .containsExactlyElementsOf((5..20).map { "g$it" })

        // mobile indices point into canonical list: [0,1,2,3] for grid + [4] for carousel
        assertThat(layoutConfigs.mobileAndAbove.map { it.componentIndex }).containsExactly(0, 1, 2, 3, 4)
        // desktop indices: 0-3 grid, 4 carousel, 5-20 grid
        assertThat(layoutConfigs.desktopAndAbove.map { it.componentIndex })
            .containsExactlyElementsOf((0..20).toList())
    }

    @Test
    fun `varying-count group followed by another group merges group-major, not viewport-major`() {
        val gridComponents = (1..8).map { component("g$it") }
        val carouselComponents = listOf(component("carousel1"))
        val section = pageTemplate(TestSources) { sources, _ ->
            flowSection(isRequiredForInteractivity = false) {
                componentGroup(source = sources.grid) {
                    responsive(
                        mobileAndAbove = display(count = 2, width = ONE_HALF),
                        tabletAndAbove = display(count = 4, width = ONE_QUARTER),
                        desktopAndAbove = display(count = 4, width = ONE_QUARTER),
                        xLargeAndAbove = display(count = 4, width = ONE_QUARTER),
                    )
                }
                componentGroup(source = sources.carousels) {
                    responsive(
                        mobileAndAbove = display(count = 1, width = FULL_WIDTH),
                        tabletAndAbove = display(count = 1, width = FULL_WIDTH),
                        desktopAndAbove = display(count = 1, width = FULL_WIDTH),
                        xLargeAndAbove = display(count = 1, width = FULL_WIDTH),
                    )
                }
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Flow
        val consumers = makeConsumers(gridComponents = gridComponents, carouselComponents = carouselComponents)

        val result = renderFlowSection(section, consumers, sectionPosition = 1)

        // The carousel must land after all 4 grid tiles in canonical order. Mobile only consumes 2
        // grid tiles before the carousel, but that must not let mobile's carousel claim an earlier
        // canonical position than tablet/desktop/xLarge's still-unconsumed 3rd and 4th grid tiles.
        assertThat(result!!.layoutSection!!.components)
            .extracting<String> { it.loggingData!!.componentName!! }
            .containsExactly("g1", "g2", "g3", "g4", "carousel1")

        val layoutConfigs = result.layoutSection!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
        // mobile sees 2 grid + 1 carousel, referencing canonical indices 0, 1, 4 - not 0, 1, 2.
        assertThat(layoutConfigs.mobileAndAbove.map { it.componentIndex }).containsExactly(0, 1, 4)
        assertThat(layoutConfigs.desktopAndAbove.map { it.componentIndex }).containsExactly(0, 1, 2, 3, 4)
    }

    @Test
    fun `varying-count group followed by another group - required-for-interactivity marking follows canonical order`() {
        val gridComponents = (1..8).map { component("g$it") }
        val carouselComponents = listOf(component("carousel1"))
        val section = pageTemplate(TestSources) { sources, _ ->
            flowSection(isRequiredForInteractivity = true) {
                numComponentsRequiredForInteractivity = 3
                componentGroup(source = sources.grid) {
                    responsive(
                        mobileAndAbove = display(count = 2, width = ONE_HALF),
                        tabletAndAbove = display(count = 4, width = ONE_QUARTER),
                        desktopAndAbove = display(count = 4, width = ONE_QUARTER),
                        xLargeAndAbove = display(count = 4, width = ONE_QUARTER),
                    )
                }
                componentGroup(source = sources.carousels) {
                    responsive(
                        mobileAndAbove = display(count = 1, width = FULL_WIDTH),
                        tabletAndAbove = display(count = 1, width = FULL_WIDTH),
                        desktopAndAbove = display(count = 1, width = FULL_WIDTH),
                        xLargeAndAbove = display(count = 1, width = FULL_WIDTH),
                    )
                }
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Flow
        val consumers = makeConsumers(gridComponents = gridComponents, carouselComponents = carouselComponents)

        val result = renderFlowSection(section, consumers, sectionPosition = 1)

        // Canonical order is [g1, g2, g3, g4, carousel1] (group-major). Marking walks that order:
        // g1/g2 apply to all 4 viewports and mark (count 0,1 < 3). g3/g4 only apply to
        // tablet/desktop/xLarge (mobile never consumes them) - g3 marks (count 2 < 3 there),
        // pushing those three viewports to 3, so g4 does not mark. carousel1 applies to all 4
        // viewports, including mobile which is still short (count 2 < 3), so it marks.
        assertThat(result!!.layoutSection!!.components)
            .extracting({ it.loggingData!!.componentName!! }, { it.isRequiredForInteractivity })
            .containsExactly(
                tuple("g1", true),
                tuple("g2", true),
                tuple("g3", true),
                tuple("g4", null),
                tuple("carousel1", true),
            )
    }

    @Test
    fun `viewport-gated copies share one slot, each viewport taking its own`() {
        val copies = viewportsInOrder.map { component("carousel_${it.name}").copy(viewports = listOf(it)) }
        val section = pageTemplate(TestSources) { sources, _ ->
            flowSection(isRequiredForInteractivity = false) {
                componentGroup(source = sources.carousels) {
                    responsive(
                        mobileAndAbove = display(count = 1, width = FULL_WIDTH),
                        tabletAndAbove = display(count = 1, width = FULL_WIDTH),
                        desktopAndAbove = display(count = 1, width = FULL_WIDTH),
                        xLargeAndAbove = display(count = 1, width = FULL_WIDTH),
                    )
                }
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Flow
        val sourceComponentMap = SourceComponentMap.create(
            producerOutput = mapOf(FakeCarouselRecommender::class to copies),
            sources = listOf(TestSources.grid, TestSources.carousels),
        )

        val layoutSection = renderFlowSection(
            section,
            ViewportConsumers(sourceComponentMap),
            1,
        )!!.layoutSection!!

        val configs = layoutSection.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
        assertThat(
            listOf(configs.mobileAndAbove, configs.tabletAndAbove, configs.desktopAndAbove, configs.xLargeAndAbove)
                .map { viewportConfigs -> viewportConfigs.map { layoutSection.components[it.componentIndex!!].viewports } },
        ).containsExactlyElementsOf(viewportsInOrder.map { listOf(listOf(it)) })
    }

    @Test
    fun `equal components at different source positions get their own index in every viewport`() {
        val divider = component("divider")
        val carousel = component("carousel1")
        val section = pageTemplate(TestSources) { sources, _ ->
            flowSection(isRequiredForInteractivity = false) {
                componentGroup(source = sources.grid) {
                    responsive(
                        mobileAndAbove = display(count = 1, width = FULL_WIDTH),
                        tabletAndAbove = display(count = 1, width = FULL_WIDTH),
                        desktopAndAbove = display(count = 1, width = FULL_WIDTH),
                        xLargeAndAbove = display(count = 1, width = FULL_WIDTH),
                    )
                }
                componentGroup(source = sources.carousels) {
                    responsive(
                        mobileAndAbove = display(count = 3, width = FULL_WIDTH),
                        tabletAndAbove = display(count = 3, width = FULL_WIDTH),
                        desktopAndAbove = display(count = 3, width = FULL_WIDTH),
                        xLargeAndAbove = display(count = 3, width = FULL_WIDTH),
                    )
                }
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Flow
        val consumers = makeConsumers(
            gridComponents = listOf(divider),
            carouselComponents = listOf(divider, carousel, divider),
        )

        val result = renderFlowSection(section, consumers, sectionPosition = 1)

        val layoutSection = result!!.layoutSection!!
        assertThat(layoutSection.components)
            .extracting<String> { it.loggingData!!.componentName!! }
            .containsExactly("divider", "divider", "carousel1", "divider")
        assertThat(layoutSection.components.map { it.id }).doesNotHaveDuplicates()
        val layoutConfigs = layoutSection.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
        listOf(
            layoutConfigs.mobileAndAbove,
            layoutConfigs.tabletAndAbove,
            layoutConfigs.desktopAndAbove,
            layoutConfigs.xLargeAndAbove,
        ).forEach { viewportConfigs ->
            assertThat(viewportConfigs.map { it.componentIndex }).containsExactly(0, 1, 2, 3)
        }
    }

    @Test
    fun `equal components around a viewport-gated one keep their own index in every viewport`() {
        val divider = component("divider")
        val desktopOnly = component("desktop_only").copy(viewports = listOf(WebClientSize.DESKTOP))
        val section = pageTemplate(TestSources) { sources, _ ->
            flowSection(isRequiredForInteractivity = false) {
                componentGroup(source = sources.carousels) {
                    responsive(
                        mobileAndAbove = display(count = 3, width = FULL_WIDTH),
                        tabletAndAbove = display(count = 3, width = FULL_WIDTH),
                        desktopAndAbove = display(count = 3, width = FULL_WIDTH),
                        xLargeAndAbove = display(count = 3, width = FULL_WIDTH),
                    )
                }
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Flow
        val consumers = makeConsumers(carouselComponents = listOf(divider, desktopOnly, divider))

        val layoutSection = renderFlowSection(section, consumers, sectionPosition = 1)!!.layoutSection!!

        assertThat(layoutSection.components)
            .extracting<String> { it.loggingData!!.componentName!! }
            .containsExactly("divider", "desktop_only", "divider")
        val configs = layoutSection.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
        assertThat(configs.mobileAndAbove.map { it.componentIndex }).containsExactly(0, 2)
        assertThat(configs.tabletAndAbove.map { it.componentIndex }).containsExactly(0, 2)
        assertThat(configs.desktopAndAbove.map { it.componentIndex }).containsExactly(0, 1, 2)
        assertThat(configs.xLargeAndAbove.map { it.componentIndex }).containsExactly(0, 2)
    }

    @Test
    fun `zero-count for all viewports - produces null result`() {
        val components = (1..4).map { component("c$it") }
        val section = pageTemplate(TestSources) { sources, _ ->
            flowSection(isRequiredForInteractivity = false) {
                componentGroup(source = sources.grid) {
                    responsive(
                        mobileAndAbove = display(count = 0, width = ONE_HALF),
                        tabletAndAbove = display(count = 0, width = ONE_HALF),
                        desktopAndAbove = display(count = 0, width = ONE_HALF),
                        xLargeAndAbove = display(count = 0, width = ONE_HALF),
                    )
                }
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Flow
        val consumers = makeConsumers(gridComponents = components)

        val result = renderFlowSection(section, consumers, sectionPosition = 1)

        assertThat(result).isNull()
    }

    @Test
    fun `zero-count on some viewports - those viewports have empty layout configs`() {
        val components = (1..4).map { component("c$it") }
        val section = pageTemplate(TestSources) { sources, _ ->
            flowSection(isRequiredForInteractivity = false) {
                componentGroup(source = sources.grid) {
                    responsive(
                        mobileAndAbove = display(count = 0, width = ONE_HALF),
                        tabletAndAbove = display(count = 4, width = ONE_QUARTER),
                        desktopAndAbove = display(count = 4, width = ONE_QUARTER),
                        xLargeAndAbove = display(count = 4, width = ONE_QUARTER),
                    )
                }
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Flow
        val consumers = makeConsumers(gridComponents = components)

        val result = renderFlowSection(section, consumers, sectionPosition = 1)

        assertThat(result).isNotNull()
        val layoutConfigs = result!!.layoutSection!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
        assertThat(layoutConfigs.mobileAndAbove).isEmpty()
        assertThat(layoutConfigs.desktopAndAbove.map { it.componentWidth }).containsExactly(25f, 25f, 25f, 25f)
    }

    @Test
    fun `rowSpacing and columnSpacing are wired to FlowLayout`() {
        val components = (1..4).map { component("c$it") }
        val section = pageTemplate(TestSources) { sources, _ ->
            flowSection(isRequiredForInteractivity = false) {
                rowSpacing = responsive(
                    mobileAndAbove = Spacing.S,
                    tabletAndAbove = Spacing.R,
                    desktopAndAbove = Spacing.L,
                    xLargeAndAbove = Spacing.L,
                )
                columnSpacing = responsive(
                    mobileAndAbove = Spacing.XS,
                    tabletAndAbove = Spacing.S,
                    desktopAndAbove = Spacing.S,
                    xLargeAndAbove = Spacing.S,
                )
                componentGroup(source = sources.grid) {
                    responsive(
                        mobileAndAbove = display(count = 4, width = ONE_QUARTER),
                        tabletAndAbove = display(count = 4, width = ONE_QUARTER),
                        desktopAndAbove = display(count = 4, width = ONE_QUARTER),
                        xLargeAndAbove = display(count = 4, width = ONE_QUARTER),
                    )
                }
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Flow
        val consumers = makeConsumers(gridComponents = components)

        val result = renderFlowSection(section, consumers, sectionPosition = 1)

        val flowLayout = result!!.layoutSection!!.layout!!.flowLayout!!
        assertThat(flowLayout.rowSpacing!!.mobileAndAbove).isEqualTo(Spacing.S)
        assertThat(flowLayout.rowSpacing!!.tabletAndAbove).isEqualTo(Spacing.R)
        assertThat(flowLayout.rowSpacing!!.desktopAndAbove).isEqualTo(Spacing.L)
        assertThat(flowLayout.columnSpacing!!.mobileAndAbove).isEqualTo(Spacing.XS)
        assertThat(flowLayout.columnSpacing!!.desktopAndAbove).isEqualTo(Spacing.S)
    }

    @Test
    fun `no rowSpacing or columnSpacing when not specified`() {
        val components = listOf(component("c1"))
        val section = pageTemplate(TestSources) { sources, _ ->
            flowSection(isRequiredForInteractivity = false) {
                componentGroup(source = sources.grid) {
                    responsive(
                        mobileAndAbove = display(count = 1, width = FULL_WIDTH),
                        tabletAndAbove = display(count = 1, width = FULL_WIDTH),
                        desktopAndAbove = display(count = 1, width = FULL_WIDTH),
                        xLargeAndAbove = display(count = 1, width = FULL_WIDTH),
                    )
                }
            }
        }.sectionsBuilder(SourceComponentMap.empty())[0] as TemplateSection.Flow
        val consumers = makeConsumers(gridComponents = components)

        val result = renderFlowSection(section, consumers, sectionPosition = 1)

        val flowLayout = result!!.layoutSection!!.layout!!.flowLayout!!
        assertThat(flowLayout.rowSpacing).isNull()
        assertThat(flowLayout.columnSpacing).isNull()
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
    private class FakeCarouselRecommender : StubRecommender()
}
