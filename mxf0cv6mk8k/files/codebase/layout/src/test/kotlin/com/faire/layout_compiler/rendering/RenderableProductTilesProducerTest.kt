package com.faire.layout_compiler.rendering

import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.proto.badges.Badge.BadgeType.NEW_BADGE
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileActions
import com.faire.proto.tiles.presentation.RenderableProductTileAdDisclaimer
import com.faire.proto.tiles.presentation.RenderableProductTileBadgesSection
import com.faire.proto.tiles.presentation.RenderableProductTileBrandInfoSection
import com.faire.proto.tiles.presentation.RenderableProductTileLayout
import com.faire.proto.tiles.presentation.RenderableProductTileMediaSection
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val FIRST_KEY = ContainerKey("FirstRecommender")
private val SECOND_KEY = ContainerKey("SecondRecommender")
private val VERTICAL = RenderableProductTileLayout(contentLayout = RenderableProductTileLayout.ContentLayout.VERTICAL)
private val HEADER = RenderableProductTileLayout(contentLayout = RenderableProductTileLayout.ContentLayout.HEADER)
private val PORTRAIT_MEDIA = RenderableProductTileMediaSection(
    aspectRatio = RenderableProductTileMediaSection.MediaAspectRatio.PORTRAIT,
)
private val AD_DISCLAIMER = RenderableProductTileAdDisclaimer(labelText = "Ad")
private val BRAND_INFO = RenderableProductTileBrandInfoSection(brandToken = "b_1")

private val BADGES = RenderableProductTileBadgesSection(
    badges = listOf(RenderableProductTileBadgesSection.ProductTileBadge(analyticsString = "NEW_BADGE")),
)
private val NEW_BADGE_LOGGING_DATA = ProductTileData.LoggingData(
    badges = listOf(ProductTileData.LoggedBadge(priority = 1, type = NEW_BADGE, displayToUser = true)),
)

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class RenderableProductTilesProducerTest {
    private val producer = RenderableProductTilesProducer()

    @Test
    fun `produces - combines each tile's sections by impression id in tile order`() {
        val result = produce(
            tiles = tiles(FIRST_KEY to listOf("a", "b")),
            layouts = mapOf(FIRST_KEY to VERTICAL),
            mediaSections = mapOf(FIRST_KEY to mapOf("imp_a" to PORTRAIT_MEDIA, "imp_b" to null)),
            adDisclaimers = mapOf(FIRST_KEY to mapOf("imp_a" to null, "imp_b" to AD_DISCLAIMER)),
            metadataSections = metadataSections(FIRST_KEY to listOf("a", "b")),
        )

        assertThat(result.getValue(FIRST_KEY).map { it.tile }).containsExactly(
            RenderableProductTile(layout = VERTICAL, media = PORTRAIT_MEDIA, metadata = metadata("a")),
            RenderableProductTile(layout = VERTICAL, adDisclaimer = AD_DISCLAIMER, metadata = metadata("b")),
        )
    }

    @Test
    fun `produces - sets each tile's brand info section`() {
        val result = produce(
            tiles = tiles(FIRST_KEY to listOf("a", "b")),
            layouts = mapOf(FIRST_KEY to VERTICAL),
            mediaSections = noSections(FIRST_KEY to listOf("a", "b")),
            adDisclaimers = noSections(FIRST_KEY to listOf("a", "b")),
            metadataSections = metadataSections(FIRST_KEY to listOf("a", "b")),
            brandInfoSections = mapOf(FIRST_KEY to mapOf("imp_a" to BRAND_INFO, "imp_b" to null)),
        )

        assertThat(result.getValue(FIRST_KEY).map { it.tile.brandInfo }).containsExactly(BRAND_INFO, null)
    }

    @Test
    fun `produces - omits a container missing its brand info section and keeps the others`() {
        val result = produce(
            tiles = tiles(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b")),
            layouts = mapOf(FIRST_KEY to VERTICAL, SECOND_KEY to VERTICAL),
            mediaSections = noSections(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b")),
            adDisclaimers = noSections(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b")),
            metadataSections = metadataSections(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b")),
            brandInfoSections = noSections(SECOND_KEY to listOf("b")),
        )

        assertThat(result).containsOnlyKeys(SECOND_KEY)
    }

    @Test
    fun `produces - pairs each tile with its badges and logging data by impression id`() {
        val result = produce(
            tiles = tiles(FIRST_KEY to listOf("a", "b")),
            layouts = mapOf(FIRST_KEY to VERTICAL),
            mediaSections = noSections(FIRST_KEY to listOf("a", "b")),
            adDisclaimers = noSections(FIRST_KEY to listOf("a", "b")),
            metadataSections = metadataSections(FIRST_KEY to listOf("a", "b")),
            badgesSections = mapOf(FIRST_KEY to mapOf("imp_a" to BADGES, "imp_b" to null)),
            loggingData = mapOf(FIRST_KEY to mapOf("imp_a" to NEW_BADGE_LOGGING_DATA, "imp_b" to ProductTileData.LoggingData())),
        )

        assertThat(result.getValue(FIRST_KEY)).containsExactly(
            RenderedProductTile(
                tile = RenderableProductTile(layout = VERTICAL, badges = BADGES, metadata = metadata("a")),
                loggingData = NEW_BADGE_LOGGING_DATA,
            ),
            RenderedProductTile(
                tile = RenderableProductTile(layout = VERTICAL, metadata = metadata("b")),
                loggingData = ProductTileData.LoggingData(),
            ),
        )
    }

    @Test
    fun `produces - omits a container whose badges sections are missing one of its tiles`() {
        val result = produce(
            tiles = tiles(FIRST_KEY to listOf("a", "b")),
            layouts = mapOf(FIRST_KEY to VERTICAL),
            mediaSections = noSections(FIRST_KEY to listOf("a", "b")),
            adDisclaimers = noSections(FIRST_KEY to listOf("a", "b")),
            metadataSections = metadataSections(FIRST_KEY to listOf("a", "b")),
            badgesSections = noSections(FIRST_KEY to listOf("a")),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `produces - omits a container whose logging data is missing one of its tiles`() {
        val result = produce(
            tiles = tiles(FIRST_KEY to listOf("a", "b")),
            layouts = mapOf(FIRST_KEY to VERTICAL),
            mediaSections = noSections(FIRST_KEY to listOf("a", "b")),
            adDisclaimers = noSections(FIRST_KEY to listOf("a", "b")),
            metadataSections = metadataSections(FIRST_KEY to listOf("a", "b")),
            loggingData = mapOf(FIRST_KEY to mapOf("imp_a" to NEW_BADGE_LOGGING_DATA)),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `produces - ignores section entries for impression ids that are not among the tiles`() {
        val extraAction = RenderableProductTileActions(
            mediaOverlayTopEnd = RenderableProductTileActions.TopEndOverlay(),
        )

        val result = produce(
            tiles = tiles(FIRST_KEY to listOf("a")),
            layouts = mapOf(FIRST_KEY to VERTICAL),
            mediaSections = mapOf(FIRST_KEY to mapOf("imp_other" to PORTRAIT_MEDIA, "imp_a" to null)),
            adDisclaimers = noSections(FIRST_KEY to listOf("a")),
            metadataSections = metadataSections(FIRST_KEY to listOf("other", "a")),
            actionSections = mapOf(FIRST_KEY to mapOf("imp_other" to extraAction, "imp_a" to null)),
        )

        assertThat(result.getValue(FIRST_KEY).map { it.tile })
            .containsExactly(RenderableProductTile(layout = VERTICAL, metadata = metadata("a")))
    }

    @Test
    fun `produces - renders only one tile when products share an impression id`() {
        val sharedImpressionId = impressionId("a")
        val result = produce(
            tiles = mapOf(
                FIRST_KEY to listOf(
                    ProductTileData(product = ProductTileData.Product(token = "a", impressionId = sharedImpressionId)),
                    ProductTileData(product = ProductTileData.Product(token = "b", impressionId = sharedImpressionId)),
                ),
            ),
            layouts = mapOf(FIRST_KEY to VERTICAL),
            mediaSections = noSections(FIRST_KEY to listOf("a")),
            adDisclaimers = noSections(FIRST_KEY to listOf("a")),
            metadataSections = metadataSections(FIRST_KEY to listOf("a")),
        )

        assertThat(result.getValue(FIRST_KEY)).containsExactly(
            RenderedProductTile(
                tile = RenderableProductTile(layout = VERTICAL, metadata = metadata("a")),
                loggingData = ProductTileData.LoggingData(),
            ),
        )
    }

    @Test
    fun `produces - warns about missing logging data and keeps rendering the containers`() {
        Logger.addExternalLoggerFactory(TestWarningAppender.getFactory())
        val tiles = tiles(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b"))

        val result = produce(
            tiles = tiles,
            layouts = mapOf(FIRST_KEY to VERTICAL, SECOND_KEY to VERTICAL),
            mediaSections = noSections(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b")),
            adDisclaimers = noSections(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b")),
            metadataSections = metadataSections(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b")),
            badgesSections = mapOf(SECOND_KEY to mapOf("imp_b" to BADGES)),
            loggingData = mapOf(SECOND_KEY to mapOf("imp_b" to NEW_BADGE_LOGGING_DATA)),
        )

        assertThat(result.getValue(FIRST_KEY)).containsExactly(
            RenderedProductTile(
                tile = RenderableProductTile(layout = VERTICAL, metadata = metadata("a")),
                loggingData = ProductTileData.LoggingData(),
            ),
        )
        assertThat(result.getValue(SECOND_KEY)).containsExactly(
            RenderedProductTile(
                tile = RenderableProductTile(layout = VERTICAL, badges = BADGES, metadata = metadata("b")),
                loggingData = NEW_BADGE_LOGGING_DATA,
            ),
        )
        val warning = TestWarningAppender.takeLastEntriesContaining {
            it.message == "Product tile impression logging data is missing; rendering with empty data"
        }.single()
        assertThat(warning.metadata).containsEntry(CustomLogDetails.key("containerKey"), FIRST_KEY.value)
    }

    @Test
    fun `produces - gives each container its own layout`() {
        val result = produce(
            tiles = tiles(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b")),
            layouts = mapOf(FIRST_KEY to VERTICAL, SECOND_KEY to HEADER),
            mediaSections = noSections(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b")),
            adDisclaimers = noSections(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b")),
            metadataSections = metadataSections(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b")),
        )

        assertThat(result.mapValues { (_, tiles) -> tiles.map { it.tile.layout } })
            .isEqualTo(mapOf(FIRST_KEY to listOf(VERTICAL), SECOND_KEY to listOf(HEADER)))
    }

    @Test
    fun `produces - omits a container missing its layout and keeps the others`() {
        val result = produce(
            tiles = tiles(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b")),
            layouts = mapOf(SECOND_KEY to VERTICAL),
            mediaSections = noSections(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b")),
            adDisclaimers = noSections(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b")),
            metadataSections = metadataSections(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b")),
        )

        assertThat(result).containsOnlyKeys(SECOND_KEY)
    }

    @Test
    fun `produces - omits a container whose media section failed to render and keeps the others`() {
        val result = produce(
            tiles = tiles(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b")),
            layouts = mapOf(FIRST_KEY to VERTICAL, SECOND_KEY to VERTICAL),
            mediaSections = noSections(SECOND_KEY to listOf("b")),
            adDisclaimers = noSections(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b")),
            metadataSections = metadataSections(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b")),
        )

        assertThat(result).containsOnlyKeys(SECOND_KEY)
    }

    @Test
    fun `produces - omits a container whose ad disclaimer section failed to render and keeps the others`() {
        val result = produce(
            tiles = tiles(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b")),
            layouts = mapOf(FIRST_KEY to VERTICAL, SECOND_KEY to VERTICAL),
            mediaSections = noSections(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b")),
            adDisclaimers = noSections(SECOND_KEY to listOf("b")),
            metadataSections = metadataSections(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b")),
        )

        assertThat(result).containsOnlyKeys(SECOND_KEY)
    }

    @Test
    fun `produces - omits a container whose media sections are missing one of its tiles`() {
        val result = produce(
            tiles = tiles(FIRST_KEY to listOf("a", "b")),
            layouts = mapOf(FIRST_KEY to VERTICAL),
            mediaSections = noSections(FIRST_KEY to listOf("a")),
            adDisclaimers = noSections(FIRST_KEY to listOf("a", "b")),
            metadataSections = metadataSections(FIRST_KEY to listOf("a", "b")),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `produces - omits a container whose ad disclaimers are missing one of its tiles`() {
        val result = produce(
            tiles = tiles(FIRST_KEY to listOf("a", "b")),
            layouts = mapOf(FIRST_KEY to VERTICAL),
            mediaSections = noSections(FIRST_KEY to listOf("a", "b")),
            adDisclaimers = noSections(FIRST_KEY to listOf("a")),
            metadataSections = metadataSections(FIRST_KEY to listOf("a", "b")),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `produces - omits a container missing its metadata section and keeps the others`() {
        val result = produce(
            tiles = tiles(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b")),
            layouts = mapOf(FIRST_KEY to VERTICAL, SECOND_KEY to VERTICAL),
            mediaSections = noSections(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b")),
            adDisclaimers = noSections(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b")),
            metadataSections = metadataSections(SECOND_KEY to listOf("b")),
        )

        assertThat(result).containsOnlyKeys(SECOND_KEY)
    }

    @Test
    fun `produces - omits a container whose metadata is missing one of its tiles`() {
        val result = produce(
            tiles = tiles(FIRST_KEY to listOf("a", "b")),
            layouts = mapOf(FIRST_KEY to VERTICAL),
            mediaSections = noSections(FIRST_KEY to listOf("a", "b")),
            adDisclaimers = noSections(FIRST_KEY to listOf("a", "b")),
            metadataSections = metadataSections(FIRST_KEY to listOf("a")),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `produces - keeps a container with no tiles as an empty list`() {
        val result = produce(
            tiles = tiles(FIRST_KEY to listOf()),
            layouts = mapOf(FIRST_KEY to VERTICAL),
            mediaSections = noSections(FIRST_KEY to listOf()),
            adDisclaimers = noSections(FIRST_KEY to listOf()),
            metadataSections = metadataSections(FIRST_KEY to listOf()),
        )

        assertThat(result).containsEntry(FIRST_KEY, listOf())
    }

    @Test
    fun `produces - sets each tile's actions by impression id`() {
        val favourite = RenderableProductTileActions(
            mediaOverlayTopEnd = RenderableProductTileActions.TopEndOverlay(),
        )

        val result = produce(
            tiles = tiles(FIRST_KEY to listOf("a", "b")),
            layouts = mapOf(FIRST_KEY to VERTICAL),
            mediaSections = noSections(FIRST_KEY to listOf("a", "b")),
            adDisclaimers = noSections(FIRST_KEY to listOf("a", "b")),
            metadataSections = metadataSections(FIRST_KEY to listOf("a", "b")),
            actionSections = mapOf(FIRST_KEY to mapOf("imp_a" to null, "imp_b" to favourite)),
        )

        assertThat(result.getValue(FIRST_KEY).map { it.tile.actions }).containsExactly(null, favourite)
    }

    @Test
    fun `produces - omits a container missing its actions section and keeps the others`() {
        val result = produce(
            tiles = tiles(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b")),
            layouts = mapOf(FIRST_KEY to VERTICAL, SECOND_KEY to VERTICAL),
            mediaSections = noSections(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b")),
            adDisclaimers = noSections(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b")),
            metadataSections = metadataSections(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b")),
            actionSections = noSections(SECOND_KEY to listOf("b")),
        )

        assertThat(result).containsOnlyKeys(SECOND_KEY)
    }

    @Test
    fun `produces - omits a container whose actions are missing one of its tiles`() {
        val result = produce(
            tiles = tiles(FIRST_KEY to listOf("a", "b")),
            layouts = mapOf(FIRST_KEY to VERTICAL),
            mediaSections = noSections(FIRST_KEY to listOf("a", "b")),
            adDisclaimers = noSections(FIRST_KEY to listOf("a", "b")),
            metadataSections = metadataSections(FIRST_KEY to listOf("a", "b")),
            actionSections = noSections(FIRST_KEY to listOf("a")),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `produces - returns an empty map when there are no containers`() {
        val result = produce(
            tiles = mapOf(),
            layouts = mapOf(),
            mediaSections = mapOf(),
            adDisclaimers = mapOf(),
            metadataSections = mapOf(),
        )

        assertThat(result).isEmpty()
    }

    private fun produce(
        tiles: Map<ContainerKey, List<ProductTileData>>,
        layouts: Map<ContainerKey, RenderableProductTileLayout>,
        mediaSections: Map<ContainerKey, Map<String, RenderableProductTileMediaSection?>>,
        adDisclaimers: Map<ContainerKey, Map<String, RenderableProductTileAdDisclaimer?>>,
        metadataSections: Map<ContainerKey, Map<String, RenderableProductTileMetadata>>,
        brandInfoSections: Map<ContainerKey, Map<String, RenderableProductTileBrandInfoSection?>> =
            TestContainers.sectionsForTiles(tiles) { null },
        actionSections: Map<ContainerKey, Map<String, RenderableProductTileActions?>> =
            TestContainers.sectionsForTiles(tiles) { null },
        badgesSections: Map<ContainerKey, Map<String, RenderableProductTileBadgesSection?>> =
            TestContainers.sectionsForTiles(tiles) { null },
        loggingData: Map<ContainerKey, Map<String, ProductTileData.LoggingData>> =
            TestContainers.sectionsForTiles(tiles) { ProductTileData.LoggingData() },
    ): Map<ContainerKey, List<RenderedProductTile>> {
        return producer.produces(
            containers = TestContainers.forTiles(tiles),
            tiles = tiles,
            layouts = layouts,
            mediaSections = mediaSections,
            badgesSections = badgesSections,
            adDisclaimers = adDisclaimers,
            brandInfoSections = brandInfoSections,
            metadataSections = metadataSections,
            actionSections = actionSections,
            loggingData = loggingData,
        )
    }

    private fun tiles(
        vararg tokensByKey: Pair<ContainerKey, List<String>>,
    ): Map<ContainerKey, List<ProductTileData>> {
        return tokensByKey.associate { (key, tokens) ->
            key to tokens.map { token ->
                ProductTileData(product = ProductTileData.Product(token = token, impressionId = impressionId(token)))
            }
        }
    }

    private fun <T> noSections(
        vararg tokensByKey: Pair<ContainerKey, List<String>>,
    ): Map<ContainerKey, Map<String, T?>> {
        return tokensByKey.associate { (key, tokens) -> key to tokens.associate { impressionId(it) to null } }
    }

    private fun metadataSections(
        vararg tokensByKey: Pair<ContainerKey, List<String>>,
    ): Map<ContainerKey, Map<String, RenderableProductTileMetadata>> {
        return tokensByKey.associate { (key, tokens) -> key to tokens.associate { impressionId(it) to metadata(it) } }
    }

    private fun metadata(token: String): RenderableProductTileMetadata {
        return RenderableProductTileMetadata(productToken = token)
    }

    private fun impressionId(token: String): String {
        return "imp_$token"
    }
}
