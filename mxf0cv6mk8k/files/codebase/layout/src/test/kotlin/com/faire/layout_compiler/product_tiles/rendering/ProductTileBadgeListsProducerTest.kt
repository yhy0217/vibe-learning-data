package com.faire.layout_compiler.product_tiles.rendering

import com.faire.badges.BadgeCreatedCounterMetric
import com.faire.badges.policy.BadgeCandidates
import com.faire.badges.policy.BadgePolicy
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.layout.product_tiles.container.ContainerConfiguration
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.policy.ProductTilePolicy
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.proto.badges.Badge
import com.faire.proto.badges.Badge.BadgeType.FAIRE_BESTSELLER
import com.faire.proto.badges.Badge.BadgeType.NEW_BADGE
import com.faire.proto.badges.Badge.BadgeType.SHOWROOM
import com.faire.proto.badges.BadgeList
import com.faire.scope.LegacyRenderingConfig
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductTileBadgeListsProducerTest {
    private val productToken = Token.generate<PRODUCT>()
    private val otherProductToken = Token.generate<PRODUCT>()
    private val evaluateKey = ContainerKey(LegacyRenderingConfig.EVALUATE.name)
    private val discoverKey = ContainerKey(LegacyRenderingConfig.DISCOVER.name)
    private val noBadgesKey = ContainerKey("NoBadges")
    private val evaluatePolicy = BadgePolicy.fromLegacy(LegacyRenderingConfig.EVALUATE)
    private val discoverPolicy = BadgePolicy.fromLegacy(LegacyRenderingConfig.DISCOVER)
    private val newBadge = Badge(
        type = NEW_BADGE,
        priority = 1,
        displayToUser = true,
        xpSettings = listOf("NEW_BADGE_XP"),
    )
    private val hiddenBestsellerBadge = Badge(
        type = FAIRE_BESTSELLER,
        priority = 2,
        displayToUser = false,
        xpSettings = listOf("BESTSELLER_XP"),
    )
    private val showroomBadge = Badge(type = SHOWROOM, priority = 3, displayToUser = true)
    private val candidates = BadgeCandidates(listOf(newBadge, hiddenBestsellerBadge, showroomBadge))
    private val producer = ProductTileBadgeListsProducer()

    @Test
    fun `keeps selected badges that are not displayed to the user for logging`() {
        val badgeLists = produce(mapOf(evaluateKey to evaluatePolicy))

        assertThat(badgeLists).isEqualTo(
            mapOf(
                evaluateKey to mapOf(
                    impressionId(productToken) to BadgeList(
                        badges = listOf(hiddenBestsellerBadge, newBadge),
                        badgeXpSettings = listOf("BESTSELLER_XP", "NEW_BADGE_XP"),
                    ),
                ),
            ),
        )
    }

    @Test
    fun `selects from each container's own policy`() {
        val badgeLists = produce(mapOf(discoverKey to discoverPolicy, noBadgesKey to BadgePolicy.NONE))

        assertThat(badgeLists.getValue(discoverKey).getValue(impressionId(productToken))!!.badges)
            .containsExactly(showroomBadge, hiddenBestsellerBadge, newBadge.copy(displayToUser = false))
        assertThat(badgeLists.getValue(noBadgesKey))
            .containsExactly(entry(impressionId(productToken), BadgeList(badges = listOf(), badgeXpSettings = listOf())))
    }

    @Test
    fun `keys badge lists by each tile's impression id and leaves tiles without candidates empty`() {
        val containers = containers(
            mapOf(evaluateKey to evaluatePolicy),
            tiles = listOf(tile(productToken), tile(otherProductToken), tile(productToken, impressionId = "imp_repeat")),
        )

        val badgeLists = producer.produces(
            badgeCandidates = Result.success(mapOf(productToken to candidates)),
            containers = containers,
            tiles = containers.mapValues { (_, container) -> container.tiles },
        )

        val selectedBadges = listOf(hiddenBestsellerBadge, newBadge)
        assertThat(badgeLists.getValue(evaluateKey).mapValues { (_, badgeList) -> badgeList?.badges })
            .containsExactly(
                entry(impressionId(productToken), selectedBadges),
                entry(impressionId(otherProductToken), null),
                entry("imp_repeat", selectedBadges),
            )
    }

    @Test
    fun `isolates badge selection for a container with missing configuration`() {
        val tiles = listOf(tile(productToken))
        val badgeLists = producer.produces(
            badgeCandidates = Result.success(mapOf(productToken to candidates)),
            containers = containers(mapOf(discoverKey to discoverPolicy), tiles = tiles),
            tiles = mapOf(evaluateKey to tiles, discoverKey to tiles),
        )

        assertThat(badgeLists).containsOnlyKeys(discoverKey)
    }

    @Test
    fun `returns no badge lists if the shared candidate lookup fails`() {
        val tiles = listOf(tile(productToken))
        val badgeLists = producer.produces(
            badgeCandidates = Result.failure(IllegalStateException("Badge lookup failed")),
            containers = containers(mapOf(evaluateKey to evaluatePolicy), tiles = tiles),
            tiles = mapOf(evaluateKey to tiles),
        )

        assertThat(badgeLists).isEmpty()
    }

    @Test
    fun `records badge_created once per selected badge per container without a request scope`() {
        produce(mapOf(evaluateKey to evaluatePolicy, discoverKey to discoverPolicy, noBadgesKey to BadgePolicy.NONE))

        assertThatMetric(BadgeCreatedCounterMetric)
            .withLabels(BadgeCreatedCounterMetric.Labels.BADGE_TYPE withValue FAIRE_BESTSELLER)
            .hasCountOf(2)
        assertThatMetric(BadgeCreatedCounterMetric)
            .withLabels(BadgeCreatedCounterMetric.Labels.BADGE_TYPE withValue NEW_BADGE)
            .hasCountOf(2)
        assertThatMetric(BadgeCreatedCounterMetric)
            .withLabels(BadgeCreatedCounterMetric.Labels.BADGE_TYPE withValue SHOWROOM)
            .hasCountOf(1)
    }

    private fun produce(policies: Map<ContainerKey, BadgePolicy>): Map<ContainerKey, Map<String, BadgeList?>> {
        val containers = containers(policies, tiles = listOf(tile(productToken)))
        return producer.produces(
            badgeCandidates = Result.success(mapOf(productToken to candidates)),
            containers = containers,
            tiles = containers.mapValues { (_, container) -> container.tiles },
        )
    }

    private fun containers(
        policies: Map<ContainerKey, BadgePolicy>,
        tiles: List<ProductTileData>,
    ): Map<ContainerKey, ProductTileContainerData> {
        return policies.mapValues { (key, policy) ->
            ProductTileContainerData(
                containerKey = key,
                configuration = ContainerConfiguration(productTilePolicy = ProductTilePolicy(badges = policy)),
                productArea = ProductArea.PRODUCT_TILE,
                tiles = tiles,
            )
        }
    }

    private fun tile(token: Token<PRODUCT>, impressionId: String = impressionId(token)): ProductTileData {
        return ProductTileData(product = ProductTileData.Product(token = token.id, impressionId = impressionId))
    }

    private fun impressionId(token: Token<PRODUCT>): String {
        return "imp_${token.id}"
    }
}
