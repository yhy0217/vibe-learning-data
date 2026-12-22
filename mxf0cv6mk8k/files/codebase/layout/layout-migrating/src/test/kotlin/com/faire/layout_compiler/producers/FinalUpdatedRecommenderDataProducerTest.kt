package com.faire.layout_compiler.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutSectionEnums.ComponentWidths.FULL_WIDTH
import com.faire.layout.ResponsiveValue
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.GlobalComponentRecommender
import com.faire.layout_compiler.IdentifierBasedComponentRecommender
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.page_template.RecommenderSource
import com.faire.layout_compiler.page_template.display
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.proto.data.Component
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class FinalUpdatedRecommenderDataProducerTest {

    private val producer = FinalUpdatedRecommenderDataProducer()
    private val context = UnimplementedLayoutCompilerContext()

    @Test
    fun `merges successful producer-collector results into recommender data`() {
        val identifier = "produced_identifier"

        val legacyItem = SimpleRecommenderData(
            identifier = identifier,
            recommenderClassName = "LegacyRecommender",
            onClickEventName = null,
            type = ComponentType.BUTTON,
        )
        val producedItem = SimpleRecommenderData(
            identifier = identifier,
            recommenderClassName = "ProducerRecommender",
            onClickEventName = null,
            type = ComponentType.BUTTON,
        )

        val result = producer.produces(
            context = context,
            updatedRecommenderData = listOf(legacyItem),
            // A node that is filtered out (null) alongside one that produced data.
            producedRecommenderData = listOf(Result.success(null), Result.success(producedItem)),
        )

        assertThat(result).containsExactly(legacyItem, producedItem)
    }

    @Test
    fun `drops failed producer-collector results instead of throwing`() {
        val result = producer.produces(
            context = context,
            updatedRecommenderData = listOf(),
            producedRecommenderData = listOf(Result.failure(RuntimeException("boom"))),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `orders recommender data by section usage order when a page template is present`() {
        val identifier = "page_template_identifier"

        val layoutCompiler = mockk<LayoutCompiler<*>>(relaxed = true)
        every { layoutCompiler.globalRecommenders } returns listOf(FakeRecommenderA(), FakeRecommenderB())
        context.setLayoutCompiler(layoutCompiler)

        // Template renders sourceA before sourceB, even though the source config below declares
        // sourceB first - the resulting order should follow section usage, not declaration order.
        val template = pageTemplate(TestRecommenderSource) { sources, _ ->
            stackSection(
                isRequiredForInteractivity = false,
                style = SectionStyle(),
                rowSpacing = ResponsiveValue.uniform(Spacing.S),
            ) {
                componentGroup(source = sources.sourceA)
            }
            flowSection(isRequiredForInteractivity = false) {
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
        every { layoutCompiler.getPageTemplate(any()) } returns template

        val dataB = SimpleRecommenderData(
            identifier = identifier,
            recommenderClassName = "FakeRecommenderB",
            onClickEventName = null,
            type = ComponentType.BUTTON,
        )
        val dataA = SimpleRecommenderData(
            identifier = identifier,
            recommenderClassName = "FakeRecommenderA",
            onClickEventName = null,
            type = ComponentType.BUTTON,
        )

        val result = producer.produces(
            context = context,
            // B-then-A order to prove the result is reordered, not passed through.
            updatedRecommenderData = listOf(dataB, dataA),
            producedRecommenderData = listOf(),
        )

        assertThat(result).containsExactly(dataA, dataB)
    }

    @Test
    fun `appends recommender data for sources not used by any rendered section instead of dropping it`() {
        val identifier = "unused_source_identifier"

        val layoutCompiler = mockk<LayoutCompiler<*>>(relaxed = true)
        every { layoutCompiler.globalRecommenders } returns
            listOf(FakeRecommenderA(), FakeRecommenderB(), FakeRecommenderC())
        context.setLayoutCompiler(layoutCompiler)

        // sourceC is declared on the config but never referenced by a section - simulating a
        // section that's conditionally skipped (e.g. gated on a flag unrelated to components).
        val template = pageTemplate(TestRecommenderSource) { sources, _ ->
            stackSection(
                isRequiredForInteractivity = false,
                style = SectionStyle(),
                rowSpacing = ResponsiveValue.uniform(Spacing.S),
            ) {
                componentGroup(source = sources.sourceA)
            }
            flowSection(isRequiredForInteractivity = false) {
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
        every { layoutCompiler.getPageTemplate(any()) } returns template

        val dataA = SimpleRecommenderData(
            identifier = identifier,
            recommenderClassName = "FakeRecommenderA",
            onClickEventName = null,
            type = ComponentType.BUTTON,
        )
        val dataB = SimpleRecommenderData(
            identifier = identifier,
            recommenderClassName = "FakeRecommenderB",
            onClickEventName = null,
            type = ComponentType.BUTTON,
        )
        val dataC = SimpleRecommenderData(
            identifier = identifier,
            recommenderClassName = "FakeRecommenderC",
            onClickEventName = null,
            type = ComponentType.BUTTON,
        )

        val result = producer.produces(
            context = context,
            updatedRecommenderData = listOf(dataC, dataB, dataA),
            producedRecommenderData = listOf(),
        )

        // dataC's source is never rendered by a section, so it can't be placed in true order -
        // it's appended at the end rather than dropped.
        assertThat(result).containsExactly(dataA, dataB, dataC)
    }

    @Test
    fun `resolves recommender class name overrides instead of using the simple class name`() {
        val identifier = "override_identifier"

        val layoutCompiler = mockk<LayoutCompiler<*>>(relaxed = true)
        every { layoutCompiler.globalRecommenders } returns listOf(FakeRecommenderA(), FakeRecommenderWithOverride())
        context.setLayoutCompiler(layoutCompiler)

        val template = pageTemplate(TestRecommenderSource) { sources, _ ->
            stackSection(
                isRequiredForInteractivity = false,
                style = SectionStyle(),
                rowSpacing = ResponsiveValue.uniform(Spacing.S),
            ) {
                componentGroup(source = sources.sourceOverride)
            }
            flowSection(isRequiredForInteractivity = false) {
                componentGroup(source = sources.sourceA) {
                    responsive(
                        mobileAndAbove = display(count = 1, width = FULL_WIDTH),
                        tabletAndAbove = display(count = 1, width = FULL_WIDTH),
                        desktopAndAbove = display(count = 1, width = FULL_WIDTH),
                        xLargeAndAbove = display(count = 1, width = FULL_WIDTH),
                    )
                }
            }
        }
        every { layoutCompiler.getPageTemplate(any()) } returns template

        val dataA = SimpleRecommenderData(
            identifier = identifier,
            recommenderClassName = "FakeRecommenderA",
            onClickEventName = null,
            type = ComponentType.BUTTON,
        )
        // Data is keyed by the override name, not the recommender's simple class name.
        val dataOverride = SimpleRecommenderData(
            identifier = identifier,
            recommenderClassName = "OverriddenRecommenderName",
            onClickEventName = null,
            type = ComponentType.BUTTON,
        )

        val result = producer.produces(
            context = context,
            updatedRecommenderData = listOf(dataA, dataOverride),
            producedRecommenderData = listOf(),
        )

        assertThat(result).containsExactly(dataOverride, dataA)
    }

    @Test
    fun `resolves override name for a recommender that is also aliased under its own simple name`() {
        val identifier = "mismatch_identifier"

        // Identifier-based recommenders with a class name override are additionally aliased under
        // their own simple name in recommenderByClassName (see LayoutCompilerContext.recommenderByClassName).
        // Fetched/calculated data is generated and dispatched under the override name (the dynamo
        // storage identity), not the alias, so that must be the name we order/match by here.
        val layoutCompiler = mockk<LayoutCompiler<*>>(relaxed = true)
        every { layoutCompiler.identifierBasedRecommenders } returns
            listOf(FakeIdentifierRecommenderWithMismatchedOverride())
        context.setLayoutCompiler(layoutCompiler)

        val template = pageTemplate(TestRecommenderSource) { sources, _ ->
            stackSection(
                isRequiredForInteractivity = false,
                style = SectionStyle(),
                rowSpacing = ResponsiveValue.uniform(Spacing.S),
            ) {
                componentGroup(source = sources.sourceMismatchedOverride)
            }
        }
        every { layoutCompiler.getPageTemplate(any()) } returns template

        val dataUnderOverrideName = SimpleRecommenderData(
            identifier = identifier,
            recommenderClassName = "SomeOtherRecommenderName",
            onClickEventName = null,
            type = ComponentType.BUTTON,
        )

        val result = producer.produces(
            context = context,
            updatedRecommenderData = listOf(dataUnderOverrideName),
            producedRecommenderData = listOf(),
        )

        assertThat(result).containsExactly(dataUnderOverrideName)
    }

    private data class SimpleRecommenderData(
        override val identifier: String?,
        override val recommenderClassName: String?,
        override val onClickEventName: String?,
        override val type: ComponentType?,
    ) : RecommenderData

    private object TestRecommenderSource : RecommenderSource() {
        val sourceB = source { recommender<FakeRecommenderB>() }
        val sourceA = source { recommender<FakeRecommenderA>() }
        val sourceC = source { recommender<FakeRecommenderC>() }
        val sourceOverride = source { recommender<FakeRecommenderWithOverride>() }
        val sourceMismatchedOverride = source { recommender<FakeIdentifierRecommenderWithMismatchedOverride>() }
    }

    private class FakeRecommenderA : GlobalComponentRecommender<RecommenderData, RecommenderData> {
        override fun generate(context: LayoutCalculatorContext): List<RecommenderData>? = null
        override fun update(context: LayoutCompilerContext, data: RecommenderData): RecommenderData? = data
        override fun convert(context: LayoutCompilerContext, data: RecommenderData, batch: TileBatch): List<Component> = listOf()
    }

    private class FakeRecommenderB : GlobalComponentRecommender<RecommenderData, RecommenderData> {
        override fun generate(context: LayoutCalculatorContext): List<RecommenderData>? = null
        override fun update(context: LayoutCompilerContext, data: RecommenderData): RecommenderData? = data
        override fun convert(context: LayoutCompilerContext, data: RecommenderData, batch: TileBatch): List<Component> = listOf()
    }

    private class FakeRecommenderC : GlobalComponentRecommender<RecommenderData, RecommenderData> {
        override fun generate(context: LayoutCalculatorContext): List<RecommenderData>? = null
        override fun update(context: LayoutCompilerContext, data: RecommenderData): RecommenderData? = data
        override fun convert(context: LayoutCompilerContext, data: RecommenderData, batch: TileBatch): List<Component> = listOf()
    }

    private class FakeRecommenderWithOverride : GlobalComponentRecommender<RecommenderData, RecommenderData> {
        override val config = RecommenderConfig(shuffleTokens = true, recommenderClassNameOverride = "OverriddenRecommenderName")
        override fun generate(context: LayoutCalculatorContext): List<RecommenderData>? = null
        override fun update(context: LayoutCompilerContext, data: RecommenderData): RecommenderData? = data
        override fun convert(context: LayoutCompilerContext, data: RecommenderData, batch: TileBatch): List<Component> = listOf()
    }

    private class FakeIdentifierRecommenderWithMismatchedOverride : IdentifierBasedComponentRecommender<RecommenderData, RecommenderData> {
        override val config = RecommenderConfig(shuffleTokens = true, recommenderClassNameOverride = "SomeOtherRecommenderName")
        override fun generate(context: LayoutCalculatorContext, identifier: String): List<RecommenderData>? = null
        override fun update(context: LayoutCompilerContext, data: RecommenderData): RecommenderData? = data
        override fun convert(context: LayoutCompilerContext, data: RecommenderData, batch: TileBatch): List<Component> = listOf()
    }
}
