package com.faire.layout_compiler

import com.faire.core.logging.getProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.Component
import com.faire.scope.LegacyRenderingConfig
import com.google.inject.TypeLiteral
import com.squareup.moshi.Types
import java.lang.reflect.ParameterizedType
import java.lang.reflect.TypeVariable
import java.util.concurrent.ConcurrentHashMap
import kotlin.reflect.KClass

/**
 * Cache for resolved DATA type classes. Keyed by the recommender's concrete class.
 * This cache never needs invalidation since type information only changes with a deploy.
 */
private val recommenderDataClassCache = ConcurrentHashMap<Class<*>, KClass<*>>()

/**
 * Base interface for all recommenders that generate layout components.
 *
 * @param DATA The type of data generated offline
 * @param UPDATED The type of data after online update
 */
interface ComponentRecommender<
    DATA : RecommenderData,
    UPDATED : RecommenderData,
    > {
    open val config: RecommenderConfig
        get() = RecommenderConfig.DEFAULT

    /**
     * Called offline - collects the set of necessary data into
     * a serializable data class [DATA], which will be saved to Dynamo by the pipeline.
     *
     * Offline recommenders ([IdentifierBasedComponentRecommender], [GlobalComponentRecommender])
     * must implement this. Recommenders built on [ComponentProducerRecommender] seal this to a
     * fixed `null` default — they never participate in offline generation.
     */
    fun generate(context: LayoutCalculatorContext, identifier: String): List<DATA>?

    /**
     * Called online to update elements.
     * Return null if the element should be filtered out.
     * Updates the data with any additional information that will be needed for rendering.
     * This is the final step where data fetch is allowed.
     */
    fun update(context: LayoutCompilerContext, data: DATA): UPDATED?

    /**
     * Final step - convert the data into a list of [Component] objects.
     * Data fetch is **not** allowed in this step.
     *
     * The [batch] provides typed tile recovery through [BatchContext].
     * Data classes implement [RecommenderDataWithProductTiles], [RecommenderDataWithBrandTiles], etc.
     * to declare which tiles they need. Each interface provides a `recoverX(batch)` method that
     * retrieves only the tiles declared by that interface, providing compile-time type safety.
     *
     * Pass [TileBatch.EMPTY] if enrichment should be skipped.
     */
    fun convert(context: LayoutCompilerContext, data: UPDATED, batch: TileBatch): List<Component>

    /**
     * Called after all recommenders have produced and updated their data.
     * Allows each recommender to adjust its own output based on the full list of data
     * that will be shown on the page — for example to perform cross-recommender deduplication
     * or type conversions that require knowledge of sibling components.
     *
     * [allRecommenderData] is the complete list of recommender data **before** any
     * [finalAdjustment] calls on this request, so each recommender always sees the original
     * post-[update] snapshot regardless of call order.
     *
     * **Usage guidelines:**
     * - Only override this for lightweight, in-memory adjustments such as cross-recommender
     *   deduplication. Any logic that does not require knowledge of sibling recommender data
     *   should be placed in [update] instead.
     * - Do **not** perform data fetches or expensive computations here.
     * - This method is **not parallelized** — all calls run sequentially on the request thread.
     *
     * Return null to remove this recommender's output from the page entirely.
     * The default implementation returns [ownData] unchanged (noop).
     */
    fun finalAdjustment(
        context: LayoutCompilerContext,
        ownData: UPDATED,
        allRecommenderData: List<RecommenderData>,
    ): UPDATED? = ownData

    /**
     * Override to provide a custom class name for the recommender.
     */
    fun recommenderClassNameOverride(): String? {
        return config.recommenderClassNameOverride
    }

    /**
     * Used for associating a generated recommenderData with the recommender class.
     */
    fun getRecommenderClassName(): String {
        return recommenderClassNameOverride() ?: this::class.simpleName!!
    }

    /**
     * The [ProductArea] declared by this recommender class's `@TagProductArea`, used to route
     * isolated-failure alerts to the owning team. Falls back to [DEFAULT_PRODUCT_AREA] when the
     * class is untagged.
     */
    fun getRecommenderProductArea(): ProductArea {
        return this::class.java.getProductArea()?.area ?: DEFAULT_PRODUCT_AREA
    }

    /**
     * Provides the KClass of the DATA type for this recommender.
     * By default, uses reflection to determine the DATA type from the generic class hierarchy.
     * Results are cached per-class since type information only changes with a deploy.
     *
     * Subclasses may override this when the reflection-based default doesn't work correctly
     * (e.g., when the DATA parameter is an interface rather than a concrete class).
     *
     * This enables automatic type registration and safe deserialization.
     */
    @Suppress("UNCHECKED_CAST")
    fun getRecommenderDataClass(): KClass<out DATA> {
        return recommenderDataClassCache.computeIfAbsent(this::class.java) { clazz ->
            resolveDataClass(clazz)
        } as KClass<out DATA>
    }

    fun getMinTileOverride(): Int? {
        require(
            config.minTileOverride == null || config.maxTileOverride == null
                || config.minTileOverride!! <= config.maxTileOverride!!,
        ) {
            "minTileOverride must be less than or equal to maxTileOverride"
        }
        return config.minTileOverride
    }

    fun filterContent(): Boolean {
        return config.filterContent
    }

    fun getMaxTileOverride(): Int? {
        require(
            config.minTileOverride == null || config.maxTileOverride == null
                || config.minTileOverride!! <= config.maxTileOverride!!,
        ) {
            "minTileOverride must be less than or equal to maxTileOverride"
        }
        return config.maxTileOverride
    }

    fun shuffleTokens(): Boolean {
        return config.shuffleTokens
    }

    fun populateTokenBasedLayoutData(): Boolean {
        return config.populateTokenBasedLayoutData
    }

    fun badgeRenderingConfig(context: LayoutCompilerContext): LegacyRenderingConfig {
        return config.badgeRenderingConfigOverride ?: context.badgeRenderingConfig
    }

    fun includeSalesPausedProducts(): Boolean {
        return config.includeSalesPausedProducts
    }

    companion object {
        internal val DEFAULT_PRODUCT_AREA: ProductArea = ProductArea.RETAILER_LAYOUT_ELEMENTS

        /**
         * Resolves the [RecommenderData] subclass used as the DATA type parameter for a
         * [ComponentRecommender] class. Safe to call at Guice module configuration time
         * (before instances exist).
         *
         * For [LayoutElementRecommender] subclasses the generic DATA parameter is the
         * [LayoutElementRecommenderDataInterface] interface, but the actual deserialization
         * class is the concrete [LayoutElementRecommenderData] — this is automatically
         * resolved here to match what [getRecommenderDataClass] returns at runtime.
         */
        @Suppress("UNCHECKED_CAST")
        fun getDataClassFor(
            recommenderClass: KClass<out ComponentRecommender<*, *>>,
        ): KClass<out RecommenderData> =
            recommenderDataClassCache.computeIfAbsent(recommenderClass.java) { clazz ->
                val dataClass = resolveDataClass(clazz)
                // LayoutElementRecommender and subclasses override getRecommenderDataClass() to
                // return the concrete LayoutElementRecommenderData instead of the interface.
                // Mirror that here so MapBinder entries match the instance method results.
                if (dataClass == LayoutElementRecommenderDataInterface::class) {
                    LayoutElementRecommenderData::class
                } else {
                    dataClass
                }
            } as KClass<out RecommenderData>
    }
}

/**
 * Resolves the DATA type class for a ComponentRecommender implementation via reflection.
 * This is extracted as a top-level function to work with computeIfAbsent.
 */
private fun resolveDataClass(clazz: Class<*>): KClass<*> {
    fun fail(reason: String): Nothing {
        throw IllegalStateException(
            "Could not determine DATA type for ${clazz.simpleName}: $reason. " +
                "Please override getRecommenderDataClass() to provide the concrete DATA class.",
        )
    }

    val thisType = TypeLiteral.get(clazz)
    val recommenderType = thisType.getSupertype(ComponentRecommender::class.java).type as? ParameterizedType
        ?: fail("not a ParameterizedType")
    val dataTypeArg = recommenderType.actualTypeArguments[0]
    if (dataTypeArg is TypeVariable<*>) {
        fail("generic type parameters cannot be resolved at runtime")
    }
    return Types.getRawType(dataTypeArg).kotlin
}
