package com.faire.layout.category_page

import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealCategoryPageLayoutGenerator @Inject internal constructor(
    private val categoryPageLayoutCompiler: CategoryPageLayoutCompiler,
) : CategoryPageLayoutGenerator {

    override fun generateLayoutElements(
        identifier: String,
        recommenderClassesToRefresh: Set<String>?,
        isAsyncGeneration: Boolean,
    ) {
        val recommendersToRefresh = if (recommenderClassesToRefresh.isNullOrEmpty()) {
            null
        } else {
            categoryPageLayoutCompiler.getComponentRecommenders(identifierBased = true, global = true)
                .filter { it.getRecommenderClassName() in recommenderClassesToRefresh }
        }
        categoryPageLayoutCompiler.generateElements(
            identifier = identifier,
            recommendersToRefresh = recommendersToRefresh,
            isAsyncGeneration = isAsyncGeneration,
        )
    }
}
