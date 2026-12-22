package com.faire.layout.badges

import com.faire.badges.BadgesService
import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.badges.Badge.BadgeType
import com.faire.proto.data.OrderItem
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BADGES)
internal class LayoutPreviouslyOrderedBadgeFetcherTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var layoutPreviouslyOrderedBadgeFetcher: LayoutPreviouslyOrderedBadgeFetcher

    @Inject
    private lateinit var badgesService: BadgesService

    @Inject
    private lateinit var clock: TestClock

    private lateinit var retailerUserTester: RetailerUserTester

    private lateinit var brand: BrandEvent
    private lateinit var orderedProduct: ProductEvent
    private lateinit var unorderedProduct: ProductEvent

    @BeforeEach
    fun setup() {
        retailerUserTester = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        orderedProduct = testSetupHelper.createProductForBrand(brand.token)
        retailerUserTester.orderProduct(orderedProduct.token, brand.token)
        unorderedProduct = testSetupHelper.createProductForBrand(brand.token)

        clock.advance(45, timeUnit = TimeUnit.DAYS)
    }

    @Test
    fun `show badge in supported scopes`() {
        val badgeServiceProducts = listOf(orderedProduct.toBadgeServiceProduct())
        retailerUserTester.inSession {
            val result = badgesService.getBadgesForProducts(
                products = badgeServiceProducts,
                renderingConfig = LegacyRenderingConfig.EVALUATE,
            ).getValue(orderedProduct.token.id).badges
            assertThat(result.single().type).isEqualTo(BadgeType.PREVIOUSLY_ORDERED)
        }
    }

    @Test
    fun `do not show badge in unsupported scopes`() {
        val badgeServiceProducts = listOf(orderedProduct.toBadgeServiceProduct())
        retailerUserTester.inSession {
            val result = badgesService.getBadgesForProducts(
                products = badgeServiceProducts,
                renderingConfig = LegacyRenderingConfig.DISCOVER,
            ).getValue(orderedProduct.token.id).badges
            assertThat(result).isEmpty()
        }
    }

    @Test
    fun `do not show badge for unordered products`() {
        val badgeServiceProducts = setOf(unorderedProduct.toBadgeServiceProduct())
        retailerUserTester.inSession {
            val result = layoutPreviouslyOrderedBadgeFetcher.fetch(badgeServiceProducts)
            assertThat(result.getValue(unorderedProduct.token)).isEmpty()
        }
    }

    @Test
    fun `do not show badge for non-delivered products`() {
        val nonDeliveredProduct = testSetupHelper.createProductForBrand(brand.token)
        val option = testSetupHelper.createProductOption(productToken = nonDeliveredProduct.token, brandToken = brand.token)

        // Create non-delivered order item - should not show badge since query filters to delivered only
        testSetupHelper.createOrderItemEvent(
            retailerToken = retailerUserTester.token,
            productToken = nonDeliveredProduct.token,
            productOptionToken = option.token,
            brandToken = brand.token,
            state = OrderItem.State.WAITING_ON_ORDER,
        )

        val badgeServiceProducts = setOf(nonDeliveredProduct.toBadgeServiceProduct())
        retailerUserTester.inSession {
            val result = layoutPreviouslyOrderedBadgeFetcher.fetch(badgeServiceProducts)
            assertThat(result.getValue(nonDeliveredProduct.token)).isEmpty()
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
