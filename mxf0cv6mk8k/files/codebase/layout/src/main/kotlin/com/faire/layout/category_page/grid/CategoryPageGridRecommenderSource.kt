package com.faire.layout.category_page.grid

import com.faire.layout_compiler.page_template.RecommenderSource

internal sealed class CategoryPageGridRecommenderSource : RecommenderSource() {
    abstract val grid: Source
    abstract val emptyGrid: Source
}

internal object CatNavProductGridRecommenderSource : CategoryPageGridRecommenderSource() {
    override val grid = source { recommender<CategoryPageProductGridProducerRecommender>() }
    override val emptyGrid = source { recommender<CategoryPageEmptyGridProducerRecommender>() }
}

internal object CatNavBrandGridRecommenderSource : CategoryPageGridRecommenderSource() {
    override val grid = source { recommender<CategoryPageBrandGridProducerRecommender>() }
    override val emptyGrid = source { recommender<CategoryPageEmptyGridProducerRecommender>() }
}
