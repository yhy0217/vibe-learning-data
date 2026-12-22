package com.faire.layout_compiler.rendering

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.layout.product_tiles.container.ContainerConfiguration
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.policy.ActionsPolicy
import com.faire.layout.product_tiles.policy.FavouriteVisibility
import com.faire.layout.product_tiles.policy.ProductTilePolicy
import com.faire.layout.product_tiles.presentation.BrandLocation
import com.faire.layout.product_tiles.presentation.ProductTileBrandData
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.Product
import com.faire.proto.tiles.presentation.RenderableProductTileActions
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.NullSource

private val FAVOURITES_KEY = ContainerKey("FavouritesRecommender")
private val NO_ACTIONS_KEY = ContainerKey("NoActionsRecommender")
private val ATC_KEY = ContainerKey("AtcRecommender")
private const val BRAND_NAME = "Coffee Brand"

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class RenderableProductTileActionsProducerTest {
    private val requestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val producer = RenderableProductTileActionsProducer(requestInformation = requestInformation)

    private val brandToken = Token.generate<BRAND>()
    private val brand = ProductTileBrandData(
        token = brandToken,
        name = BRAND_NAME,
        location = BrandLocation(city = null, state = null, country = null),
        fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
    )

    @Test
    fun `produces - gives each container the actions allowed by its own policy`() {
        givenWebRequest()
        val tiles = mapOf(
            FAVOURITES_KEY to listOf(favouritedTile("a")),
            NO_ACTIONS_KEY to listOf(favouritedTile("b")),
        )

        val result = producer.produces(
            containers = containers(
                tiles,
                FAVOURITES_KEY to ActionsPolicy(),
                NO_ACTIONS_KEY to ActionsPolicy(showActions = false),
            ),
            tiles = tiles,
            brandsByToken = mapOf(),
        )

        assertThat(result.getValue(FAVOURITES_KEY).getValue("imp_a")?.mediaOverlayTopEnd?.favourite?.isSaved).isTrue()
        assertThat(result.getValue(NO_ACTIONS_KEY)).containsExactly(entry("imp_b", null))
    }

    @Test
    fun `produces - returns one entry per tile keyed by impression id, with null for tiles without actions`() {
        givenWebRequest()
        val tiles = mapOf(
            FAVOURITES_KEY to listOf(
                favouritedTile("a"),
                ProductTileData(product = ProductTileData.Product(token = "b", impressionId = "imp_b")),
            ),
        )

        val result = producer.produces(
            containers = containers(
                tiles,
                FAVOURITES_KEY to ActionsPolicy(favouriteVisibility = FavouriteVisibility.ONLY_WHEN_FAVOURITED),
            ),
            tiles = tiles,
            brandsByToken = mapOf(),
        )

        val actions = result.getValue(FAVOURITES_KEY)
        assertThat(actions).hasSize(2)
        assertThat(actions.getValue("imp_a")?.mediaOverlayTopEnd).isNotNull()
        assertThat(actions.getValue("imp_b")?.mediaOverlayTopEnd).isNull()
    }

    @Test
    fun `produces - fills the quick add brand fields from the tile's brand`() {
        with(produceQuickAdd(brandsByToken = mapOf(brandToken to brand))) {
            assertThat(brandName).isEqualTo(BRAND_NAME)
            assertThat(isFaireSourceBrand).isTrue()
        }
    }

    @ParameterizedTest
    @EnumSource(value = FulfilledByFaireStatusType::class, names = ["ENROLLED_WITHOUT_BENEFITS_US"])
    @NullSource
    fun `produces - does not flag a brand without Faire Source benefits as a Faire Source brand`(
        status: FulfilledByFaireStatusType?,
    ) {
        val withoutBenefits = brand.copy(fulfilledByFaireStatus = status)
        val quickAdd = produceQuickAdd(brandsByToken = mapOf(brandToken to withoutBenefits))

        assertThat(quickAdd.isFaireSourceBrand).isFalse()
    }

    @Test
    fun `produces - leaves the quick add Faire Source flag unset when the brand is missing`() {
        val quickAdd = produceQuickAdd(brandsByToken = mapOf())

        assertThat(quickAdd.isFaireSourceBrand).isNull()
    }

    @Test
    fun `produces - omits the add to cart cta in the mobile app`() {
        givenRequest(isMobileApp = true)
        val tiles = mapOf(ATC_KEY to listOf(forSaleTile("a", brandToken.id)))

        val result = producer.produces(
            containers = containers(tiles, ATC_KEY to ActionsPolicy(showAtcButton = true)),
            tiles = tiles,
            brandsByToken = mapOf(),
        )

        assertThat(result.getValue(ATC_KEY).getValue("imp_a")?.primaryCta).isNull()
    }

    @Test
    fun `produces - treats a request without request information as web`() {
        every { requestInformation.getIfInScope() } returns null
        val tiles = mapOf(ATC_KEY to listOf(forSaleTile("a", brandToken.id)))

        val result = producer.produces(
            containers = containers(tiles, ATC_KEY to ActionsPolicy(showAtcButton = true)),
            tiles = tiles,
            brandsByToken = mapOf(),
        )

        assertThat(result.getValue(ATC_KEY).getValue("imp_a")?.primaryCta).isNotNull()
    }

    @Test
    fun `produces - returns no actions when there are no containers`() {
        givenWebRequest()

        val result = producer.produces(containers = mapOf(), tiles = mapOf(), brandsByToken = mapOf())

        assertThat(result).isEmpty()
    }

    private fun produceQuickAdd(
        brandsByToken: Map<Token<BRAND>, ProductTileBrandData>,
    ): RenderableProductTileActions.QuickAddMetadata {
        givenWebRequest()
        val tiles = mapOf(ATC_KEY to listOf(forSaleTile("a", brandToken.id)))
        val result = producer.produces(
            containers = containers(tiles, ATC_KEY to ActionsPolicy()),
            tiles = tiles,
            brandsByToken = brandsByToken,
        )
        return result.getValue(ATC_KEY).getValue("imp_a")!!.mediaOverlayBottomEnd!!.quickAdd!!
    }

    private fun givenWebRequest() = givenRequest(isMobileApp = false)

    private fun givenRequest(isMobileApp: Boolean) {
        every { requestInformation.getIfInScope() } returns mockk { every { this@mockk.isMobileApp } returns isMobileApp }
    }

    private fun containers(
        tiles: Map<ContainerKey, List<ProductTileData>>,
        vararg policies: Pair<ContainerKey, ActionsPolicy>,
    ): Map<ContainerKey, ProductTileContainerData> {
        val policiesByKey = policies.toMap()
        return TestContainers.forTiles(tiles).mapValues { (key, container) ->
            container.copy(
                configuration = ContainerConfiguration(
                    productTilePolicy = ProductTilePolicy(actions = policiesByKey.getValue(key)),
                ),
            )
        }
    }

    private fun favouritedTile(token: String): ProductTileData {
        return ProductTileData(product = ProductTileData.Product(token = token, impressionId = "imp_$token", boardTokens = listOf("board_1")))
    }

    private fun forSaleTile(token: String, brandToken: String): ProductTileData {
        return ProductTileData(
            product = ProductTileData.Product(
                token = token,
                impressionId = "imp_$token",
                brandToken = brandToken,
                state = Product.State.FOR_SALE,
            ),
            quickAdd = ProductTileData.QuickAdd(
                quickAddOption = ProductTileData.QuickAddOption(optionToken = "opt_$token"),
            ),
        )
    }
}
