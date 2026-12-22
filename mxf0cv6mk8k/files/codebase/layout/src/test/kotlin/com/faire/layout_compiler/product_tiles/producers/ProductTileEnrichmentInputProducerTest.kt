package com.faire.layout_compiler.product_tiles.producers

import com.faire.badges.policy.BadgePolicy
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.BrandForEnrichment
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.container.ContainerConfiguration
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.policy.ProductTilePolicy
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LayoutElementRecommender
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderDataWithBrandTiles
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.WithTileRecoveryKeys
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductTileEnrichmentInputProducerTest {
    private val producer = ProductTileEnrichmentInputProducer()

    @Test
    fun `builds one enrichment input per product recommender in page order with its own configuration`() {
        val compactPolicy = ProductTilePolicy(badges = BadgePolicy.NONE)
        val context = context(
            recommenders = mapOf(
                "CarouselRecommender" to recommender(
                    RecommenderConfig(minTileOverride = 4, maxTileOverride = 12, productTilePolicy = compactPolicy),
                    productArea = ProductArea.SEO,
                ),
                "GridRecommender" to recommender(RecommenderConfig(maxTileOverride = 20)),
            ),
        )

        val result = producer.produces(
            adjustedRecommenderData = listOf(
                productData("CarouselRecommender", productForEnrichment("p_1", "imp_1"), productForEnrichment("p_2", "imp_2")),
                productData("GridRecommender", productForEnrichment("p_3", "imp_3")),
            ),
            context = context,
        )

        assertThat(result).containsExactly(
            ProductContainerEnrichmentInput(
                containerKey = ContainerKey("CarouselRecommender"),
                configuration = ContainerConfiguration(
                    productTilePolicy = compactPolicy,
                    minTilesToShow = 4,
                    maxTilesToShow = 12,
                ),
                productArea = ProductArea.SEO,
                products = listOf(productForEnrichment("p_1", "imp_1"), productForEnrichment("p_2", "imp_2")),
            ),
            ProductContainerEnrichmentInput(
                containerKey = ContainerKey("GridRecommender"),
                configuration = ContainerConfiguration(
                    productTilePolicy = ProductTilePolicy(),
                    minTilesToShow = null,
                    maxTilesToShow = 20,
                ),
                productArea = ProductArea.PRODUCT_TILE,
                products = listOf(productForEnrichment("p_3", "imp_3")),
            ),
        )
    }

    @Test
    fun `skips non-product recommenders and product recommenders without products`() {
        val context = context(recommenders = mapOf())

        val result = producer.produces(
            adjustedRecommenderData = listOf(
                BrandData(recommenderClassName = "BrandRecommender"),
                productData("EmptyRecommender"),
                productData("ProductRecommender", productForEnrichment("p_1", "imp_2")),
            ),
            context = context,
        )

        assertThat(result.map { it.containerKey }).containsExactly(ContainerKey("ProductRecommender"))
    }

    @Test
    fun `returns no enrichment inputs when there is no recommender data`() {
        val result = producer.produces(adjustedRecommenderData = listOf(), context = context(recommenders = mapOf()))

        assertThat(result).isEmpty()
    }

    @Test
    fun `keeps a product shown in several containers in each container with that container's impression ID`() {
        val context = context(recommenders = mapOf())

        val result = producer.produces(
            adjustedRecommenderData = listOf(
                productData("FirstRecommender", productForEnrichment("p_shared", "imp_first"), productForEnrichment("p_1", "imp_1")),
                productData("SecondRecommender", productForEnrichment("p_2", "imp_2"), productForEnrichment("p_shared", "imp_second")),
            ),
            context = context,
        )

        assertThat(result.associate { it.containerKey to it.products }).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                ContainerKey("FirstRecommender") to listOf(
                    productForEnrichment("p_shared", "imp_first"),
                    productForEnrichment("p_1", "imp_1"),
                ),
                ContainerKey("SecondRecommender") to listOf(
                    productForEnrichment("p_2", "imp_2"),
                    productForEnrichment("p_shared", "imp_second"),
                ),
            ),
        )
    }

    @Test
    fun `uses the default configuration when the recommender is not registered`() {
        val result = producer.produces(
            adjustedRecommenderData = listOf(productData("UnregisteredRecommender", productForEnrichment("p_1", "imp_1"))),
            context = context(recommenders = mapOf()),
        )

        assertThat(result.single().configuration).isEqualTo(
            ContainerConfiguration(productTilePolicy = ProductTilePolicy(), minTilesToShow = null, maxTilesToShow = null),
        )
    }

    @Test
    fun `uses the product tile area when the recommender is not registered`() {
        val result = producer.produces(
            adjustedRecommenderData = listOf(productData("UnregisteredRecommender", productForEnrichment("p_1", "imp_1"))),
            context = context(recommenders = mapOf()),
        )

        assertThat(result.single().productArea).isEqualTo(ProductArea.PRODUCT_TILE)
    }

    @Test
    fun `skips product data without a recommender class name`() {
        val result = producer.produces(
            adjustedRecommenderData = listOf(
                productData(null, productForEnrichment("p_1", "imp_1")),
                productData(" ", productForEnrichment("p_2", "imp_2")),
            ),
            context = context(recommenders = mapOf()),
        )

        assertThat(result).isEmpty()
    }

    private fun context(recommenders: Map<String?, LayoutElementRecommender>): LayoutCompilerContext {
        val context = mockk<LayoutCompilerContext>()
        every { context.getEffectiveRecoveryKeys(any<WithTileRecoveryKeys<*>>()) } answers {
            firstArg<WithTileRecoveryKeys<*>>().recoveryKeys
        }
        every { context.recommenderByClassName } returns recommenders
        return context
    }

    private fun recommender(
        config: RecommenderConfig,
        productArea: ProductArea = ProductArea.PRODUCT_TILE,
    ): LayoutElementRecommender {
        val recommender = mockk<LayoutElementRecommender>()
        every { recommender.config } returns config
        every { recommender.getRecommenderProductArea() } returns productArea
        every { recommender.getMinTileOverride() } returns config.minTileOverride
        every { recommender.getMaxTileOverride() } returns config.maxTileOverride
        return recommender
    }

    private fun productData(
        recommenderClassName: String?,
        vararg products: ProductForEnrichment,
    ): ProductData = ProductData(
        recommenderClassName = recommenderClassName,
        recoveryKeys = products.toList(),
    )

    private fun productForEnrichment(token: String, impressionId: String): ProductForEnrichment = ProductForEnrichment(
        token = token.toToken(),
        promotedBy = listOf(),
        isPromoted = null,
        impressionId = impressionId,
    )

    private data class ProductData(
        override val recommenderClassName: String?,
        override val recoveryKeys: List<ProductForEnrichment>,
        override val identifier: String? = null,
        override val onClickEventName: String? = null,
        override val type: ComponentType? = ComponentType.LEAN_PRODUCT_WITH_BRAND_TILE_CAROUSEL,
        override val showVerticalImagery: Boolean? = null,
    ) : RecommenderDataWithProductTiles

    private data class BrandData(
        override val recommenderClassName: String?,
        override val recoveryKeys: List<BrandForEnrichment> = listOf(BrandForEnrichment(token = "b_1".toToken())),
        override val identifier: String? = null,
        override val onClickEventName: String? = null,
        override val type: ComponentType? = ComponentType.SMALL_MAKER_TILE_CAROUSEL,
    ) : RecommenderDataWithBrandTiles
}
