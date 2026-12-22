package com.faire.layout_compiler.product_tiles.rendering

import com.faire.badges.BadgesService
import com.faire.badges.policy.BadgeCandidates
import com.faire.badges.policy.BadgePolicy
import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_tiles.container.ContainerConfiguration
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.policy.ProductTilePolicy
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.proto.badges.Badge
import com.faire.proto.badges.Badge.BadgeType.NEW_BADGE
import com.faire.scope.LegacyRenderingConfig
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val FIRST_PURCHASABLE_AT_MILLIS = 1_700_000_000_000L

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductTileBadgeCandidatesProducerTest {
    private val productToken = Token.generate<PRODUCT>()
    private val brandToken = Token.generate<BRAND>()
    private val taxonomyTypeToken = Token.generate<TAXONOMY_TYPE>()
    private val evaluateKey = ContainerKey(LegacyRenderingConfig.EVALUATE.name)
    private val discoverKey = ContainerKey(LegacyRenderingConfig.DISCOVER.name)
    private val evaluatePolicy = BadgePolicy.fromLegacy(LegacyRenderingConfig.EVALUATE)
    private val discoverPolicy = BadgePolicy.fromLegacy(LegacyRenderingConfig.DISCOVER)
    private val candidates = BadgeCandidates(listOf(Badge(type = NEW_BADGE, displayToUser = true)))
    private val tile = ProductTileData(
        product = ProductTileData.Product(
            token = productToken.id,
            brandToken = brandToken.id,
            firstPurchasableAt = FIRST_PURCHASABLE_AT_MILLIS,
            taxonomyTypeToken = taxonomyTypeToken.id,
        ),
    )

    private val badgesService = mockk<BadgesService> {
        every {
            getBadgeCandidatesForProducts(
                products = listOf(
                    BadgesService.Product(
                        token = productToken,
                        brandToken = brandToken,
                        firstPurchasableAt = DateTimes.fromMillis(FIRST_PURCHASABLE_AT_MILLIS),
                        isShowroomBrandApparelProduct = null,
                        isNewBrand = BadgesService.Product.BrandAge.UNKNOWN,
                        taxonomyTypeToken = taxonomyTypeToken,
                    ),
                ),
                badgeTypes = evaluatePolicy.eligibleTypes + discoverPolicy.eligibleTypes,
            )
        } returns mapOf(productToken.id to candidates)
    }
    private val producer = ProductTileBadgeCandidatesProducer(badgesService = badgesService)

    @Test
    fun `fetches candidates once for the products in every container and every container's badge types`() {
        val incompleteTiles = listOf(
            ProductTileData(),
            ProductTileData(product = ProductTileData.Product(brandToken = brandToken.id)),
            ProductTileData(product = ProductTileData.Product(token = productToken.id)),
        )
        val containers = mapOf(
            evaluateKey to container(evaluateKey, evaluatePolicy, incompleteTiles + tile),
            discoverKey to container(discoverKey, discoverPolicy, listOf(tile)),
        )

        val candidatesByProductToken = producer.produces(
            containers = containers,
            tiles = containers.mapValues { (_, container) -> container.tiles },
        )

        assertThat(candidatesByProductToken).isEqualTo(mapOf(productToken to candidates))
    }

    @Test
    fun `skips the candidate call when no container has tiles`() {
        val candidatesByProductToken = producer.produces(
            containers = mapOf(evaluateKey to container(evaluateKey, evaluatePolicy, listOf())),
            tiles = mapOf(evaluateKey to listOf()),
        )

        assertThat(candidatesByProductToken).isEmpty()
    }

    private fun container(
        key: ContainerKey,
        policy: BadgePolicy,
        tiles: List<ProductTileData>,
    ): ProductTileContainerData {
        return ProductTileContainerData(
            containerKey = key,
            configuration = ContainerConfiguration(productTilePolicy = ProductTilePolicy(badges = policy)),
            productArea = ProductArea.PRODUCT_TILE,
            tiles = tiles,
        )
    }
}
