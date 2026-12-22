package com.faire.carts.availability

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.context_panel.CartContextPanelDataFetcher
import com.faire.carts.retailers.RetailerUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartContextPanelOutOfStockFilterTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var cartContextPanelDataFetcher: CartContextPanelDataFetcher

    @Inject
    private lateinit var outOfStockCartItemTestSetup: OutOfStockCartItemTestSetup

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        val setup = outOfStockCartItemTestSetup.create()

        retailerUser = setup.retailerUser
        brand = setup.brand
    }

    @Test
    @RunJobs
    fun `context panel excludes OOS items when toggle is on`() {
        val cartProductData = retailerUser.inSession {
            cartContextPanelDataFetcher.fetchProductData(
                brandToken = brand.token,
                retailerToken = retailerUser.retailerToken,
                localeKey = LocaleKey.ENGLISH,
            )
        }

        assertThat(cartProductData.products).isEmpty()
    }
}
