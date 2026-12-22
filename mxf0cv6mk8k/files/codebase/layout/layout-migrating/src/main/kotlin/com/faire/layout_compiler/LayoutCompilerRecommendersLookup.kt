package com.faire.layout_compiler

import com.google.inject.Binding
import com.google.inject.Injector
import com.google.inject.Key
import com.google.inject.TypeLiteral
import com.google.inject.name.Names
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Resolves the recommenders available to a [LayoutCompiler] from the Guice bindings registered
 * via [LayoutRecommendersModule.bindRecommendersFromSource] for the compiler class. Compilers with
 * no bindings receive an empty list.
 */
@Singleton
class LayoutCompilerRecommendersLookup @Inject internal constructor(
    private val injector: Injector,
) {
    fun getIdentifierBasedRecommenders(
        compilerClass: Class<*>,
    ): List<IdentifierBasedComponentRecommender<out RecommenderData, out RecommenderData>> =
        lookupSet(IDENTIFIER_BASED_SET_TYPE, "${compilerClass.simpleName}.$IDENTIFIER_BASED_SUFFIX")

    fun getGlobalRecommenders(
        compilerClass: Class<*>,
    ): List<GlobalComponentRecommender<out RecommenderData, out RecommenderData>> =
        lookupSet(GLOBAL_SET_TYPE, "${compilerClass.simpleName}.$GLOBAL_SUFFIX")

    fun getProducerBasedRecommenders(
        compilerClass: Class<*>,
    ): List<ComponentProducerRecommender<out RecommenderData>> =
        lookupSet(PRODUCER_BASED_SET_TYPE, "${compilerClass.simpleName}.$PRODUCER_BASED_SUFFIX")

    private fun <T> lookupSet(typeLiteral: TypeLiteral<Set<T>>, name: String): List<T> {
        val key: Key<Set<T>> = Key.get(typeLiteral, Names.named(name))
        @Suppress("UNCHECKED_CAST")
        val binding: Binding<Set<T>>? = injector.getExistingBinding(key) as? Binding<Set<T>>
        return binding?.provider?.get()?.toList() ?: listOf()
    }

    companion object {
        private const val IDENTIFIER_BASED_SUFFIX = "identifierBased"
        private const val GLOBAL_SUFFIX = "global"
        private const val PRODUCER_BASED_SUFFIX = "producerBased"

        internal val IDENTIFIER_BASED_SET_TYPE =
            object : TypeLiteral<Set<IdentifierBasedComponentRecommender<out RecommenderData, out RecommenderData>>>() {}

        internal val GLOBAL_SET_TYPE =
            object : TypeLiteral<Set<GlobalComponentRecommender<out RecommenderData, out RecommenderData>>>() {}

        internal val PRODUCER_BASED_SET_TYPE =
            object : TypeLiteral<Set<ComponentProducerRecommender<out RecommenderData>>>() {}
    }
}
