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
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.reflect.KClass

@TagProductArea(ProductArea.SDUI)
internal class RecommenderSourceTest {

    private data class DataA(
        override val recommenderClassName: String? = null,
        override val identifier: String? = null,
        override val onClickEventName: String? = null,
        override val type: ComponentType? = null,
    ) : RecommenderData

    private data class DataB(
        override val recommenderClassName: String? = null,
        override val identifier: String? = null,
        override val onClickEventName: String? = null,
        override val type: ComponentType? = null,
    ) : RecommenderData

    private data class DataC(
        override val recommenderClassName: String? = null,
        override val identifier: String? = null,
        override val onClickEventName: String? = null,
        override val type: ComponentType? = null,
    ) : RecommenderData

    private class RecommenderA : ComponentRecommender<DataA, DataA> {
        override fun generate(context: LayoutCalculatorContext, identifier: String): Nothing? = null
        override fun update(context: LayoutCompilerContext, data: DataA): DataA = data
        override fun convert(context: LayoutCompilerContext, data: DataA, batch: TileBatch): List<Component> = listOf()
    }

    private class RecommenderB : ComponentRecommender<DataB, DataB> {
        override fun generate(context: LayoutCalculatorContext, identifier: String): Nothing? = null
        override fun update(context: LayoutCompilerContext, data: DataB): DataB = data
        override fun convert(context: LayoutCompilerContext, data: DataB, batch: TileBatch): List<Component> = listOf()
    }

    private class RecommenderC : ComponentRecommender<DataC, DataC> {
        override fun generate(context: LayoutCalculatorContext, identifier: String): Nothing? = null
        override fun update(context: LayoutCompilerContext, data: DataC): DataC = data
        override fun convert(context: LayoutCompilerContext, data: DataC, batch: TileBatch): List<Component> = listOf()
    }

    private object TestPageRecommenders : RecommenderSource() {
        val first = source {
            recommender<RecommenderA>()
            recommender<RecommenderB>()
        }
        val second = source {
            recommender<RecommenderC>()
        }
    }

    private object TestPageRecommendersWithDuplicate : RecommenderSource() {
        val first = source {
            recommender<RecommenderA>()
            recommender<RecommenderB>()
        }
        val second = source {
            recommender<RecommenderB>()
            recommender<RecommenderC>()
        }
    }

    private class TestDynamicPageRecommenders(kClasses: List<KClass<out ComponentRecommender<*, *>>>) : RecommenderSource() {
        val all = dynamicSource(kClasses)
    }

    @Test
    fun `sources returns all registered sources`() {
        assertThat(TestPageRecommenders.sources).containsExactly(
            TestPageRecommenders.first,
            TestPageRecommenders.second,
        )
    }

    @Test
    fun `source identity is preserved via reference equality`() {
        val first = TestPageRecommenders.first
        assertThat(TestPageRecommenders.sources[0]).isSameAs(first)
        assertThat(TestPageRecommenders.sources[1]).isSameAs(TestPageRecommenders.second)
    }

    @Test
    fun `recommender ordering within a source is preserved`() {
        assertThat(TestPageRecommenders.first.recommenders).containsExactly(
            RecommenderA::class,
            RecommenderB::class,
        )
        assertThat(TestPageRecommenders.second.recommenders).containsExactly(
            RecommenderC::class,
        )
    }

    @Test
    fun `sources returns empty list when no sources declared`() {
        val empty = object : RecommenderSource() {}
        assertThat(empty.sources).isEmpty()
    }

    @Test
    fun `allRecommenders flattens recommenders across every declared source`() {
        assertThat(TestPageRecommenders.allRecommenders).containsExactly(
            RecommenderA::class,
            RecommenderB::class,
            RecommenderC::class,
        )
    }

    @Test
    fun `allRecommenders dedupes a recommender declared in more than one source`() {
        assertThat(TestPageRecommendersWithDuplicate.allRecommenders).containsExactly(
            RecommenderA::class,
            RecommenderB::class,
            RecommenderC::class,
        )
    }

    @Test
    fun `allRecommenders reflects a dynamicSource-built source`() {
        val source = TestDynamicPageRecommenders(listOf(RecommenderB::class, RecommenderA::class))
        assertThat(source.allRecommenders).containsExactly(RecommenderB::class, RecommenderA::class)
    }

    @Test
    fun `allRecommenders is empty when no sources declared`() {
        val empty = object : RecommenderSource() {}
        assertThat(empty.allRecommenders).isEmpty()
    }
}
