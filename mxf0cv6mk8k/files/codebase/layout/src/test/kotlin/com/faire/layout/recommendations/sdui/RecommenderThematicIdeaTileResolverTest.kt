package com.faire.layout.recommendations.sdui

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.THEMATIC_IDEA
import com.faire.common.UrlFactoryTestFixture.createUrlFactoryBuilderProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.BatchContext
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.proto.data.Image
import com.faire.retailers.thematic_ideas.ThematicIdeaData
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val BASE_URL = "https://www.faire.com"

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class RecommenderThematicIdeaTileResolverTest {
    private val navigationResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val resolver = RecommenderThematicIdeaTileResolver(
        urlFactoryBuilderProvider = createUrlFactoryBuilderProvider(
            baseUrl = BASE_URL.toHttpUrl(),
            settings = mockk(relaxed = true),
        ),
        navigationResolver = navigationResolver,
    )

    private val retailerToken = Token.generate<RETAILER>()

    @Test
    fun `returns empty list when no ideas are given`() {
        assertThat(resolver.resolveThematicIdeaTiles(listOf(), listOf(), mockk<BatchContext>())).isEmpty()
    }

    @Test
    fun `drops an idea with no resolvable product images`() {
        val idea = idea(rank = 1, productCount = 2)
        val batch = mockk<BatchContext> {
            every { recoverProductTiles(any()) } returns mapOf()
        }

        assertThat(resolver.resolveThematicIdeaTiles(listOf(idea), products(idea), batch)).isEmpty()
    }

    @Test
    fun `builds one tile per idea from up to 3 product images, linking to the ideas page`() {
        val idea = idea(rank = 1, productCount = 5)
        val batch = batchRecoveringImagesFor(idea)
        // Relays the real HttpUrl's path back as the link, so the assertion below can verify
        // getThematicIdeaPageUrl's real output without needing MockK's verification/capture APIs.
        every { navigationResolver.resolveLink(any()) } answers { firstArg<HttpUrl>().encodedPath }

        val tile = resolver.resolveThematicIdeaTiles(listOf(idea), products(idea), batch).single()

        assertThat(tile.loggingData?.instanceIdentifier).isEqualTo(idea.token.id)
        assertThat(tile.loggingData?.tilePosition).isEqualTo(0)
        assertThat(tile.multiImageTile?.title).isEqualTo(idea.name)
        assertThat(tile.multiImageTile?.subtitle).isEqualTo(idea.description)
        // Only the first 3 of the idea's 5 product tokens contribute images.
        assertThat(tile.multiImageTile?.images).hasSize(3)
        // The real getThematicIdeaPageUrl links to /ideas/{token}.
        assertThat(tile.onClick.single().navigate?.link).isEqualTo("/ideas/${idea.token.id}")
    }

    @Test
    fun `backfills images from later products when a leading product has no recoverable tile`() {
        val idea = idea(rank = 1, productCount = 5)
        val unavailableProduct = products(idea)[1]
        val batch = mockk<BatchContext> {
            every { recoverProductTiles(any()) } answers {
                firstArg<List<ProductForEnrichment>>()
                    .filterNot { it == unavailableProduct }
                    .associateWith { enrichedTileFor(it) }
            }
        }

        val tile = resolver.resolveThematicIdeaTiles(listOf(idea), products(idea), batch).single()

        assertThat(tile.multiImageTile?.images?.map { it.url }).containsExactly(
            imageUrlFor(idea.productTokens[0]),
            imageUrlFor(idea.productTokens[2]),
            imageUrlFor(idea.productTokens[3]),
        )
    }

    @Test
    fun `numbers tile positions without gaps when an idea is dropped`() {
        val droppedIdea = idea(rank = 1, productCount = 1)
        val keptIdea = idea(rank = 2, productCount = 1)
        val batch = mockk<BatchContext> {
            every { recoverProductTiles(any()) } answers {
                val keys = firstArg<List<ProductForEnrichment>>()
                keys.filter { it in products(keptIdea) }.associateWith { enrichedTileFor(it) }
            }
        }

        val tiles = resolver.resolveThematicIdeaTiles(
            listOf(droppedIdea, keptIdea),
            products(droppedIdea) + products(keptIdea),
            batch,
        )

        assertThat(tiles).hasSize(1)
        assertThat(tiles.single().loggingData?.tilePosition).isEqualTo(0)
    }

    private fun products(idea: ThematicIdeaData): List<ProductForEnrichment> =
        idea.productTokens
            .take(ThematicIdeaConstants.IMAGE_CANDIDATES_PER_TILE)
            .map { ProductForEnrichment(token = it) }

    private fun imageUrlFor(productToken: Token<PRODUCT>): String = "https://example.com/$productToken.jpg"

    private fun enrichedTileFor(product: ProductForEnrichment): EnrichedProductTile = EnrichedProductTile(
        productTile = ProductTileData(
            product = ProductTileData.Product(token = product.token.id),
            bestImage = ProductTileData.Image(url = imageUrlFor(product.token)),
        ),
        brand = null,
        quickAddProductTile = null,
    )

    private fun batchRecoveringImagesFor(idea: ThematicIdeaData): BatchContext {
        val products = products(idea)
        return mockk {
            every { recoverProductTiles(products) } returns products.associateWith { enrichedTileFor(it) }
        }
    }

    private fun idea(rank: Int, productCount: Int = 3): ThematicIdeaData = ThematicIdeaData(
        token = Token.generate<THEMATIC_IDEA>(),
        retailerToken = retailerToken,
        name = "Cozy Autumn Picks",
        description = "Warm up your shelves",
        productTokens = List(productCount) { Token.generate<PRODUCT>() },
        rank = rank,
    )
}
