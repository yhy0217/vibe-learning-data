package com.faire.carts.actions

import com.faire.badges.BadgeTestUtils
import com.faire.badges.GuidepostSetting.SHOPIFY_BESTSELLER_ENABLED_260131
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getSingleCartItem
import com.faire.carts.retailers.RetailerUserTester
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.proto.badges.Badge.BadgeType.BRAND_BESTSELLER
import com.faire.proto.badges.Badge.BadgeType.FAIRE_BESTSELLER
import com.faire.proto.badges.Badge.BadgeType.NEW_BADGE
import com.faire.proto.badges.Badge.BadgeType.SHOPIFY_BESTSELLER
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BADGES)
internal class GetCartApiV2GuidepostsTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var badgeTestUtils: BadgeTestUtils

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Test
    fun `product badge is returned to user`() {
        val brand = testSetupHelper.createBrand()
        val retailerUser = retailerUserTesterFactory.create()

        val productToken = createProductAndAddToCart(retailerUser, brand.token)
        clock.advance(45, TimeUnit.DAYS)

        badgeTestUtils.putBadgesInDynamoDb(mapOf(productToken to listOf(BRAND_BESTSELLER)))

        val returnedBadge = retailerUser.getCart().getSingleCartItem().badgeList!!.badges.single()
        assertThat(returnedBadge.type).isEqualTo(BRAND_BESTSELLER)
    }

    @Test
    fun `product badge priority is respected in cart service`() {
        val brand = testSetupHelper.createBrand()
        val retailerUser = retailerUserTesterFactory.create()
        val productToken = createProductAndAddToCart(retailerUser, brand.token)

        badgeTestUtils.putBadgesInDynamoDb(mapOf(productToken to listOf(BRAND_BESTSELLER)))

        val returnedBadge = retailerUser.getCart().getSingleCartItem().badgeList!!.badges.single()
        assertThat(returnedBadge.type).isEqualTo(NEW_BADGE)
    }

    @Test
    fun `shopify bestseller badge is shown in cart items when experiment is enabled`() {
        val brand = testSetupHelper.createBrand()
        val retailerUser = retailerUserTesterFactory.create()
        val productToken = createProductAndAddToCart(retailerUser, brand.token)

        clock.advance(45, TimeUnit.DAYS)

        badgeTestUtils.putBadgesInDynamoDb(mapOf(productToken to listOf(SHOPIFY_BESTSELLER)))

        val returnedBadge = retailerUser.getCart().getSingleCartItem().badgeList!!.badges.single()
        assertThat(returnedBadge.type).isEqualTo(SHOPIFY_BESTSELLER)
        assertThat(returnedBadge.displayToUser).isTrue()
    }

    @Test
    fun `shopify bestseller badge is hidden in cart items when experiment is disabled`() {
        val brand = testSetupHelper.createBrand()
        val retailerUser = retailerUserTesterFactory.create()
        val productToken = createProductAndAddToCart(retailerUser, brand.token)

        settingsMutator.writeSingleValue(SHOPIFY_BESTSELLER_ENABLED_260131, false)
        badgeTestUtils.putBadgesInDynamoDb(mapOf(productToken to listOf(SHOPIFY_BESTSELLER)))

        val cartItem = retailerUser.getCart().getSingleCartItem()
        val shopifyBadge = cartItem.badgeList!!.badges.singleOrNull { it.type == SHOPIFY_BESTSELLER }

        // Badge is fetched but displayToUser is false, so it gets filtered out by BadgeListFilter
        assertThat(shopifyBadge).isNull()
    }

    @Test
    fun `shopify bestseller badge has lower priority than faire bestseller in cart`() {
        val brand = testSetupHelper.createBrand()
        val retailerUser = retailerUserTesterFactory.create()
        val productToken = createProductAndAddToCart(retailerUser, brand.token)

        clock.advance(45, TimeUnit.DAYS)
        badgeTestUtils.putBadgesInDynamoDb(mapOf(productToken to listOf(FAIRE_BESTSELLER, SHOPIFY_BESTSELLER)))

        val returnedBadge = retailerUser.getCart().getSingleCartItem().badgeList!!.badges.single()
        // FAIRE_BESTSELLER has higher priority (4) than SHOPIFY_BESTSELLER (3)
        assertThat(returnedBadge.type).isEqualTo(FAIRE_BESTSELLER)
    }

    @Test
    fun `shopify bestseller badge has higher priority than brand bestseller in cart`() {
        val brand = testSetupHelper.createBrand()
        val retailerUser = retailerUserTesterFactory.create()
        val productToken = createProductAndAddToCart(retailerUser, brand.token)

        clock.advance(45, TimeUnit.DAYS)
        badgeTestUtils.putBadgesInDynamoDb(mapOf(productToken to listOf(BRAND_BESTSELLER, SHOPIFY_BESTSELLER)))

        val returnedBadge = retailerUser.getCart().getSingleCartItem().badgeList!!.badges.single()
        // SHOPIFY_BESTSELLER has higher priority (3) than BRAND_BESTSELLER (1)
        assertThat(returnedBadge.type).isEqualTo(SHOPIFY_BESTSELLER)
    }

    @Test
    fun `new badge is shown when shopify bestseller badge is present but experiment disabled`() {
        val brand = testSetupHelper.createBrand()
        val retailerUser = retailerUserTesterFactory.create()
        val productToken = createProductAndAddToCart(retailerUser, brand.token)

        settingsMutator.writeSingleValue(SHOPIFY_BESTSELLER_ENABLED_260131, false)
        badgeTestUtils.putBadgesInDynamoDb(mapOf(productToken to listOf(SHOPIFY_BESTSELLER)))

        val returnedBadge = retailerUser.getCart().getSingleCartItem().badgeList!!.badges.single()
        // When SHOPIFY_BESTSELLER is disabled, NEW_BADGE should show since product is new (< 30 days)
        assertThat(returnedBadge.type).isEqualTo(NEW_BADGE)
    }

    @Test
    fun `shopify bestseller badge is in allowed badge types for cart`() {
        val brand = testSetupHelper.createBrand()
        val retailerUser = retailerUserTesterFactory.create()
        val productToken = createProductAndAddToCart(retailerUser, brand.token)

        clock.advance(45, TimeUnit.DAYS)
        // Add both SHOPIFY_BESTSELLER and BRAND_BESTSELLER to verify SHOPIFY is in allowed types
        badgeTestUtils.putBadgesInDynamoDb(mapOf(productToken to listOf(SHOPIFY_BESTSELLER, BRAND_BESTSELLER)))

        val returnedBadge = retailerUser.getCart().getSingleCartItem().badgeList!!.badges.single()
        // Since SHOPIFY_BESTSELLER has higher priority than BRAND_BESTSELLER, it should appear
        // This verifies that SHOPIFY_BESTSELLER is in the allowed badge types for cart items
        assertThat(returnedBadge.type).isEqualTo(SHOPIFY_BESTSELLER)
        assertThat(returnedBadge.displayToUser).isTrue()
    }

    private fun createProductAndAddToCart(
        retailer: RetailerUserTester,
        brandToken: Token<TokenType.BRAND>,
    ): Token<PRODUCT> {
        val product = testSetupHelper.publishProduct(brandToken = brandToken, firstPurchasableAt = clock.currentDateTime())
        val productOption = testSetupHelper.createProductOption(product.token)

        retailer.addToCart(product, productOption)

        return product.token
    }
}
