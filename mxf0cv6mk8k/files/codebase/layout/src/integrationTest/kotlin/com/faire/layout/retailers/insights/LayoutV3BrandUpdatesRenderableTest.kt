package com.faire.layout.retailers.insights

import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.events.ImpressionTester
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.retailer.BrandUpdatesSortBy
import com.faire.proto.retailer.RetailerBrandInsight.InsightType
import com.faire.proto.retailer.RetailerBrandUpdatesRequest
import com.faire.retailers.insights.RetailerBrandInsightContent.NewProductsContent
import com.faire.settings.SettingsMutator
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration

@MiskTest(startService = true)
@TagProductArea(ProductArea.INSIGHTS_UPDATES_HUB)
internal class LayoutV3BrandUpdatesRenderableTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settings: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Test
    fun `updates switch tile representations without changing selection or impression tracking`() {
        val retailer = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val products = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        testSetupHelper.createRetailerBrandFollow(retailerToken = retailer.token, brandToken = brand.token)
        testSetupHelper.createRetailerBrandInsight(
            retailerToken = retailer.token,
            brandToken = brand.token,
            type = InsightType.NEW_PRODUCTS,
            content = gson.toJson(NewProductsContent(productTokens = products.mapToSet { it.token })),
        )
        clock.advance(Duration.ofSeconds(1))
        val request = RetailerBrandUpdatesRequest()
        settings.writeSingleValue(ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_MY_BRANDS_UPDATES_261118, false)
        val legacy = retailer.getBrandUpdates(request, BrandUpdatesSortBy.RECENCY)
        val legacyCard = legacy.brandUpdateInformationList.single()
        assertThat(legacyCard.productTiles.map { it.product!!.token })
            .containsExactlyInAnyOrderElementsOf(products.map { it.token.id })
        assertThat(legacyCard.renderableProductTiles).isEmpty()
        impressionTester.clear()

        settings.writeSingleValue(ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_MY_BRANDS_UPDATES_261118, true)
        val response = retailer.getBrandUpdates(request, BrandUpdatesSortBy.RECENCY)
        val card = response.brandUpdateInformationList.single()

        with(card) {
            assertThat(productTiles).isEmpty()
            assertThat(renderableProductTiles.map { it.metadata!!.productToken })
                .containsExactlyElementsOf(legacyCard.productTiles.map { it.product!!.token })
            assertThat(cardInformation).isEqualTo(legacyCard.cardInformation)
            assertThat(insightTokens).isEqualTo(legacyCard.insightTokens)
        }
        assertThat(response.nextPageCursor).isEqualTo(legacy.nextPageCursor)
        assertThat(impressionTester.getProductImpressions().map { it.impressionId })
            .containsExactlyInAnyOrderElementsOf(card.renderableProductTiles.map { it.metadata!!.loggingMetadata!!.impressionId })
        assertThat(impressionTester.getProductImpressions()).allSatisfy { impression ->
            with(impression) {
                assertThat(requestId).isEqualTo(response.requestId)
                assertThat(path).isEqualTo("/api/insights/updates")
                assertThat(productSurfaceContainer).isEqualTo(ProductSurfaceContainer.BRAND_UPDATES_PRODUCTS)
                assertThat(productContainerVariant).isEqualTo(ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY)
            }
        }
    }
}
