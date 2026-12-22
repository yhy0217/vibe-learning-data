package com.faire.layout.homepage

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.carouselProductTokens
import com.faire.layout.getComponentByName
import com.faire.layout.homepage.CriticalRestocksSduiRecommender.Companion.CAROUSEL_COMPONENT_NAME
import com.faire.layout.users.AdminUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929
import com.faire.products.AdminDelistedProductEvent
import com.faire.proto.data.OrderItem
import com.faire.proto.product_delisting.DelistedProduct.Reason.MISPRICED_RESOLD_PRODUCT
import com.faire.recommendations.data_providers.CrEarlyCandidates
import com.faire.recommendations.data_providers.CrEarlyCandidatesDynamoBackedDataProvider
import com.faire.recommendations.data_providers.CrEarlyProduct
import com.faire.settings.SettingsMutator
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
@MiskTest(startService = true)
internal class CriticalRestocksSduiRecommenderIntegrationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var crEarlyCandidatesProvider: CrEarlyCandidatesDynamoBackedDataProvider

    @Inject
    private lateinit var faireDynamoDBClient: FakeFaireDynamoDBClient

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @BeforeEach
    fun setUp() {
        faireDynamoDBClient.createTableForProvider(crEarlyCandidatesProvider)
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929, false)
    }

    @Test
    fun `homepage renders the critical restocks carousel ranked by due score, without delisted products`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val brandByProduct = alternatingBrandProducts(brand.token)
        val products = brandByProduct.keys.toList()
        val delisted = testSetupHelper.createProductForBrand(brand.token).token
        for ((product, brandToken) in brandByProduct + (delisted to brand.token)) {
            order(retailerUser.token, product, brandToken)
        }
        val dueFinals = products.mapIndexed { index, product -> product to 0.3 - index * 0.01 } + (delisted to 0.9)
        crEarlyCandidatesProvider.putItem(
            retailerUser.token,
            CrEarlyCandidates(
                products = dueFinals.associate { (token, dueFinal) ->
                    token to CrEarlyProduct(brandByProduct[token] ?: brand.token, dueFinal)
                },
                brands = mapOf(),
                computedAt = clock.currentDateTime().minusHours(6),
            ),
        )

        eventBus.simulatePublish(
            AdminDelistedProductEvent(
                version = 0L,
                brandToken = brand.token,
                productToken = delisted,
                delistedAt = clock.currentDateTime().minusDays(1),
                relistedAt = null,
                delistReason = MISPRICED_RESOLD_PRODUCT,
                delistComment = null,
                relistComment = null,
                delistedByUserToken = Token.generate(),
                relistedByUserToken = null,
                reportingPartyToken = null,
            ),
        )

        val carousel = retailerUser.getHomepageSDUIViewLayout().getComponentByName(CAROUSEL_COMPONENT_NAME)!!

        assertThat(carousel.carouselProductTokens()).isEqualTo(products.map { it.id })
    }

    @Test
    fun `returnDebugInfo attaches ranking debug info for an impersonating employee and omits it for a plain retailer`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brandByProduct = alternatingBrandProducts(testSetupHelper.createBrand().token)
        val products = brandByProduct.keys.toList()
        for ((product, brandToken) in brandByProduct) {
            order(retailerUser.token, product, brandToken)
        }
        crEarlyCandidatesProvider.putItem(
            retailerUser.token,
            CrEarlyCandidates(
                products = products.mapIndexed { index, product ->
                    product to CrEarlyProduct(brandByProduct.getValue(product), 0.3 - index * 0.01)
                }.toMap(),
                brands = mapOf(),
                computedAt = clock.currentDateTime().minusHours(6),
            ),
        )

        val impersonatedCarousel = adminUserTesterFactory.create()
            .impersonateRetailer(retailerUser)
            .getHomepageSDUIViewLayout(returnDebugInfo = true)
            .getComponentByName(CAROUSEL_COMPONENT_NAME)!!
        val impersonatedTiles = impersonatedCarousel.carouselComponent!!.tiles.mapNotNull { it.productTile?.product }
        assertThat(impersonatedTiles).hasSize(products.size)
        assertThat(impersonatedTiles.map { it.retrievalAndRankingDebugInfo }).doesNotContainNull()

        val retailerCarousel = retailerUser
            .getHomepageSDUIViewLayout(returnDebugInfo = true)
            .getComponentByName(CAROUSEL_COMPONENT_NAME)!!
        val retailerTiles = retailerCarousel.carouselComponent!!.tiles.mapNotNull { it.productTile?.product }
        assertThat(retailerTiles).hasSize(products.size)
        assertThat(retailerTiles.map { it.retrievalAndRankingDebugInfo }).containsOnlyNulls()
    }

    private fun alternatingBrandProducts(firstBrand: Token<BRAND>): Map<Token<PRODUCT>, Token<BRAND>> {
        val brands = listOf(firstBrand, testSetupHelper.createBrand().token)
        return List(7) { index ->
            val brand = brands[index % 2]
            testSetupHelper.createProductForBrand(brand).token to brand
        }.toMap()
    }

    private fun order(retailerToken: Token<RETAILER>, productToken: Token<PRODUCT>, brandToken: Token<BRAND>) {
        val option = testSetupHelper.createProductOption(productToken = productToken, brandToken = brandToken)
        testSetupHelper.createOrderItemEvent(
            retailerToken = retailerToken,
            productToken = productToken,
            productOptionToken = option.token,
            brandToken = brandToken,
            now = clock.currentDateTime().minusDays(10),
            state = OrderItem.State.DELIVERED,
        )
    }
}
