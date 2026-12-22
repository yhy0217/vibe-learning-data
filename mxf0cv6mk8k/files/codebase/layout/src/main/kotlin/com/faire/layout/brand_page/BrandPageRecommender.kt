package com.faire.layout.brand_page

/**
 * Common type for all brand-page recommenders that occupy a carousel slot in the page template.
 *
 * Both legacy [BrandPageLayoutElementRecommender] subclasses and newer component-based
 * recommenders implement this interface so they can be bound in a single ordered set, keeping
 * each migrating recommender co-located with its legacy counterpart at the module binding site
 * (see [BrandPageRecommendersModule]).
 */
fun interface BrandPageRecommender {
    fun getRecommenderClassName(): String
}
