package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.proto.data.Image
import com.faire.proto.data.OrderItem
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class LayoutBuyItAgainRecommenderServiceTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var buyItAgainRecommenderService: BuyItAgainRecommenderService

    @Test
    fun `test buy it again recommender service only considers delivered products`() {
        val brand = testSetupHelper.createBrand()
        val deliveredProduct = testSetupHelper.createProductForBrand(brand.token)
        val deliveredOption = testSetupHelper.createProductOption(productToken = deliveredProduct.token, brandToken = brand.token)
        val nonDeliveredProduct = testSetupHelper.createProductForBrand(brand.token)
        val nonDeliveredOption = testSetupHelper.createProductOption(productToken = nonDeliveredProduct.token, brandToken = brand.token)
        val retailer = testSetupHelper.createRetailer()

        assertThat(
            buyItAgainRecommenderService.hasProductTokensForBrandWithOrderHistory(
                retailerToken = retailer.token,
                brandToken = brand.token,
            ),
        ).isFalse()

        // Create non-delivered order item - should not be considered
        testSetupHelper.createOrderItemEvent(
            retailerToken = retailer.token,
            productToken = nonDeliveredProduct.token,
            productOptionToken = nonDeliveredOption.token,
            brandToken = brand.token,
            state = OrderItem.State.WAITING_ON_ORDER,
        )

        assertThat(
            buyItAgainRecommenderService.hasProductTokensForBrandWithOrderHistory(
                retailerToken = retailer.token,
                brandToken = brand.token,
            ),
        ).isFalse()

        // Create delivered order item - should be considered
        testSetupHelper.createOrderItemEvent(
            retailerToken = retailer.token,
            productToken = deliveredProduct.token,
            productOptionToken = deliveredOption.token,
            brandToken = brand.token,
            state = OrderItem.State.DELIVERED,
        )

        assertThat(
            buyItAgainRecommenderService.hasProductTokensForBrandWithOrderHistory(
                retailerToken = retailer.token,
                brandToken = brand.token,
            ),
        ).isTrue()
    }

    @Test
    fun `previously ordered summary counts distinct delivered products for the brand`() {
        val brand = testSetupHelper.createBrand()
        val retailer = testSetupHelper.createRetailer()

        assertThat(
            buyItAgainRecommenderService.getPreviouslyOrderedSummary(
                retailerToken = retailer.token,
                brandToken = brand.token,
            ).productCount,
        ).isEqualTo(0L)

        // Two distinct delivered products from the brand -> both counted.
        repeat(2) {
            val product = testSetupHelper.createProductForBrand(brand.token)
            val option = testSetupHelper.createProductOption(productToken = product.token, brandToken = brand.token)
            testSetupHelper.createOrderItemEvent(
                retailerToken = retailer.token,
                productToken = product.token,
                productOptionToken = option.token,
                brandToken = brand.token,
                state = OrderItem.State.DELIVERED,
            )
        }

        // A non-delivered order item -> not counted.
        val pendingProduct = testSetupHelper.createProductForBrand(brand.token)
        val pendingOption = testSetupHelper.createProductOption(productToken = pendingProduct.token, brandToken = brand.token)
        testSetupHelper.createOrderItemEvent(
            retailerToken = retailer.token,
            productToken = pendingProduct.token,
            productOptionToken = pendingOption.token,
            brandToken = brand.token,
            state = OrderItem.State.WAITING_ON_ORDER,
        )

        assertThat(
            buyItAgainRecommenderService.getPreviouslyOrderedSummary(
                retailerToken = retailer.token,
                brandToken = brand.token,
            ).productCount,
        ).isEqualTo(2L)
    }

    @Test
    fun `previously ordered summary returns the most recently purchased product's image`() {
        val brand = testSetupHelper.createBrand()
        val retailer = testSetupHelper.createRetailer()

        val olderImageToken = Token.generate<IMAGE>()
        val newerImageToken = Token.generate<IMAGE>()
        val olderOrderedAt = DateTime.parse("2024-01-01T00:00:00Z")
        val newerOrderedAt = olderOrderedAt.plusDays(1)

        // Order the older product first, then a newer one; the newer purchase should win.
        seedDeliveredProduct(brand.token, retailer.token, olderImageToken, orderedAt = olderOrderedAt)
        seedDeliveredProduct(brand.token, retailer.token, newerImageToken, orderedAt = newerOrderedAt)

        val summary = buyItAgainRecommenderService.getPreviouslyOrderedSummary(
            retailerToken = retailer.token,
            brandToken = brand.token,
        )

        assertThat(summary.productCount).isEqualTo(2L)
        assertThat(summary.mostRecentlyPurchasedImage?.token).isEqualTo(newerImageToken.id)
    }

    private fun seedDeliveredProduct(
        brandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>,
        imageToken: Token<IMAGE>,
        orderedAt: DateTime,
    ) {
        val product = testSetupHelper.createProductForBrand(
            brandToken,
            images = listOf(Image(token = imageToken.id, type = Image.Type.PRODUCT, url = "https://cdn.faire.com/${imageToken.id}", width = 100L, height = 100L)),
        )
        val option = testSetupHelper.createProductOption(productToken = product.token, brandToken = brandToken)
        testSetupHelper.createOrderItemEvent(
            retailerToken = retailerToken,
            productToken = product.token,
            productOptionToken = option.token,
            brandToken = brandToken,
            state = OrderItem.State.DELIVERED,
            now = orderedAt,
        )
    }
}
