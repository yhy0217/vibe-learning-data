package com.faire.layout.actions.cart

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.CartRecommendationSetting.CART_PAGE_REORDER_CAROUSEL_API_ENABLED_260624
import com.faire.layout.CartRecommendationSetting.CART_PAGE_REORDER_CAROUSEL_ENABLED_260407
import com.faire.layout.CartRecommendationSetting.CART_PAGE_REORDER_CAROUSEL_REORDER_LOOKBACK_DAYS
import com.faire.layout.OnClickEventNames.CART_PAGE_REORDER_PRODUCTS_ASSIGNMENT
import com.faire.layout.OnClickEventNames.CHECKOUT_BRAND_REORDER_PRODUCTS
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponentByName
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.OrderItem
import com.faire.proto.data.ViewLayout
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
@MiskTest(startService = true)
internal class GetLayoutV3ActionCartDetailsTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: Clock

    private lateinit var retailerUserTester: RetailerUserTester

    @BeforeEach
    fun setUp() {
        retailerUserTester = retailerUserTesterFactory.create()
        settingsMutator.writeSingleValue(CART_PAGE_REORDER_CAROUSEL_REORDER_LOOKBACK_DAYS, 0)
        settingsMutator.writeSingleValue(CART_PAGE_REORDER_CAROUSEL_API_ENABLED_260624, true)
    }

    @Test
    fun `returns empty ViewLayout when retailer has no matching purchase history`() {
        // The modern recommender is online and runs on the request thread on every call; with no
        // rows in retailer_purchased_products for this (retailer, brand), filtering drops below
        // the min-products threshold and the producer DAG produces no components.
        val brandToken = Token.generate<BRAND>()
        val result = retailerUserTester.getCartDetails(brandToken)
        assertThat(result).isEqualTo(ViewLayout())
    }

    @Test
    fun `returns empty ViewLayout when API killswitch is disabled`() {
        settingsMutator.writeSingleValue(CART_PAGE_REORDER_CAROUSEL_API_ENABLED_260624, false)
        val brand = testSetupHelper.createBrand()
        val product1 = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val product2 = testSetupHelper.createProductForBrand(brandToken = brand.token)
        publishOrderItemEvent(brand.token, product1.token, OrderItem.State.DELIVERED)
        publishOrderItemEvent(brand.token, product2.token, OrderItem.State.DELIVERED)

        val result = retailerUserTester.getCartDetails(brand.token)

        assertThat(result).isEqualTo(ViewLayout())
    }

    @Test
    fun `returns assignment spacer without carousel when experiment is control and products are eligible`() {
        settingsMutator.writeSingleValue(CART_PAGE_REORDER_CAROUSEL_ENABLED_260407, false)
        val brand = testSetupHelper.createBrand()
        val product1 = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val product2 = testSetupHelper.createProductForBrand(brandToken = brand.token)
        publishOrderItemEvent(brand.token, product1.token, OrderItem.State.DELIVERED)
        publishOrderItemEvent(brand.token, product2.token, OrderItem.State.DELIVERED)

        val viewLayout = retailerUserTester.getCartDetails(brand.token)

        assertThat(viewLayout.getComponentByName(CHECKOUT_BRAND_REORDER_PRODUCTS)).isNull()
        val assignmentSpacer = viewLayout.getComponentByName(CART_PAGE_REORDER_PRODUCTS_ASSIGNMENT)
        assertThat(assignmentSpacer).isNotNull()
        assertThat(assignmentSpacer!!.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(CART_PAGE_REORDER_CAROUSEL_ENABLED_260407.name)
    }

    @Test
    fun `stamps the Brand Cart display page type and the brand token as the view instance identifier`() {
        val brand = testSetupHelper.createBrand()
        val product1 = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val product2 = testSetupHelper.createProductForBrand(brandToken = brand.token)
        publishOrderItemEvent(brand.token, product1.token, OrderItem.State.DELIVERED)
        publishOrderItemEvent(brand.token, product2.token, OrderItem.State.DELIVERED)

        val loggingData = retailerUserTester.getCartDetails(brand.token).loggingData

        assertThat(loggingData!!.viewDisplayPage).isEqualTo(DisplayPageType.CHECKOUT_BRAND_PAGE)
        assertThat(loggingData.viewInstanceIdentifier).isEqualTo(brand.token.id)
    }

    private fun publishOrderItemEvent(
        brandToken: Token<BRAND>,
        productToken: com.faire.common.Token<com.faire.common.TokenType.PRODUCT>,
        state: OrderItem.State,
    ) {
        testSetupHelper.createOrderItemEvent(
            retailerToken = retailerUserTester.token,
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            state = state,
            now = clock.currentDateTime(),
        )
    }
}
