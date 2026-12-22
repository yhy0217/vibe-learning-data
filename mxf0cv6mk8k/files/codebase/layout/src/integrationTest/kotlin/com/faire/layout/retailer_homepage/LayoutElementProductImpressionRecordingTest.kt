package com.faire.layout.retailer_homepage

import com.faire.catalogs.products.ProductEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.events.ImpressionTester
import com.faire.inference.features.FakeStreamingFeatureStoreServiceClient
import com.faire.layout.LayoutHomeFeedSettings.HOMEPAGE_RECENTLY_VIEWED_LAST_K_VISIT_XP_261022
import com.faire.layout.OnClickEventNames.RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponents
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.inference.streaming.ProductForStreamingClickedProduct
import com.faire.proto.inference.streaming.StreamingClickedProduct
import com.faire.proto.rfc3339.Timestamp
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
@MiskTest(startService = true)
internal class LayoutElementProductImpressionRecordingTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var streamingFeatureStoreServiceClient: FakeStreamingFeatureStoreServiceClient

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(HOMEPAGE_RECENTLY_VIEWED_LAST_K_VISIT_XP_261022, false)
        retailerUser = retailerUserTesterFactory.create()
        setUpSimpleHomepageContent()
    }

    @Test
    fun `impression request is recorded`() {
        retailerUser.getHomepageSDUIViewLayout()

        assertThat(impressionTester.getImpressionRequests()).hasSize(1)
    }

    @Test
    fun `basic product-level fields are correct`() {
        val homepageComponents = retailerUser.getHomepageSDUIViewLayout().getComponents()
        val recentlyViewedProductTiles = homepageComponents.single {
            it.loggingData!!.componentName == RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN
        }.carouselComponent!!.tiles

        val impressions = impressionTester.getProductImpressions()
        assertThat(impressions).hasSize(recentlyViewedProductTiles.size)
        assertThat(impressions.map { it.productToken })
            .containsExactlyElementsOf(recentlyViewedProductTiles.map { it.loggingData!!.instanceIdentifier })
    }

    @Test
    fun `promoted is empty`() {
        retailerUser.getHomepageSDUIViewLayout().getComponents()

        assertThat(impressionTester.getProductImpressions()).allMatch { it.promotedBy.isEmpty() }
    }

    @Test
    fun `request Id is consistent`() {
        val homepageResponse = retailerUser.getHomepageSDUIViewLayout()
        val requestId = homepageResponse.loggingData!!.requestId
        assertThat(requestId).isNotNull()
        assertThat(impressionTester.getProductImpressions()).allMatch { it.requestId == requestId }
    }

    @Test
    fun `path is correct`() {
        retailerUser.getHomepageSDUIViewLayout()

        val requestImpression = impressionTester.getImpressionRequests().single()
        assertThat(requestImpression.path).isEqualTo("/retailer-homepage")

        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions).allMatch { it.path == "/retailer-homepage/$RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN" }
    }

    private fun setUpSimpleHomepageContent() {
        val recentlyViewedProducts: List<ProductEvent> = List(3) {
            testSetupHelper.createProductForBrand(testSetupHelper.createBrand().token)
        }
        streamingFeatureStoreServiceClient.setClickedProducts(
            recentlyViewedProducts.map { product ->
                StreamingClickedProduct(
                    product = ProductForStreamingClickedProduct(
                        productToken = product.token.id,
                        taxonomyTypeToken = product.taxonomyTypeToken?.id,
                    ),
                    timestamp = Timestamp(clock.currentTimeSeconds()),
                )
            },
        )
    }
}
