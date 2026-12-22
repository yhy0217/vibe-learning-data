package com.faire.layout_compiler.product_tiles.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class LayoutBadgesServiceProductsProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var badgesServiceProductsProducer: BadgesServiceProductsProducer

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `layoutBadgesServiceProductsProducer produces a LayoutBadgesServiceProducts correctly`() {
        val brand = testSetupHelper.createBrand()
        val firstPurchasableAt = clock.currentDateTime().plusDays(1)
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            createProductOption = false,
            firstPurchasableAt = firstPurchasableAt,
        )

        val badgeProduct = badgesServiceProductsProducer.produce(
            initialProducts = listOf(testSetupHelper.getLayoutProduct(product)),
            productsByRenderingConfig = mapOf(
                LegacyRenderingConfig.DISCOVER to listOf(product.token),
            ),
        ).values.single()

        with(badgeProduct.single()) {
            assertThat(token).isEqualTo(product.token)
            assertThat(this.firstPurchasableAt).isEqualTo(firstPurchasableAt)
            assertThat(brandToken).isEqualTo(brand.token)
        }
    }
}
