package com.faire.layout_compiler.product_tiles.rendering

import com.faire.badges.policy.BadgePolicy
import com.faire.brands.BrandEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.ProductForEnrichment
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.product_tiles.container.ContainerConfiguration
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.policy.ProductTilePolicy
import com.faire.layout.product_tiles.presentation.EnrichedProductTiles
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.product_tiles.LayoutRpcProductTileDataWithBrandsProducerGraph
import com.faire.layout_compiler.product_tiles.ProductTileDataWithBrands
import com.faire.layout_compiler.product_tiles.enrichment.ProductTileEnrichmentProducerGraph
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.proto.badges.Badge.BadgeType
import com.faire.proto.badges.Badge.BadgeType.NEW_BADGE
import com.faire.proto.badges.BadgeList
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BRAND_NAME = "Coffee Brand"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductTileBadgesRenderingParityTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var legacyGraph: LayoutRpcProductTileDataWithBrandsProducerGraph

    @Inject
    private lateinit var enrichmentGraph: ProductTileEnrichmentProducerGraph

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var productTileBadgeCandidatesProducer: ProductTileBadgeCandidatesProducer

    @Inject
    private lateinit var productTileBadgeListsProducer: ProductTileBadgeListsProducer

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun beforeEach() {
        brand = testSetupHelper.createBrand(
            name = BRAND_NAME,
            firstActiveAt = clock.currentDateTime().minusDays(30),
            initialProductCount = 0,
        )
    }

    @Test
    fun `badges rendered from the enriched product match the legacy scope-based badges for a retailer`() {
        val product = createProduct()

        val result = retailerUserTesterFactory.create().inSession { enrichAndRenderWithBothGraphs(listOf(product)) }

        result.assertBadgesMatch()
        assertThat(result.displayedBadgeTypes(product)).contains(NEW_BADGE)
    }

    @Test
    fun `badges rendered from the enriched product match the legacy scope-based badges for a logged-out shopper`() {
        val product = createProduct()

        val result = anonymousUserTesterFactory.create().inSession { enrichAndRenderWithBothGraphs(listOf(product)) }

        result.assertBadgesMatch()
        assertThat(result.displayedBadgeTypes(product)).contains(NEW_BADGE)
    }

    private fun enrichAndRenderWithBothGraphs(productTokens: List<Token<PRODUCT>>): ParityResult {
        val renderingConfig = LegacyRenderingConfig.EVALUATE
        val pageProducts = productTokens.map { ProductForEnrichment(token = it) }
        val legacy = legacyGraph.produce(
            productTokens = productTokens,
            productsByRenderingConfig = mapOf(renderingConfig to productTokens),
            retrievalAndRankingDebugInfo = null,
            products = pageProducts,
            displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
        )
        val enriched = enrichmentGraph.produce(
            pageProducts = pageProducts,
            displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
        )
        return ParityResult(
            productTokens = productTokens,
            legacy = legacy,
            selectedBadgesByProductToken = selectBadges(enriched, BadgePolicy.fromLegacy(renderingConfig)),
        )
    }

    private fun selectBadges(enriched: EnrichedProductTiles, policy: BadgePolicy): Map<Token<PRODUCT>, BadgeList> {
        val containerKey = ContainerKey(LegacyRenderingConfig.EVALUATE.name)
        val productTokensByImpressionId = enriched.productTilesByToken.keys.associateBy { impressionId(it) }
        val containerTiles = enriched.productTilesByToken.map { (productToken, tile) ->
            tile.copy(product = tile.product?.copy(impressionId = impressionId(productToken)))
        }
        val containers = mapOf(
            containerKey to ProductTileContainerData(
                containerKey = containerKey,
                configuration = ContainerConfiguration(productTilePolicy = ProductTilePolicy(badges = policy)),
                productArea = ProductArea.PRODUCT_TILE,
                tiles = containerTiles,
            ),
        )
        val tiles = mapOf(containerKey to containerTiles)
        val badgeCandidatesByProductToken = productTileBadgeCandidatesProducer.produces(
            containers = containers,
            tiles = tiles,
        )
        val badgeLists = productTileBadgeListsProducer.produces(
            badgeCandidates = Result.success(badgeCandidatesByProductToken),
            containers = containers,
            tiles = tiles,
        ).getValue(containerKey)
        return badgeLists.entries.associate { (impressionId, badgeList) ->
            productTokensByImpressionId.getValue(impressionId) to badgeList!!
        }
    }

    private fun impressionId(token: Token<PRODUCT>): String = "imp_${token.id}"

    private fun createProduct(): Token<PRODUCT> {
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            preorderable = false,
            createProductOption = false,
        )
        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            orderabilityType = IMMEDIATE,
        )
        return product.token
    }

    private class ParityResult(
        val productTokens: List<Token<PRODUCT>>,
        val legacy: ProductTileDataWithBrands,
        val selectedBadgesByProductToken: Map<Token<PRODUCT>, BadgeList>,
    ) {
        fun displayedBadgeTypes(productToken: Token<PRODUCT>): List<BadgeType?> {
            return selectedBadgesByProductToken.getValue(productToken).badges.asSequence()
                .filter { it.displayToUser == true }
                .map { it.type }
                .toList()
        }

        fun assertBadgesMatch() {
            assertThat(productTokens).allSatisfy { productToken ->
                val legacyBadgeList = legacy.products.values.single()
                    .single { it.product!!.token == productToken.id }
                    .badgeList!!
                assertThat(displayedBadgeTypes(productToken)).isEqualTo(legacyBadgeList.badges.map { it.type })
                assertThat(selectedBadgesByProductToken.getValue(productToken).badgeXpSettings)
                    .isEqualTo(legacyBadgeList.badgeXpSettings)
            }
        }
    }
}
