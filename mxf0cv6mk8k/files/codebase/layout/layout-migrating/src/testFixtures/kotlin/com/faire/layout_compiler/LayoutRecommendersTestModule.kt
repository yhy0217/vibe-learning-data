package com.faire.layout_compiler

import kotlin.reflect.KClass

/**
 * Abstract test module extending [LayoutRecommendersModule] with an additional helper for
 * registering test-only recommender names that have no corresponding [ComponentRecommender]
 * class (so reflection cannot be used).
 *
 * Use [bindRecommenderDataByName] for test placeholder names such as `"TestRecommender"` or
 * `"FakeRecommender"`. For real recommender classes, prefer [bindRecommenderData] inherited from
 * [LayoutRecommendersModule].
 *
 * Typical usage in test modules:
 * ```kotlin
 * object MyTestRecommenderModule : LayoutRecommendersTestModule() {
 *     override fun configure() {
 *         bindRecommenderDataByName("TestRecommender", "FakeRecommender")
 *         bindRecommenderData(RealRecommender::class)  // for real classes
 *     }
 * }
 * ```
 *
 * For inline anonymous test modules that bind real recommender classes, extending
 * [LayoutRecommendersModule] directly (without this class) is sufficient.
 */
abstract class LayoutRecommendersTestModule : LayoutRecommendersModule() {

    /**
     * Registers test-only string [names] in the [RecommenderData] MapBinder without
     * requiring a real [ComponentRecommender] class. Defaults to [LayoutElementRecommenderData]
     * as the data class (appropriate for all [LayoutElementRecommender]-based test recommenders).
     *
     * @param names Arbitrary recommender name strings to register
     * @param dataClass [RecommenderData] class to associate with each name; defaults to
     *   [LayoutElementRecommenderData]
     */
    protected fun bindRecommenderDataByName(
        vararg names: String,
        dataClass: KClass<out RecommenderData> = LayoutElementRecommenderData::class,
    ) {
        val mapBinder = newMapBinder<String, KClass<@JvmSuppressWildcards RecommenderData>>()
            .apply { permitDuplicates() }
        for (name in names) {
            @Suppress("UNCHECKED_CAST")
            mapBinder.addBinding(name).toInstance(dataClass as KClass<RecommenderData>)
        }
    }
}
