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
import com.faire.proto.data.WebClientSize
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.reflect.KClass

@TagProductArea(ProductArea.SDUI)
internal class SourceComponentMapTest {

    private object TestSources : RecommenderSource() {
        val grid = source { recommender<FakeGridRecommender>() }
        val carousels = source { recommender<FakeCarouselRecommender>() }
        val empty = source { recommender<FakeEmptyRecommender>() }
        val combined = source {
            recommender<FakeGridRecommender>()
            recommender<FakeCarouselRecommender>()
        }
    }

    private fun component(name: String): Component = Component(
        loggingData = ComponentLoggingData(componentName = name),
    )

    private fun makeMap(
        gridComponents: List<Component> = listOf(),
        carouselComponents: List<Component> = listOf(),
    ): SourceComponentMap {
        val producerOutput: Map<KClass<out ComponentRecommender<*, *>>, List<Component>> = mapOf(
            FakeGridRecommender::class to gridComponents,
            FakeCarouselRecommender::class to carouselComponents,
        )
        return SourceComponentMap.create(
            producerOutput = producerOutput,
            sources = listOf(TestSources.grid, TestSources.carousels, TestSources.empty),
        )
    }

    @Test
    fun `empty map has no registered sources, create registers the given sources`() {
        assertThat(SourceComponentMap.empty().hasRegisteredSources()).isFalse()
        assertThat(makeMap().hasRegisteredSources()).isTrue()
    }

    @Test
    fun `basic mapping - source returns components from its recommender`() {
        val c1 = component("c1")
        val c2 = component("c2")
        val map = makeMap(gridComponents = listOf(c1, c2))
        val consumer = map.consumer()

        assertThat(consumer.consumeComponents(TestSources.grid, 2)).containsExactly(c1, c2)
    }

    @Test
    fun `sequential consumption - cursor advances`() {
        val components = (1..6).map { component("c$it") }
        val map = makeMap(gridComponents = components)
        val consumer = map.consumer()

        val first = consumer.consumeComponents(TestSources.grid, 4)
        val second = consumer.consumeComponents(TestSources.grid, 2)

        assertThat(first).containsExactly(components[0], components[1], components[2], components[3])
        assertThat(second).containsExactly(components[4], components[5])
    }

    @Test
    fun `forViewport drops components gated to other viewports`() {
        val mobile = component("mobile").copy(viewports = listOf(WebClientSize.MOBILE))
        val desktop = component("desktop").copy(viewports = listOf(WebClientSize.DESKTOP))
        val ungated = component("ungated")
        val map = makeMap(gridComponents = listOf(mobile, desktop, ungated))

        assertThat(map.forViewport(WebClientSize.DESKTOP)[TestSources.grid]).containsExactly(desktop, ungated)
        assertThat(map.forViewport(WebClientSize.MOBILE)[TestSources.grid]).containsExactly(mobile, ungated)
        assertThat(map[TestSources.grid]).containsExactly(mobile, desktop, ungated)
    }

    @Test
    fun `shared source cursor - second consumption continues from where first left off`() {
        val components = (1..20).map { component("c$it") }
        val map = makeMap(gridComponents = components)
        val consumer = map.consumer()

        consumer.consumeComponents(TestSources.grid, 4)
        val second = consumer.consumeComponents(TestSources.grid, 3)

        assertThat(second).containsExactly(components[4], components[5], components[6])
    }

    @Test
    fun `exhausted source - returns fewer than requested without throwing`() {
        val components = listOf(component("c1"), component("c2"))
        val map = makeMap(gridComponents = components)
        val consumer = map.consumer()

        val result = consumer.consumeComponents(TestSources.grid, 10)

        assertThat(result).hasSize(2)
        assertThat(result).containsExactlyElementsOf(components)
    }

    @Test
    fun `exhausted source - subsequent consume returns empty`() {
        val components = listOf(component("c1"))
        val map = makeMap(gridComponents = components)
        val consumer = map.consumer()

        consumer.consumeComponents(TestSources.grid, 5)
        val second = consumer.consumeComponents(TestSources.grid, 5)

        assertThat(second).isEmpty()
    }

    @Test
    fun `source with no components in producer output returns empty`() {
        val map = makeMap()
        val consumer = map.consumer()

        assertThat(consumer.consumeComponents(TestSources.empty, 5)).isEmpty()
    }

    @Test
    fun `multiple sources have independent cursors`() {
        val gridComps = (1..4).map { component("g$it") }
        val carouselComps = (1..3).map { component("cr$it") }
        val map = makeMap(gridComponents = gridComps, carouselComponents = carouselComps)
        val consumer = map.consumer()

        consumer.consumeComponents(TestSources.grid, 2)
        val carouselResult = consumer.consumeComponents(TestSources.carousels, 2)
        val gridResult = consumer.consumeComponents(TestSources.grid, 2)

        assertThat(carouselResult).containsExactly(carouselComps[0], carouselComps[1])
        assertThat(gridResult).containsExactly(gridComps[2], gridComps[3])
    }

    @Test
    fun `source with multiple recommenders - second consume spans across recommender boundary`() {
        val recommenderAComponents = (1..3).map { component("a$it") }
        val recommenderBComponents = (1..3).map { component("b$it") }
        val producerOutput: Map<KClass<out ComponentRecommender<*, *>>, List<Component>> = mapOf(
            FakeGridRecommender::class to recommenderAComponents,
            FakeCarouselRecommender::class to recommenderBComponents,
        )
        val map = SourceComponentMap.create(
            producerOutput = producerOutput,
            sources = listOf(TestSources.combined),
        )
        val consumer = map.consumer()

        val firstConsume = consumer.consumeComponents(TestSources.combined, 2)
        val secondConsume = consumer.consumeComponents(TestSources.combined, 2)

        assertThat(firstConsume).containsExactly(recommenderAComponents[0], recommenderAComponents[1])
        // cursor was at 2; combined list is [a1,a2,a3,b1,b2,b3], so next 2 are a3 and b1
        assertThat(secondConsume).containsExactly(recommenderAComponents[2], recommenderBComponents[0])
    }

    @Test
    fun `each consumer call creates independent cursor state`() {
        val components = (1..4).map { component("c$it") }
        val map = makeMap(gridComponents = components)

        val consumer1 = map.consumer()
        val consumer2 = map.consumer()

        consumer1.consumeComponents(TestSources.grid, 2)
        val result = consumer2.consumeComponents(TestSources.grid, 4)

        assertThat(result).containsExactlyElementsOf(components)
    }

    @Test
    fun `consumed components carry their source and offset so equal components stay distinct`() {
        val divider = component("divider")
        val map = makeMap(gridComponents = listOf(divider, component("c1"), divider))
        val consumer = map.consumer()

        val consumed = consumer.consume(TestSources.grid, 3)

        assertThat(consumed.map { it.slot }).containsExactly(
            SourceSlot(source = TestSources.grid, offset = 0),
            SourceSlot(source = TestSources.grid, offset = 1),
            SourceSlot(source = TestSources.grid, offset = 2),
        )
    }

    @Test
    fun `a viewport's consumer reports offsets in the full source, not in the viewport's filtered list`() {
        val desktop = component("desktop").copy(viewports = listOf(WebClientSize.DESKTOP))
        val map = makeMap(gridComponents = listOf(component("c1"), desktop, component("c2")))

        val consumed = map.forViewport(WebClientSize.MOBILE).consumer().consume(TestSources.grid, 2)

        assertThat(consumed.map { it.slot.offset }).containsExactly(0, 2)
    }

    private fun SourceConsumer.consumeComponents(source: RecommenderSource.Source, count: Int): List<Component> =
        consume(source, count).map { it.component }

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
    private class FakeEmptyRecommender : StubRecommender()
}
