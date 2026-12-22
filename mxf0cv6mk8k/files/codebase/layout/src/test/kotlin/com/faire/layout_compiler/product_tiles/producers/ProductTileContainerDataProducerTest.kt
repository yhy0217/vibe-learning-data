package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.enrichment.products.AdsLegalDisclosureResolver
import com.faire.events.ImpressionsRecorder
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.container.ContainerConfiguration
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.policy.ProductTilePolicy
import com.faire.layout.product_tiles.policy.SectionPolicy
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.proto.data.Product
import com.faire.proto.products.PromotedType
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val FIRST_CONTAINER = "FirstRecommender"
private const val SECOND_CONTAINER = "SecondRecommender"
private const val PRODUCT_1 = "p_1"
private const val PRODUCT_2 = "p_2"
private const val PRODUCT_3 = "p_3"
private const val MISSING_PRODUCT_1 = "p_missing_1"
private const val MISSING_PRODUCT_2 = "p_missing_2"
private const val PRODUCT_WITHOUT_TILE_PRODUCT = "p_no_tile_product"
private const val IMPRESSION_ID_1 = "imp_1"
private const val IMPRESSION_ID_2 = "imp_2"
private const val IMPRESSION_ID_3 = "imp_3"
private const val FIRST_CONTAINER_IMPRESSION_ID = "imp_first"
private const val SECOND_CONTAINER_IMPRESSION_ID = "imp_second"
private const val REPEATED_IMPRESSION_ID = "imp_repeated"
private const val ENRICHMENT_IMPRESSION_ID = "imp_enrichment"
private const val ENRICHMENT_AD_IMPRESSION_ID = "${ImpressionsRecorder.AD_IMPRESSION_ID_PREFIX}enrichment"
private const val GENERATED_IMPRESSION_ID = "imp_generated"
private const val GENERATED_AD_IMPRESSION_ID = "${ImpressionsRecorder.AD_IMPRESSION_ID_PREFIX}generated"
private const val CASE_SIZE_TEXT = "Case of 6"
private const val LEGAL_DISCLOSURE = "Sponsored"
private const val MIN_TILES_TO_SHOW = 4
private const val MAX_TILES_TO_SHOW = 12

private val ADS = listOf(Product.PromotedType.ADS)

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductTileContainerDataProducerTest {
    private val retailerSessionData = mockk<RetailerSessionData>()
    private val impressionsRecorder = mockk<ImpressionsRecorder> {
        every { generateImpressionId(forAdImpression = false) } returns GENERATED_IMPRESSION_ID
        every { generateImpressionId(forAdImpression = true) } returns GENERATED_AD_IMPRESSION_ID
    }
    private val adsLegalDisclosureResolver = mockk<AdsLegalDisclosureResolver> {
        every { disclosureText(promotedBy = any(), retailerSessionData = any()) } returns null
        every { disclosureText(promotedBy = ADS, retailerSessionData = retailerSessionData) } returns LEGAL_DISCLOSURE
    }
    private val producer = ProductTileContainerDataProducer(impressionsRecorder, adsLegalDisclosureResolver)

    @Test
    fun `gives a product shown in two containers each container's own impression ID`() {
        val result = produces(
            enrichmentInputs = listOf(
                input(FIRST_CONTAINER, product(token = PRODUCT_1, impressionId = FIRST_CONTAINER_IMPRESSION_ID)),
                input(SECOND_CONTAINER, product(token = PRODUCT_1, impressionId = SECOND_CONTAINER_IMPRESSION_ID)),
            ),
            productTileDataByToken = tilesByToken(tile(PRODUCT_1, impressionId = ENRICHMENT_IMPRESSION_ID)),
        )

        assertThat(result.map { impressionIds(it) }).containsExactly(
            listOf(FIRST_CONTAINER_IMPRESSION_ID),
            listOf(SECOND_CONTAINER_IMPRESSION_ID),
        )
    }

    @Test
    fun `promotes and adds the ads disclosure in an ads container when the shared tile was enriched as organic`() {
        val organicTile = tile(PRODUCT_1)

        val result = produces(
            enrichmentInputs = listOf(
                input(
                    FIRST_CONTAINER,
                    product(token = PRODUCT_1, impressionId = IMPRESSION_ID_1, isPromoted = true, promotedBy = ADS),
                ),
                input(SECOND_CONTAINER, product(token = PRODUCT_1, impressionId = IMPRESSION_ID_2, isPromoted = false)),
            ),
            productTileDataByToken = tilesByToken(organicTile),
        )

        assertThat(result[0].tiles.single().product).isEqualTo(
            organicTile.product!!.copy(
                impressionId = IMPRESSION_ID_1,
                isPromoted = true,
                promotedBy = listOf(PromotedType.ADS),
                promotedListingsLegalDisclosure = LEGAL_DISCLOSURE,
            ),
        )
        assertThat(result[1].tiles.single().product).isEqualTo(
            organicTile.product!!.copy(impressionId = IMPRESSION_ID_2, isPromoted = false),
        )
    }

    @Test
    fun `removes promotion and the ads disclosure in an organic container when the shared tile was enriched as an ad`() {
        val adTile = tile(PRODUCT_1).let { organicTile ->
            organicTile.copy(
                product = organicTile.product!!.copy(
                    isPromoted = true,
                    promotedBy = listOf(PromotedType.ADS),
                    promotedListingsLegalDisclosure = LEGAL_DISCLOSURE,
                ),
            )
        }

        val result = produces(
            enrichmentInputs = listOf(
                input(
                    FIRST_CONTAINER,
                    product(token = PRODUCT_1, impressionId = IMPRESSION_ID_1, isPromoted = true, promotedBy = ADS),
                ),
                input(SECOND_CONTAINER, product(token = PRODUCT_1, impressionId = IMPRESSION_ID_2, isPromoted = false)),
            ),
            productTileDataByToken = tilesByToken(adTile),
        )

        assertThat(result[0].tiles.single().product).isEqualTo(adTile.product!!.copy(impressionId = IMPRESSION_ID_1))
        assertThat(result[1].tiles.single().product).isEqualTo(
            adTile.product!!.copy(
                impressionId = IMPRESSION_ID_2,
                isPromoted = false,
                promotedBy = listOf(),
                promotedListingsLegalDisclosure = null,
            ),
        )
    }

    @Test
    fun `replaces the enrichment impression ID with the container's impression ID and keeps the rest of the tile`() {
        val enrichedTile = tile(PRODUCT_1, impressionId = ENRICHMENT_IMPRESSION_ID).copy(caseSizeText = CASE_SIZE_TEXT)

        val result = produces(
            enrichmentInputs = listOf(input(FIRST_CONTAINER, product(token = PRODUCT_1, impressionId = IMPRESSION_ID_1))),
            productTileDataByToken = tilesByToken(enrichedTile),
        )

        assertThat(result.single().tiles).containsExactly(
            enrichedTile.copy(product = enrichedTile.product!!.copy(impressionId = IMPRESSION_ID_1)),
        )
    }

    @Test
    fun `keeps each container's configuration and gives both containers the same tile data`() {
        val compactConfiguration = ContainerConfiguration(
            productTilePolicy = ProductTilePolicy(sections = SectionPolicy(showTags = false)),
            minTilesToShow = MIN_TILES_TO_SHOW,
            maxTilesToShow = MAX_TILES_TO_SHOW,
        )
        val defaultConfiguration = ContainerConfiguration(productTilePolicy = ProductTilePolicy())

        val result = produces(
            enrichmentInputs = listOf(
                input(
                    FIRST_CONTAINER,
                    product(token = PRODUCT_1, impressionId = IMPRESSION_ID_1),
                    configuration = compactConfiguration,
                ),
                input(
                    SECOND_CONTAINER,
                    product(token = PRODUCT_1, impressionId = IMPRESSION_ID_1),
                    configuration = defaultConfiguration,
                ),
            ),
            productTileDataByToken = tilesByToken(tile(PRODUCT_1)),
        )

        assertThat(result.map { it.containerKey to it.configuration }).containsExactly(
            ContainerKey(FIRST_CONTAINER) to compactConfiguration,
            ContainerKey(SECOND_CONTAINER) to defaultConfiguration,
        )
        assertThat(result[0].tiles).isEqualTo(result[1].tiles)
    }

    @Test
    fun `carries each container's product area`() {
        val result = produces(
            enrichmentInputs = listOf(
                input(FIRST_CONTAINER, product(token = PRODUCT_1, impressionId = IMPRESSION_ID_1), productArea = ProductArea.SEO),
                input(SECOND_CONTAINER, product(token = PRODUCT_1, impressionId = IMPRESSION_ID_1)),
            ),
            productTileDataByToken = tilesByToken(tile(PRODUCT_1)),
        )

        assertThat(result.map { it.containerKey to it.productArea }).containsExactly(
            ContainerKey(FIRST_CONTAINER) to ProductArea.SEO,
            ContainerKey(SECOND_CONTAINER) to ProductArea.PRODUCT_TILE,
        )
    }

    @Test
    fun `drops products without a tile or tile product and keeps the remaining order`() {
        val result = produces(
            enrichmentInputs = listOf(
                input(
                    FIRST_CONTAINER,
                    product(token = PRODUCT_1, impressionId = IMPRESSION_ID_1),
                    product(token = MISSING_PRODUCT_1, impressionId = IMPRESSION_ID_2),
                    product(token = PRODUCT_WITHOUT_TILE_PRODUCT, impressionId = IMPRESSION_ID_3),
                    product(token = PRODUCT_2, impressionId = IMPRESSION_ID_2),
                ),
            ),
            productTileDataByToken = tilesByToken(
                tile(PRODUCT_1),
                tile(PRODUCT_2),
            ) + (PRODUCT_WITHOUT_TILE_PRODUCT.toToken<PRODUCT>() to ProductTileData(product = null)),
        )

        assertThat(tokens(result.single())).containsExactly(PRODUCT_1, PRODUCT_2)
    }

    @Test
    fun `falls back to the tile's impression ID when the container's product has none`() {
        val result = produces(
            enrichmentInputs = listOf(input(FIRST_CONTAINER, product(token = PRODUCT_1, impressionId = null))),
            productTileDataByToken = tilesByToken(tile(PRODUCT_1, impressionId = ENRICHMENT_IMPRESSION_ID)),
        )

        assertThat(impressionIds(result.single())).containsExactly(ENRICHMENT_IMPRESSION_ID)
    }

    @Test
    fun `falls back to the tile's ad impression ID for an ads product`() {
        val result = produces(
            enrichmentInputs = listOf(
                input(FIRST_CONTAINER, product(token = PRODUCT_1, impressionId = null, promotedBy = ADS)),
            ),
            productTileDataByToken = tilesByToken(tile(PRODUCT_1, impressionId = ENRICHMENT_AD_IMPRESSION_ID)),
        )

        assertThat(impressionIds(result.single())).containsExactly(ENRICHMENT_AD_IMPRESSION_ID)
    }

    @Test
    fun `generates an impression ID when neither the container's product nor the tile has one`() {
        val result = produces(
            enrichmentInputs = listOf(input(FIRST_CONTAINER, product(token = PRODUCT_1, impressionId = null))),
            productTileDataByToken = tilesByToken(tile(PRODUCT_1)),
        )

        assertThat(impressionIds(result.single())).containsExactly(GENERATED_IMPRESSION_ID)
    }

    @Test
    fun `generates an ad impression ID for an ads product without one`() {
        val result = produces(
            enrichmentInputs = listOf(
                input(FIRST_CONTAINER, product(token = PRODUCT_1, impressionId = null, promotedBy = ADS)),
            ),
            productTileDataByToken = tilesByToken(tile(PRODUCT_1)),
        )

        assertThat(impressionIds(result.single())).containsExactly(GENERATED_AD_IMPRESSION_ID)
    }

    @Test
    fun `generates an impression ID instead of reusing a tile impression ID minted for the other promotion state`() {
        val result = produces(
            enrichmentInputs = listOf(
                input(FIRST_CONTAINER, product(token = PRODUCT_1, impressionId = null, promotedBy = ADS)),
                input(SECOND_CONTAINER, product(token = PRODUCT_2, impressionId = null)),
            ),
            productTileDataByToken = tilesByToken(
                tile(PRODUCT_1, impressionId = ENRICHMENT_IMPRESSION_ID),
                tile(PRODUCT_2, impressionId = ENRICHMENT_AD_IMPRESSION_ID),
            ),
        )

        assertThat(result.map { impressionIds(it) }).containsExactly(
            listOf(GENERATED_AD_IMPRESSION_ID),
            listOf(GENERATED_IMPRESSION_ID),
        )
    }

    @Test
    fun `returns an empty container when none of its products have tiles`() {
        val result = produces(
            enrichmentInputs = listOf(
                input(
                    FIRST_CONTAINER,
                    product(token = MISSING_PRODUCT_1, impressionId = IMPRESSION_ID_1),
                    product(token = MISSING_PRODUCT_2, impressionId = IMPRESSION_ID_2),
                ),
                input(SECOND_CONTAINER, product(token = PRODUCT_1, impressionId = IMPRESSION_ID_3)),
            ),
            productTileDataByToken = tilesByToken(tile(PRODUCT_1)),
        )

        assertThat(result.map { it.containerKey to impressionIds(it) }).containsExactly(
            ContainerKey(FIRST_CONTAINER) to listOf(),
            ContainerKey(SECOND_CONTAINER) to listOf(IMPRESSION_ID_3),
        )
    }

    @Test
    fun `orders tiles by the container's ranked products rather than the shared tile map`() {
        val result = produces(
            enrichmentInputs = listOf(
                input(
                    FIRST_CONTAINER,
                    product(token = PRODUCT_3, impressionId = IMPRESSION_ID_3),
                    product(token = PRODUCT_1, impressionId = IMPRESSION_ID_1),
                    product(token = PRODUCT_2, impressionId = IMPRESSION_ID_2),
                ),
            ),
            productTileDataByToken = tilesByToken(tile(PRODUCT_1), tile(PRODUCT_2), tile(PRODUCT_3)),
        )

        assertThat(tokens(result.single())).containsExactly(PRODUCT_3, PRODUCT_1, PRODUCT_2)
    }

    @Test
    fun `keeps every product when a container repeats an impression ID`() {
        val result = produces(
            enrichmentInputs = listOf(
                input(
                    FIRST_CONTAINER,
                    product(token = PRODUCT_1, impressionId = REPEATED_IMPRESSION_ID),
                    product(token = PRODUCT_2, impressionId = IMPRESSION_ID_2),
                    product(token = PRODUCT_3, impressionId = REPEATED_IMPRESSION_ID),
                ),
            ),
            productTileDataByToken = tilesByToken(tile(PRODUCT_1), tile(PRODUCT_2), tile(PRODUCT_3)),
        )

        assertThat(tokens(result.single())).containsExactly(PRODUCT_1, PRODUCT_2, PRODUCT_3)
        assertThat(impressionIds(result.single())).containsExactly(
            REPEATED_IMPRESSION_ID,
            IMPRESSION_ID_2,
            REPEATED_IMPRESSION_ID,
        )
    }

    @Test
    fun `returns no containers when there are no enrichment inputs`() {
        val result = produces(
            enrichmentInputs = listOf(),
            productTileDataByToken = tilesByToken(tile(PRODUCT_1)),
        )

        assertThat(result).isEmpty()
    }

    private fun produces(
        enrichmentInputs: List<ProductContainerEnrichmentInput>,
        productTileDataByToken: Map<Token<PRODUCT>, ProductTileData>,
    ): List<ProductTileContainerData> = producer.produces(
        enrichmentInputs = enrichmentInputs,
        productTileDataByToken = productTileDataByToken,
        sessionData = retailerSessionData,
    )

    private fun impressionIds(containerData: ProductTileContainerData): List<String?> =
        containerData.tiles.map { it.product!!.impressionId }

    private fun tokens(containerData: ProductTileContainerData): List<String?> =
        containerData.tiles.map { it.product!!.token }

    private fun input(
        containerKey: String,
        vararg products: ProductForEnrichment,
        configuration: ContainerConfiguration = ContainerConfiguration(productTilePolicy = ProductTilePolicy()),
        productArea: ProductArea = ProductArea.PRODUCT_TILE,
    ): ProductContainerEnrichmentInput = ProductContainerEnrichmentInput(
        containerKey = ContainerKey(containerKey),
        configuration = configuration,
        productArea = productArea,
        products = products.toList(),
    )

    private fun product(
        token: String,
        impressionId: String?,
        isPromoted: Boolean? = null,
        promotedBy: List<Product.PromotedType> = listOf(),
    ): ProductForEnrichment = ProductForEnrichment(
        token = token.toToken(),
        impressionId = impressionId,
        isPromoted = isPromoted,
        promotedBy = promotedBy,
    )

    private fun tile(token: String, impressionId: String? = null): ProductTileData =
        ProductTileData(product = ProductTileData.Product(token = token, impressionId = impressionId))

    private fun tilesByToken(vararg tiles: ProductTileData): Map<Token<PRODUCT>, ProductTileData> =
        tiles.associateBy { it.product!!.token!!.toToken() }
}
