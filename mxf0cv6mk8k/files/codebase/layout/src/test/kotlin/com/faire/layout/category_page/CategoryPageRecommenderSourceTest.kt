package com.faire.layout.category_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout_compiler.ComponentRecommender
import com.faire.layout_compiler.GlobalComponentRecommender
import com.faire.layout_compiler.IdentifierBasedComponentRecommender
import com.faire.layout_compiler.RecommenderData
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class CategoryPageRecommenderSourceTest {
    @Test
    fun `dedupes a recommender that occupies multiple legacy template slots`() {
        val recommender = mockk<ComponentRecommender<*, *>>(relaxed = true)

        val source = CategoryPageRecommenderSource(
            recommenderClassNames = listOf("SomeRecommender", "SomeRecommender"),
            recommenderByClassName = mapOf("SomeRecommender" to recommender),
        )

        assertThat(source.all.recommenders).containsExactly(recommender::class)
    }

    @Test
    fun `skips names with no matching bound recommender`() {
        val recommender = mockk<ComponentRecommender<*, *>>(relaxed = true)

        val source = CategoryPageRecommenderSource(
            recommenderClassNames = listOf("UnboundRecommender", "SomeRecommender"),
            recommenderByClassName = mapOf("SomeRecommender" to recommender),
        )

        assertThat(source.all.recommenders).containsExactly(recommender::class)
    }

    @Test
    fun `preserves first-occurrence order across distinct recommenders`() {
        // Two different mocked interfaces, so mockk generates two distinct KClasses to tell apart
        // (mocking the same interface type twice yields instances that share one generated KClass).
        val first = mockk<GlobalComponentRecommender<RecommenderData, RecommenderData>>(relaxed = true)
        val second = mockk<IdentifierBasedComponentRecommender<RecommenderData, RecommenderData>>(relaxed = true)

        val source = CategoryPageRecommenderSource(
            recommenderClassNames = listOf("First", "Second", "First"),
            recommenderByClassName = mapOf("First" to first, "Second" to second),
        )

        assertThat(source.all.recommenders).containsExactly(first::class, second::class)
    }
}
