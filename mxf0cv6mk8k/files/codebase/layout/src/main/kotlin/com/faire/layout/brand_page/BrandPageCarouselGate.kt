package com.faire.layout.brand_page

import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import kotlin.reflect.KClass

private const val FIRST_PAGE_NUMBER = 1

/**
 * Decides whether a Brand Page carousel recommender should produce data or run render-only work on
 * the current compile.
 *
 * Control uses [TemplateOnly] (page-template membership only). The infinite-scroll feed supplies
 * [FeedPlan] after catalog search so pages without carousel insertions skip carousel retrieval.
 */
interface BrandPageCarouselGate {
    fun shouldProduceCarouselData(
        context: LayoutCompilerContext,
        recommenderClass: KClass<out ComponentRecommender<*, *>>,
    ): Boolean

    fun shouldRenderCarousel(
        context: LayoutCompilerContext,
        recommenderClass: KClass<out ComponentRecommender<*, *>>,
    ): Boolean

    fun <T : RecommenderData> produced(
        recommender: ComponentProducerRecommender<T>,
        context: LayoutCompilerContext,
        block: () -> T?,
    ): RecommenderData? = recommender.produced(context) {
        if (shouldProduceCarouselData(context, recommender::class)) block() else null
    }

    object TemplateOnly : BrandPageCarouselGate {
        override fun shouldProduceCarouselData(
            context: LayoutCompilerContext,
            recommenderClass: KClass<out ComponentRecommender<*, *>>,
        ): Boolean = isInPageTemplate(context, recommenderClass)

        override fun shouldRenderCarousel(
            context: LayoutCompilerContext,
            recommenderClass: KClass<out ComponentRecommender<*, *>>,
        ): Boolean = isInPageTemplate(context, recommenderClass)
    }

    data class FeedPlan(val plan: BrandPageFeedPagePlan) : BrandPageCarouselGate {
        override fun shouldProduceCarouselData(
            context: LayoutCompilerContext,
            recommenderClass: KClass<out ComponentRecommender<*, *>>,
        ): Boolean {
            if (!isInPageTemplate(context, recommenderClass)) return false
            return BrandPageFeedRecommenderSource.carouselSlots.indices.any {
                plan.appearsOnPage(context.pageNumber ?: FIRST_PAGE_NUMBER, it)
            }
        }

        override fun shouldRenderCarousel(
            context: LayoutCompilerContext,
            recommenderClass: KClass<out ComponentRecommender<*, *>>,
        ): Boolean {
            if (!isInPageTemplate(context, recommenderClass)) return false
            return (0..BrandPageFeedRecommenderSource.slotIndex(recommenderClass)).any {
                plan.appearsOnPage(context.pageNumber ?: FIRST_PAGE_NUMBER, it)
            }
        }
    }
}

private fun isInPageTemplate(
    context: LayoutCompilerContext,
    recommenderClass: KClass<out ComponentRecommender<*, *>>,
): Boolean {
    val templateClassNames = context.layoutCompiler?.getPageTemplate(context)
        ?.orderedRecommenderClassNames(context.recommenderByClassName)
    return templateClassNames == null || recommenderClass.simpleName in templateClassNames
}
