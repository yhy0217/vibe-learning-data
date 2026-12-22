package com.faire.layout_compiler.producers
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout_compiler.LayoutElementRecommender
import com.faire.layout_compiler.LayoutElementRecommenderData
import com.faire.layout_compiler.LayoutElementRecommenderDataWithProductTiles
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.TestLayoutElementEnricherModule
import com.faire.layout_compiler.toLayoutElementRecommenderData
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.RpcProduct
import com.faire.settings.DefaultSettingsModule
import com.faire.test.FaireTestRule
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class UpdatedRecommenderDataProducerComponentTest {

    @get:Rule
    val rule = FaireTestRule.Builder()
        .extraModules(
            TestLayoutElementEnricherModule,
            DefaultSettingsModule(),
        )
        .build()

    @Inject
    private lateinit var producer: UpdatedRecommenderDataProducer

    private val context = UnimplementedLayoutCompilerContext()

    @Test
    fun `updates recommender data with LayoutElementRecommenderDataInterface`() {
        // Given: LayoutElementRecommenderData with a recommender that modifies the layout element
        val originalElement = LayoutElement(
            recommenderClassName = "TestRecommender",
            tokens = listOf("p_token1", "p_token2", "p_token3"),
        )
        val recommenderData = originalElement.toLayoutElementRecommenderData()

        val mockRecommender = mockk<LayoutElementRecommender>(relaxed = true)
        val updatedElement = originalElement.copy(tokens = listOf("p_token1", "p_token2"))
        every { mockRecommender.update(any(), any()) } returns updatedElement.toLayoutElementRecommenderData()
        mockkObject(context) {
            every { context.recommenderByClassName } returns mapOf("TestRecommender" to mockRecommender)

            // When: producer processes the data
            val result = producer.produces(context, listOf(recommenderData))

            // Then: the layout element should be updated
            assertThat(result).hasSize(1)
            val resultData = result.first() as RecommenderDataWithProductTiles
            assertThat(context.getEffectiveRecoveryKeys(resultData).map { it.token.id }).containsExactly("p_token1", "p_token2")
        }
    }

    @Test
    fun `filters out null results when recommender returns null`() {
        // Given: LayoutElementRecommenderData with a recommender that filters out the element
        val originalElement = LayoutElement(
            recommenderClassName = "TestRecommender",
            tokens = listOf("p_token1"),
        )
        val recommenderData = LayoutElementRecommenderData(
            layoutElement = originalElement,
            layoutElementIdentifier = "test-id",
            layoutElementRecommenderClassName = "TestRecommender",
        )

        val mockRecommender = mockk<LayoutElementRecommender>()
        every { mockRecommender.getRecommenderClassName() } returns "TestRecommender"
        every { mockRecommender.update(any(), any()) } returns null

        mockkObject(context) {
            every { context.recommenderByClassName } returns mapOf("TestRecommender" to mockRecommender)

            // When: producer processes the data
            val result = producer.produces(context, listOf(recommenderData))

            // Then: the element should be filtered out
            assertThat(result).isEmpty()
        }
    }

    @Test
    fun `applies size limit to LayoutElementRecommenderDataInterface tokens`() {
        // Given: LayoutElementRecommenderData with more tokens than the limit
        val limit = 2

        val originalElement = LayoutElement(
            recommenderClassName = "TestRecommender",
            tokens = listOf("p_token1", "p_token2", "p_token3", "p_token4"),
        )
        val recommenderData = originalElement.toLayoutElementRecommenderData()

        mockkObject(context) {
            every { context.defaultContainerTileLimit } returns limit

            // When: producer processes the data
            val result = producer.produces(context, listOf(recommenderData))

            // Then: tokens should be limited to the specified size
            assertThat(result).hasSize(1)
            val resultData = result.first() as RecommenderDataWithProductTiles
            assertThat(context.getEffectiveRecoveryKeys(resultData)).hasSize(limit)
            assertThat(context.getEffectiveRecoveryKeys(resultData).map { it.token.id }).containsExactly("p_token1", "p_token2")
        }
    }

    @Test
    fun `applies size limit to RecommenderDataWithProductTiles recoveryKeys`() {
        // Given: RecommenderDataWithProductTiles with more recovery keys than the limit
        val limit = 2

        val rpcProducts = listOf(
            RpcProduct(token = "p_token1"),
            RpcProduct(token = "p_token2"),
            RpcProduct(token = "p_token3"),
            RpcProduct(token = "p_token4"),
        )
        val originalElement = LayoutElement(
            recommenderClassName = "TestRecommender",
            rpcProducts = rpcProducts,
        )
        val recommenderData = originalElement.toLayoutElementRecommenderData()
        mockkObject(context) {
            every { context.defaultContainerTileLimit } returns limit

            // When: producer processes the data
            val result = producer.produces(context, listOf(recommenderData))

            // Then: recovery keys should be limited to the specified size
            assertThat(result).hasSize(1)
            val resultData = result.first() as LayoutElementRecommenderDataWithProductTiles
            assertThat(context.getEffectiveRecoveryKeys(resultData)).hasSize(limit)
            assertThat(context.getEffectiveRecoveryKeys(resultData).map { it.token.id }).containsExactly("p_token1", "p_token2")
        }
    }

    @Test
    fun `skips size limit when recommender has maxTileOverride so overfetch survives until eligibility filtering`() {
        val carouselLimit = 2
        val maxTileOverride = 12

        val originalElement = LayoutElement(
            recommenderClassName = "TestRecommender",
            tokens = listOf("p_token1", "p_token2", "p_token3", "p_token4"),
        )
        val recommenderData = originalElement.toLayoutElementRecommenderData()

        val mockRecommender = mockk<LayoutElementRecommender>(relaxed = true)
        every { mockRecommender.getRecommenderClassName() } returns "TestRecommender"
        every { mockRecommender.getMaxTileOverride() } returns maxTileOverride
        every { mockRecommender.update(any(), any()) } answers { secondArg() }

        mockkObject(context) {
            every { context.defaultContainerTileLimit } returns carouselLimit
            every { context.recommenderByClassName } returns mapOf("TestRecommender" to mockRecommender)

            val result = producer.produces(context, listOf(recommenderData))

            assertThat(result).hasSize(1)
            val resultData = result.first() as LayoutElementRecommenderDataWithProductTiles
            assertThat(context.getEffectiveRecoveryKeys(resultData).map { it.token.id })
                .containsExactly("p_token1", "p_token2", "p_token3", "p_token4")
        }
    }
}
