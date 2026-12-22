package com.faire.layout_compiler

import com.faire.core.inject.newMultibinder
import com.faire.core.misk.inject.InstallOnceModule
import com.faire.layout_compiler.page_template.RecommenderSource
import com.google.inject.multibindings.Multibinder
import com.google.inject.name.Names
import kotlin.reflect.KClass
import kotlin.reflect.full.isSubclassOf

/**
 * Abstract module that simplifies recommender binding by combining Guice set and
 * [RecommenderData] MapBinder registration in a single call.
 *
 * Use [bindRecommendersFromSource] to bind every recommender declared by a [RecommenderSource]
 * for a specific [LayoutCompiler] subclass in one call. The [RecommenderSource] is the single
 * declaration point for both this binding and the compiler's page-template section ordering —
 * treat it as the source of truth and never add a recommender to it solely to make a binding
 * match; fix the binding side instead (e.g. `source.allRecommenders - excludedClass`, or
 * [unionOf] across several constructions of a dynamic source — see their KDocs).
 *
 * Use [bindRecommenderData] for directly-injected recommenders (not via a set) that still need
 * [RecommenderData] deserialization registration, or for recommender class name aliases.
 */
abstract class LayoutRecommendersModule : InstallOnceModule() {

    // -------------------------------------------------------------------------
    // Recommender data registration
    // -------------------------------------------------------------------------

    /**
     * Registers [overriddenClassName] (or [recommenderClass]'s simple name when omitted) in
     * the [RecommenderData] MapBinder. The data class is resolved from [recommenderClass] via
     * [ComponentRecommender.getDataClassFor].
     *
     * Two uses:
     *
     * 1. **Recommender class name alias** — when a recommender overrides its class name via
     *    [RecommenderConfig.recommenderClassNameOverride], the overridden name must also exist
     *    in the MapBinder for deserialization. Pass the overridden name explicitly as
     *    [overriddenClassName].
     *
     * 2. **Directly-injected recommender** — when a recommender is injected directly into a
     *    [LayoutCompiler] constructor rather than via a qualified set, omit [overriddenClassName]
     *    to register the recommender's own simple name:
     *    ```kotlin
     *    bindRecommenderData(SomeDirectlyInjectedRecommender::class)
     *    ```
     *
     * @param recommenderClass The recommender whose data class will be looked up via reflection
     * @param overriddenClassName The name to register; defaults to [recommenderClass]'s simple name
     */
    protected fun bindRecommenderData(
        recommenderClass: KClass<out ComponentRecommender<out RecommenderData, out RecommenderData>>,
        overriddenClassName: String = recommenderClass.simpleName!!,
    ) {
        val dataClass = ComponentRecommender.getDataClassFor(recommenderClass)
        @Suppress("UNCHECKED_CAST")
        newMapBinder<String, KClass<@JvmSuppressWildcards RecommenderData>>()
            .permitDuplicates()
            .addBinding(overriddenClassName)
            .toInstance(dataClass as KClass<RecommenderData>)
    }

    /**
     * Binds every recommender declared by [source] (its [RecommenderSource.allRecommenders]) for
     * a specific [LayoutCompiler] subclass [C]. [source] must already be fully enumerated — for a
     * compiler whose [RecommenderSource] narrows per request, pass a construction of that source
     * covering every recommender it can ever select, not a request-scoped instance.
     */
    protected inline fun <reified C : LayoutCompiler<*>> bindRecommendersFromSource(source: RecommenderSource) {
        bindRecommendersFromSource<C>(source.allRecommenders)
    }

    /**
     * Flattens every recommender declared across [sources] into one deduped list. Use this to
     * cover a dynamic [RecommenderSource]'s full range without adding a parameter to the source
     * class itself — construct it once per branch with whatever existing parameter values select
     * that branch (e.g. `ProductPageRecommenderSource(pdpFeedAsGrid = true)` and `(false)`), then
     * pass `unionOf(...)` to [bindRecommendersFromSource]. Also handy as the starting point for a
     * deployable-specific exclusion: `unionOf(...) - excludedClass`.
     */
    protected fun unionOf(vararg sources: RecommenderSource): List<KClass<out ComponentRecommender<*, *>>> =
        sources.flatMap { it.allRecommenders }.distinct()

    /**
     * Binds every recommender in [recommenders] for a specific [LayoutCompiler] subclass [C] —
     * both the compiler-scoped Multibinder set (partitioned by each recommender's declared
     * supertype into a producer-based/identifier-based/global set, each resolvable via
     * [LayoutCompilerRecommendersLookup]) and the [RecommenderData] MapBinder registration (via
     * [bindRecommenderData]). Use the [RecommenderSource] overload above by default; use this one
     * directly when a deployable can't bind every recommender its shared compiler's
     * [RecommenderSource] declares (e.g. a recommender whose dependencies are only wired in one of
     * the monolith/layout-app Guice graphs) — pass `source.allRecommenders - excludedClass` for
     * that deployable's binding.
     */
    protected inline fun <reified C : LayoutCompiler<*>> bindRecommendersFromSource(
        recommenders: List<KClass<out ComponentRecommender<*, *>>>,
    ) {
        val name = C::class.java.simpleName
        val producerBased = binder()
            .newMultibinder<ComponentProducerRecommender<out RecommenderData>>(
                Names.named("$name.producerBased"),
            )
        val identifierBased = binder()
            .newMultibinder<IdentifierBasedComponentRecommender<out RecommenderData, out RecommenderData>>(
                Names.named("$name.identifierBased"),
            )
        val global = binder()
            .newMultibinder<GlobalComponentRecommender<out RecommenderData, out RecommenderData>>(
                Names.named("$name.global"),
            )

        for (kClass in recommenders) {
            bindRecommenderData(kClass)
            when {
                // Checked first so a ComponentProducerRecommender (which also implements
                // ComponentRecommender) never falls into one of the legacy buckets below.
                kClass.isSubclassOf(ComponentProducerRecommender::class) -> producerBased.registerTo(kClass)
                kClass.isSubclassOf(IdentifierBasedComponentRecommender::class) -> identifierBased.registerTo(kClass)
                kClass.isSubclassOf(GlobalComponentRecommender::class) -> global.registerTo(kClass)
                else -> error(
                    "${kClass.simpleName} must implement exactly one of " +
                        "ComponentProducerRecommender/IdentifierBasedComponentRecommender/" +
                        "GlobalComponentRecommender",
                )
            }
        }
    }
}

/**
 * Registers a recommender class resolved via reflection (not a compile-time reified type) into
 * [this] Multibinder. Guice's own [Multibinder.addBinding] requires the target class to be
 * statically known as a subtype of [T]; [isSubclassOf] confirms that at runtime instead, which
 * Kotlin's type system cannot express without this cast.
 */
@PublishedApi
@Suppress("UNCHECKED_CAST")
internal fun <T> Multibinder<T>.registerTo(kClass: KClass<out ComponentRecommender<*, *>>) {
    addBinding().to(kClass.java as Class<out T>)
}
