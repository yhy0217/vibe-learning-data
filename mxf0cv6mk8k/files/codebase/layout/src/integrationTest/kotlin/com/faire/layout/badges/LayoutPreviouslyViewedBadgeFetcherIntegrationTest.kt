package com.faire.layout.badges

import com.faire.badges.BadgesService
import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.inference.features.FakeStreamingFeatureStoreServiceClient
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.badges.Badge.BadgeType
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.inference.streaming.ProductForStreamingClickedProduct
import com.faire.proto.inference.streaming.StreamingClickedProduct
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BADGES)
internal class LayoutPreviouslyViewedBadgeFetcherIntegrationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var layoutPreviouslyViewedBadgeFetcher: LayoutPreviouslyViewedBadgeFetcher

    @Inject
    private lateinit var badgesService: BadgesService

    @Inject
    private lateinit var streamingFeatureStoreServiceClient: FakeStreamingFeatureStoreServiceClient

    private lateinit var retailerUserTester: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var viewedProduct: ProductEvent
    private lateinit var unviewedProduct: ProductEvent

    @BeforeEach
    fun setup() {
        retailerUserTester = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        viewedProduct = testSetupHelper.createProductForBrand(brand.token)
        unviewedProduct = testSetupHelper.createProductForBrand(brand.token)

        streamingFeatureStoreServiceClient.setClickedProducts(
            listOf(
                StreamingClickedProduct(
                    product = ProductForStreamingClickedProduct(
                        productToken = viewedProduct.token.toString(),
                    ),
                ),
            ),
        )
    }

    @Test
    fun `show badge in DISCOVER_MISSION scope for viewed product`() {
        val badgeServiceProducts = listOf(viewedProduct.toBadgeServiceProduct())
        retailerUserTester.inSession {
            val badge = badgesService.getBadgesForProducts(
                products = badgeServiceProducts,
                renderingConfig = LegacyRenderingConfig.DISCOVER_MISSION,
            ).getValue(viewedProduct.token.id).badges.single { it.type == BadgeType.MISSION_PREVIOUSLY_VIEWED }
            assertThat(badge.style?.textColor).isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY_INVERSE)
            assertThat(badge.style?.backgroundColor).isEqualTo(ColorTokenKey.CORE_ICON_PRIMARY)
        }
    }

    @Test
    fun `show shorter badge text on mobile and tablet for viewed product`() {
        val badgeServiceProducts = listOf(viewedProduct.toBadgeServiceProduct())
        retailerUserTester.inSession {
            val badge = badgesService.getBadgesForProducts(
                products = badgeServiceProducts,
                renderingConfig = LegacyRenderingConfig.DISCOVER_MISSION,
            ).getValue(viewedProduct.token.id).badges.single { it.type == BadgeType.MISSION_PREVIOUSLY_VIEWED }
            assertThat(badge.style?.responsiveBadgeMessage?.mobileAndAbove).isEqualTo("Viewed")
            assertThat(badge.style?.responsiveBadgeMessage?.tabletAndAbove).isNull()
            assertThat(badge.style?.responsiveBadgeMessage?.desktopAndAbove).isEqualTo("Previously viewed")
        }
    }

    @Test
    fun `do not show badge in DISCOVER scope`() {
        val badgeServiceProducts = listOf(viewedProduct.toBadgeServiceProduct())
        retailerUserTester.inSession {
            val result = badgesService.getBadgesForProducts(
                products = badgeServiceProducts,
                renderingConfig = LegacyRenderingConfig.DISCOVER,
            ).getValue(viewedProduct.token.id).badges
            assertThat(result.map { it.type }).doesNotContain(BadgeType.MISSION_PREVIOUSLY_VIEWED)
        }
    }

    @Test
    fun `do not show badge for unviewed products`() {
        val badgeServiceProducts = setOf(unviewedProduct.toBadgeServiceProduct())
        retailerUserTester.inSession {
            val result = layoutPreviouslyViewedBadgeFetcher.fetch(
                products = badgeServiceProducts,
            )
            assertThat(result.getValue(unviewedProduct.token)).isEmpty()
        }
    }

    private fun ProductEvent.toBadgeServiceProduct(): BadgesService.Product {
        return BadgesService.Product(
            token = this.token,
            brandToken = this.brandToken,
            firstPurchasableAt = this.firstPurchasableAt,
            isShowroomBrandApparelProduct = false,
            isNewBrand = BadgesService.Product.BrandAge.UNKNOWN,
            taxonomyTypeToken = this.taxonomyTypeToken,
        )
    }
}
