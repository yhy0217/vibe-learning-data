package com.faire.layout_compiler.page_template

import com.faire.layout_compiler.ComponentRecommender
import kotlin.reflect.KClass

abstract class RecommenderSource {

    private val _sources = mutableListOf<Source>()

    val sources: List<Source>
        get() = _sources.toList()

    val allRecommenders: List<KClass<out ComponentRecommender<*, *>>>
        get() = sources.flatMap { it.recommenders }.distinct()

    protected fun source(block: SourceBuilder.() -> Unit): Source {
        val builder = SourceBuilder()
        builder.block()
        val source = Source(builder.recommenders.toList())
        _sources.add(source)
        return source
    }

    /**
     * Builds a [Source] from recommender classes resolved at runtime (e.g. from a request-scoped
     * ordered list of recommender class names), rather than a compile-time [recommender] block.
     */
    protected fun dynamicSource(kClasses: List<KClass<out ComponentRecommender<*, *>>>): Source =
        source { for (kClass in kClasses) { recommenders.add(kClass) } }

    class Source internal constructor(
        val recommenders: List<KClass<out ComponentRecommender<*, *>>>,
    )

    class SourceBuilder internal constructor() {
        val recommenders = mutableListOf<KClass<out ComponentRecommender<*, *>>>()

        inline fun <reified T : ComponentRecommender<*, *>> recommender() {
            recommenders.add(T::class)
        }
    }
}
