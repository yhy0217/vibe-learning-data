package com.faire.layout_compiler

/**
 * Recommends components for a given display page based on an identifier.
 */
interface IdentifierBasedComponentRecommender<
    DATA : RecommenderData,
    UPDATED : RecommenderData,
    > : ComponentRecommender<DATA, UPDATED>
