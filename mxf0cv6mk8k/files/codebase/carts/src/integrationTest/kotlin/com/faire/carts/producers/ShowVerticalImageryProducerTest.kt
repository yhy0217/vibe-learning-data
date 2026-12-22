package com.faire.carts.producers

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.test.asserts.containsExactly
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class ShowVerticalImageryProducerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var showVerticalImageryProducer: ShowVerticalImageryProducer

    @Test
    fun `produces returns empty map for brands without shop preferences`() {
        val brand1 = testSetupHelper.createBrand()
        val brand2 = testSetupHelper.createBrand()

        assertThat(showVerticalImageryProducer.produces(setOf(brand1.token, brand2.token))).isEmpty()
    }

    @Test
    fun `produces returns correct values for brands with shop preferences`() {
        val brand1 = testSetupHelper.createBrand()
        val brand2 = testSetupHelper.createBrand()
        val brand3 = testSetupHelper.createBrand()

        // Set up shop preferences for brand1 with shouldShowVerticalImagery = true
        testSetupHelper.updateShopPreferences(
            brandToken = brand1.token,
            hidePreorderableProducts = false,
            shouldShowVerticalImagery = true,
        )

        // Set up shop preferences for brand2 with shouldShowVerticalImagery = false
        testSetupHelper.updateShopPreferences(
            brandToken = brand2.token,
            hidePreorderableProducts = false,
            shouldShowVerticalImagery = false,
        )

        // brand3 will not have preferences, so should not appear in results

        val brandTokens = setOf(brand1.token, brand2.token, brand3.token)
        val result = showVerticalImageryProducer.produces(brandTokens)

        assertThat(result).containsExactly(
            brand1.token to true,
            brand2.token to false,
        )
    }

    @Test
    fun `producer returns empty map for empty input`() {
        val brand = testSetupHelper.createBrand()
        testSetupHelper.updateShopPreferences(
            brandToken = brand.token,
            hidePreorderableProducts = false,
            shouldShowVerticalImagery = true,
        )
        assertThat(showVerticalImageryProducer.produces(setOf())).isEmpty()
    }
}
