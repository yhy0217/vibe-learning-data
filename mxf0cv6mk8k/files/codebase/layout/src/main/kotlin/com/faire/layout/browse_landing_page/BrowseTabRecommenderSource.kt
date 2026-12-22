package com.faire.layout.browse_landing_page

import com.faire.layout.browse_landing_page.global_layout_recommenders.BrowseTabC1C2ComponentsProducerRecommender
import com.faire.layout.browse_landing_page.global_layout_recommenders.BrowseTabFeaturedCategoryComponentsProducerRecommender
import com.faire.layout.browse_landing_page.retailer_layout_recommenders.BrowseTabTopGridProducerRecommender
import com.faire.layout_compiler.page_template.RecommenderSource

/**
 * Recommenders listed in render order: the top grid first, then the C1/C2 category grids
 * (re-ranked by retailer embedding in [BrowseTabC1C2ComponentsProducerRecommender] itself), then
 * any other revamp-side components. [RecommenderSource.Source] concatenates a source's
 * recommenders' output in the order they're declared here, so this ordering is what fixes the
 * section's top-level component order.
 */
object BrowseTabRecommenderSource : RecommenderSource() {
    val all = source {
        recommender<BrowseTabTopGridProducerRecommender>()
        recommender<BrowseTabC1C2ComponentsProducerRecommender>()
        recommender<BrowseTabFeaturedCategoryComponentsProducerRecommender>()
    }
}
