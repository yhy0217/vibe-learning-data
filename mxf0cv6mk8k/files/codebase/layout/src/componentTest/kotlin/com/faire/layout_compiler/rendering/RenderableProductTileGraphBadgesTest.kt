package com.faire.layout_compiler.rendering

import com.faire.badges.BadgeConfig
import com.faire.badges.FakeBadgesModule
import com.faire.badges.FakeBadgesService
import com.faire.badges.GuidepostSetting
import com.faire.badges.GuidepostSetting.DEBUG_BADGES_ENABLED
import com.faire.badges.policy.BadgePolicy
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.localization.ActionScopedLocaleKeyModule
import com.faire.core.localization.TestActionScopedCurrencyLocaleKeyModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.layout.product_tiles.container.ContainerConfiguration
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.policy.ProductTilePolicy
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.localization.NoopStringTranslatorModule
import com.faire.proto.badges.Badge.BadgeType
import com.faire.proto.badges.Badge.BadgeType.FAIRE_BESTSELLER
import com.faire.proto.badges.Badge.BadgeType.NEW_BADGE
import com.faire.proto.data.BasicUser
import com.faire.settings.FakeSettings
import com.faire.settings.SettingsMutator
import com.faire.test.DefaultFaireTestModule
import com.faire.webserver.TestActionScopedUrlBindingModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test

private val CONTAINER_KEY = ContainerKey("BadgedProducts")

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class RenderableProductTileGraphBadgesTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(DefaultFaireTestModule(enableParallelDeserializer = false))
            install(ActionScopedRequestInformationModule)
            install(TestActionScopedUrlBindingModule)
            install(TestSessionDataProviderModule())
            install(ActionScopedLocaleKeyModule())
            install(TestActionScopedCurrencyLocaleKeyModule())
            install(FakeSettings.createModule(definitions = setOf(GuidepostSetting)))
            install(FakeBadgesModule)
            install(NoopStringTranslatorModule)
            install(LayoutRenderingModule)
        }
    }

    @Inject private lateinit var graph: RenderableProductTileGraph
    @Inject private lateinit var sessionDataProvider: TestSessionDataProvider
    @Inject private lateinit var badgesService: FakeBadgesService
    @Inject private lateinit var settingsMutator: SettingsMutator

    @AfterEach
    fun tearDown() {
        sessionDataProvider.remove()
        badgesService.reset()
    }

    @Test
    fun `keeps rendered and logged badges aligned with their tiles after truncation`() {
        sessionDataProvider.setLoggedOutUser()
        val visibleBadgeProduct = Token.generate<PRODUCT>()
        val hiddenBadgeProduct = Token.generate<PRODUCT>()
        val truncatedProduct = Token.generate<PRODUCT>()
        badgesService.setBadgeTypes(visibleBadgeProduct, listOf(NEW_BADGE))
        badgesService.setBadgeConfigs(hiddenBadgeProduct, listOf(BadgeConfig(type = FAIRE_BESTSELLER, displayToUser = false)))
        badgesService.setBadgeTypes(truncatedProduct, listOf(FAIRE_BESTSELLER))
        val container = container(listOf(visibleBadgeProduct, hiddenBadgeProduct, truncatedProduct), maxTilesToShow = 2)

        val renderedTiles = render(container)

        assertThat(renderedTiles.map { it.tile.metadata!!.productToken })
            .containsExactly(visibleBadgeProduct.id, hiddenBadgeProduct.id)
        with(renderedTiles[0]) {
            assertThat(tile.badges!!.badges.map { it.analyticsString }).containsExactly(NEW_BADGE.name)
            assertThat(loggedBadges()).containsExactly(NEW_BADGE to true)
        }
        with(renderedTiles[1]) {
            assertThat(tile.badges).isNull()
            assertThat(loggedBadges()).containsExactly(FAIRE_BESTSELLER to false)
        }
    }

    @Test
    fun `only shows hidden badges when debug is enabled during employee impersonation`() {
        val retailer = BasicUser(
            token = Token.generate<USER>().id,
            retailerToken = Token.generate<RETAILER>().id,
        )
        val productToken = Token.generate<PRODUCT>()
        badgesService.setBadgeConfigs(productToken, listOf(BadgeConfig(type = FAIRE_BESTSELLER, displayToUser = false)))
        val container = container(listOf(productToken))

        settingsMutator.writeSingleValue(DEBUG_BADGES_ENABLED, false)
        sessionDataProvider.set(retailer, isEmployeeImpersonating = true)
        val disabledTile = render(container).single()

        settingsMutator.writeSingleValue(DEBUG_BADGES_ENABLED, true)
        sessionDataProvider.set(retailer)
        val shopperTile = render(container).single()

        sessionDataProvider.set(retailer, isEmployeeImpersonating = true)
        val debugTile = render(container).single()

        assertThat(disabledTile.tile.badges).isNull()
        assertThat(shopperTile.tile.badges).isNull()
        with(debugTile) {
            assertThat(tile.badges!!.badges.map { it.analyticsString }).containsExactly(FAIRE_BESTSELLER.name)
            assertThat(loggedBadges()).containsExactly(FAIRE_BESTSELLER to false)
        }
    }

    private fun render(container: ProductTileContainerData): List<RenderedProductTile> {
        return graph.produce(
            containers = mapOf(container.containerKey to container),
            brandsByToken = mapOf(),
            retrievalAndRankingDebugInfo = mapOf(),
        ).getValue(container.containerKey)
    }

    private fun container(productTokens: List<Token<PRODUCT>>, maxTilesToShow: Int? = null): ProductTileContainerData {
        val brandToken = Token.generate<BRAND>()
        return ProductTileContainerData(
            containerKey = CONTAINER_KEY,
            configuration = ContainerConfiguration(
                productTilePolicy = ProductTilePolicy(badges = BadgePolicy.EVALUATE),
                maxTilesToShow = maxTilesToShow,
            ),
            productArea = ProductArea.PRODUCT_TILE,
            tiles = productTokens.map { productToken ->
                ProductTileData(
                    product = ProductTileData.Product(
                        token = productToken.id,
                        impressionId = "imp_${productToken.id}",
                        brandToken = brandToken.id,
                    ),
                )
            },
        )
    }
}

private fun RenderedProductTile.loggedBadges(): List<Pair<BadgeType?, Boolean?>> {
    return loggingData.badges.map { it.type to it.displayToUser }
}
