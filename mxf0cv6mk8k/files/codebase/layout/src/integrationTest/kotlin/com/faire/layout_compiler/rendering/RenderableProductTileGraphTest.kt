package com.faire.layout_compiler.rendering

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.product_tiles.container.ContainerConfiguration
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.policy.MediaAspectRatio
import com.faire.layout.product_tiles.policy.MediaPolicy
import com.faire.layout.product_tiles.policy.ProductTilePolicy
import com.faire.layout.product_tiles.policy.applyDiscoverOverlay
import com.faire.layout.product_tiles.policy.applyHeaderOverlay
import com.faire.layout.product_tiles.policy.applyPortraitMedia
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.product_tiles.presentation.BrandLocation
import com.faire.layout.product_tiles.presentation.ProductTileBrandData
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.RetrievalAndRankingDebugInfoPerProduct
import com.faire.proto.data.RetrievalSourceInfo
import com.faire.proto.data.RetrievalSourcesInfoPerProduct
import com.faire.proto.tiles.presentation.RenderableProductTileLayout
import com.faire.proto.tiles.presentation.RenderableProductTileMediaSection
import jakarta.inject.Inject
import misk.inject.ReusableTestModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val UNDER_LIMIT_KEY = ContainerKey("UnderLimitContainer")
private val OVER_LIMIT_KEY = ContainerKey("OverLimitContainer")
private val PORTRAIT_KEY = ContainerKey("PortraitContainer")
private val DEFAULT_KEY = ContainerKey("DefaultContainer")
private const val BRAND_TOKEN = "b_sideline"
private val PORTRAIT = RenderableProductTileMediaSection.MediaAspectRatio.PORTRAIT
private val SQUARE = RenderableProductTileMediaSection.MediaAspectRatio.SQUARE
private const val SHARED_PRODUCT_TOKEN = "shared_product"
private const val IMPRESSION_ID = "imp_debug"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class RenderableProductTileGraphTest {
    @MiskTestModule
    private val module = TestModule()

    private class TestModule : ReusableTestModule() {
        override fun configure() {
            install(TestLayoutAppModule())
        }
    }

    @Inject
    private lateinit var renderableProductTileGraph: RenderableProductTileGraph

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Test
    fun `produce - renders the tiles of each container and truncates to maxTilesToShow`() {
        val result = produce(
            listOf(
                container(UNDER_LIMIT_KEY, tileCount = 3, maxTilesToShow = 4),
                container(OVER_LIMIT_KEY, tileCount = 4, maxTilesToShow = 2),
            ).associateBy { it.containerKey },
        )

        assertThat(result).containsOnlyKeys(UNDER_LIMIT_KEY, OVER_LIMIT_KEY)
        assertThat(result.getValue(UNDER_LIMIT_KEY).map { it.tile.metadata?.productToken })
            .containsExactly("UnderLimitContainer_1", "UnderLimitContainer_2", "UnderLimitContainer_3")
        assertThat(result.getValue(OVER_LIMIT_KEY).map { it.tile.metadata?.productToken })
            .containsExactly("OverLimitContainer_1", "OverLimitContainer_2")
        assertThat(result.values.flatten().map { it.tile.layout?.contentLayout })
            .containsOnly(RenderableProductTileLayout.ContentLayout.VERTICAL)
    }

    @Test
    fun `produce - lines each tile's sections up with its own product after skipping unrenderable tiles`() {
        val container = ProductTileContainerData(
            containerKey = UNDER_LIMIT_KEY,
            configuration = ContainerConfiguration(productTilePolicy = ProductTilePolicy()),
            productArea = ProductArea.PRODUCT_TILE,
            tiles = listOf(
                ProductTileData(product = ProductTileData.Product(token = null, isPromoted = true)),
                ProductTileData(
                    product = ProductTileData.Product(token = "promoted", impressionId = "imp_promoted", isPromoted = true),
                    bestImage = ProductTileData.Image(url = "https://cdn.faire.com/images/promoted.jpg"),
                ),
                ProductTileData(product = ProductTileData.Product(token = "organic", impressionId = "imp_organic", isPromoted = false)),
            ),
        )

        val renderedTiles = produce(mapOf(UNDER_LIMIT_KEY to container))
            .getValue(UNDER_LIMIT_KEY)
            .map { it.tile }

        assertThat(renderedTiles.map { it.metadata?.productToken }).containsExactly("promoted", "organic")
        assertThat(renderedTiles.map { it.adDisclaimer != null }).containsExactly(true, false)
        assertThat(renderedTiles.map { it.media != null }).containsExactly(true, false)
    }

    @Test
    fun `produce - renders each container's debug info for the same impression id`() {
        val product = ProductTileData.Product(token = Token.generate<PRODUCT>().id, impressionId = IMPRESSION_ID)
        val firstContainer = ProductTileContainerData(
            containerKey = UNDER_LIMIT_KEY,
            configuration = ContainerConfiguration(productTilePolicy = ProductTilePolicy()),
            productArea = ProductArea.PRODUCT_TILE,
            tiles = listOf(ProductTileData(product = product)),
        )
        val secondContainer = firstContainer.copy(containerKey = OVER_LIMIT_KEY)
        val firstDebugInfo = debugInfo(UNDER_LIMIT_KEY.value)
        val secondDebugInfo = debugInfo(OVER_LIMIT_KEY.value)

        val result = produce(
            containers = mapOf(UNDER_LIMIT_KEY to firstContainer, OVER_LIMIT_KEY to secondContainer),
            retrievalAndRankingDebugInfo = mapOf(
                UNDER_LIMIT_KEY to mapOf(IMPRESSION_ID to firstDebugInfo),
                OVER_LIMIT_KEY to mapOf(IMPRESSION_ID to secondDebugInfo),
            ),
        )

        assertThat(result.getValue(UNDER_LIMIT_KEY).single().tile.metadata!!.debug?.retrievalAndRanking)
            .isEqualTo(firstDebugInfo)
        assertThat(result.getValue(OVER_LIMIT_KEY).single().tile.metadata!!.debug?.retrievalAndRanking)
            .isEqualTo(secondDebugInfo)
    }

    @Test
    fun `produce - takes each container's media aspect ratio from its policy`() {
        val result = produce(
            listOf(
                squareTilesContainer(PORTRAIT_KEY, MediaAspectRatio.PORTRAIT),
                squareTilesContainer(DEFAULT_KEY, MediaAspectRatio.DEFAULT),
            ).associateBy { it.containerKey },
        )

        assertThat(result.getValue(PORTRAIT_KEY).map { it.tile.media?.aspectRatio }).containsExactly(PORTRAIT, PORTRAIT)
        assertThat(result.getValue(DEFAULT_KEY).map { it.tile.media?.aspectRatio }).containsExactly(SQUARE, SQUARE)
    }

    @Test
    fun `produce - renders each tile's brand info from the brands passed in`() {
        val brand = ProductTileBrandData(
            token = BRAND_TOKEN.toToken(),
            name = "Sideline",
            location = BrandLocation(city = null, state = null, country = null),
        )
        val container = ProductTileContainerData(
            containerKey = DEFAULT_KEY,
            configuration = ContainerConfiguration(productTilePolicy = ProductTilePolicy()),
            productArea = ProductArea.PRODUCT_TILE,
            tiles = listOf(
                ProductTileData(
                    product = ProductTileData.Product(token = "known", impressionId = "imp_known", brandToken = BRAND_TOKEN),
                ),
                ProductTileData(
                    product = ProductTileData.Product(token = "unknown", impressionId = "imp_unknown", brandToken = "b_unknown"),
                ),
            ),
        )

        val renderedTiles = renderableProductTileGraph.produce(
            containers = mapOf(DEFAULT_KEY to container),
            brandsByToken = mapOf(brand.token to brand),
            retrievalAndRankingDebugInfo = mapOf(),
        ).getValue(DEFAULT_KEY)

        assertThat(renderedTiles.map { it.tile.brandInfo?.variant?.mobileAndAbove?.standard?.name?.brandName })
            .containsExactly("Sideline", null)
    }

    @Test
    fun `produce - renders the same product differently under two container policies`() {
        val sharedTile = ProductTileData(
            product = ProductTileData.Product(token = SHARED_PRODUCT_TOKEN, impressionId = "imp_$SHARED_PRODUCT_TOKEN"),
            bestImage = ProductTileData.Image(url = "https://cdn.faire.com/images/$SHARED_PRODUCT_TOKEN.jpg"),
            imageOrientation = LeanProductTile.ImageOrientation.SQUARE,
        )
        val headerPortraitContainer = ProductTileContainerData(
            containerKey = PORTRAIT_KEY,
            configuration = ContainerConfiguration(
                productTilePolicy = productTilePolicy {
                    applyHeaderOverlay()
                    applyPortraitMedia()
                },
            ),
            productArea = ProductArea.PRODUCT_TILE,
            tiles = listOf(sharedTile),
        )
        val discoverContainer = ProductTileContainerData(
            containerKey = DEFAULT_KEY,
            configuration = ContainerConfiguration(
                productTilePolicy = productTilePolicy { applyDiscoverOverlay() },
            ),
            productArea = ProductArea.PRODUCT_TILE,
            tiles = listOf(sharedTile),
        )

        val result = produce(mapOf(PORTRAIT_KEY to headerPortraitContainer, DEFAULT_KEY to discoverContainer))

        val headerTile = result.getValue(PORTRAIT_KEY).single().tile
        val discoverTile = result.getValue(DEFAULT_KEY).single().tile
        with(headerTile) {
            assertThat(metadata?.productToken).isEqualTo(SHARED_PRODUCT_TOKEN)
            assertThat(layout?.contentLayout).isEqualTo(RenderableProductTileLayout.ContentLayout.HEADER)
            assertThat(media?.aspectRatio).isEqualTo(PORTRAIT)
        }
        with(discoverTile) {
            assertThat(metadata?.productToken).isEqualTo(SHARED_PRODUCT_TOKEN)
            assertThat(layout?.contentLayout).isEqualTo(RenderableProductTileLayout.ContentLayout.VERTICAL)
            assertThat(media?.aspectRatio).isEqualTo(SQUARE)
        }
    }

    @Test
    fun `produce - omits a container whose rendering throws and leaves the other containers rendered`() {
        val failingKey = ContainerKey("FailingContainer")
        val healthyKey = ContainerKey("HealthyContainer")
        val throwingImages = object : AbstractList<ProductTileData.Image>() {
            override val size: Int
                get() = error("boom")

            override fun get(index: Int): ProductTileData.Image = error("boom")
        }
        val failingContainer = ProductTileContainerData(
            containerKey = failingKey,
            configuration = ContainerConfiguration(productTilePolicy = ProductTilePolicy()),
            productArea = ProductArea.PRODUCT_TILE,
            tiles = listOf(
                ProductTileData(
                    product = ProductTileData.Product(token = "failing_product", impressionId = "imp_failing_product"),
                    images = throwingImages,
                ),
            ),
        )
        val healthyContainer = squareTilesContainer(healthyKey, MediaAspectRatio.DEFAULT)

        val result = produce(mapOf(failingKey to failingContainer, healthyKey to healthyContainer))

        assertThat(result).containsOnlyKeys(healthyKey)
        assertThat(result.getValue(healthyKey).map { it.tile.metadata?.productToken })
            .containsExactly("HealthyContainer_1", "HealthyContainer_2")
        assertThat(result.getValue(healthyKey).map { it.tile.media?.aspectRatio }).containsExactly(SQUARE, SQUARE)
        assertThat(
            TestErrorAppender.takeLastEntriesContaining { logData ->
                logData.message.contains("RENDER_PRODUCT_TILES failed for ${failingKey.value}")
            },
        ).isNotEmpty()
    }

    private fun debugInfo(namedQuery: String): RetrievalAndRankingDebugInfoPerProduct {
        return RetrievalAndRankingDebugInfoPerProduct(
            retrievalDebugInfo = RetrievalSourcesInfoPerProduct(
                selectedSource = RetrievalSourceInfo(namedQuery = namedQuery),
            ),
        )
    }

    private fun produce(
        containers: Map<ContainerKey, ProductTileContainerData>,
        retrievalAndRankingDebugInfo: Map<ContainerKey, Map<String, RetrievalAndRankingDebugInfoPerProduct>> = mapOf(),
    ): Map<ContainerKey, List<RenderedProductTile>> {
        return anonymousUserTesterFactory.create().inSession {
            renderableProductTileGraph.produce(
                containers = containers,
                brandsByToken = mapOf(),
                retrievalAndRankingDebugInfo = retrievalAndRankingDebugInfo,
            )
        }
    }

    private fun squareTilesContainer(key: ContainerKey, mediaAspectRatio: MediaAspectRatio): ProductTileContainerData {
        return ProductTileContainerData(
            containerKey = key,
            configuration = ContainerConfiguration(
                productTilePolicy = ProductTilePolicy(media = MediaPolicy(aspectRatio = mediaAspectRatio)),
            ),
            productArea = ProductArea.PRODUCT_TILE,
            tiles = (1..2).map { index ->
                val token = "${key.value}_$index"
                ProductTileData(
                    product = ProductTileData.Product(token = token, impressionId = "imp_$token"),
                    bestImage = ProductTileData.Image(url = "https://cdn.faire.com/images/$token.jpg"),
                    imageOrientation = LeanProductTile.ImageOrientation.SQUARE,
                )
            },
        )
    }

    private fun container(key: ContainerKey, tileCount: Int, maxTilesToShow: Int): ProductTileContainerData {
        return ProductTileContainerData(
            containerKey = key,
            configuration = ContainerConfiguration(
                productTilePolicy = ProductTilePolicy(),
                maxTilesToShow = maxTilesToShow,
            ),
            productArea = ProductArea.PRODUCT_TILE,
            tiles = (1..tileCount).map { index ->
                val token = "${key.value}_$index"
                ProductTileData(product = ProductTileData.Product(token = token, impressionId = "imp_$token"))
            },
        )
    }
}
