package com.faire.carts.actions

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.brands.BrandEvent
import com.faire.carts.CartSetting.ENABLE_CART_DATA_FETCHER_PRODUCER_GRAPH_260102
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.IMAGE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.localization.StringTranslator
import com.faire.proto.carts.GetAbandonedBrandCartNudgeV3Response
import com.faire.proto.carts.GetAbandonedBrandCartNudgeV3Response.BrandCartNudge.BrandCartPromoState
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.Image
import com.faire.proto.data.ProductOption
import com.faire.ratelimit.DynamoRateLimiterTester
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetAbandonedBrandNudgeV3WithProducersTest : GetAbandonedBrandNudgeV3Test(useProducers = true)

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetAbandonedBrandNudgeV3WithoutProducersTest : GetAbandonedBrandNudgeV3Test(useProducers = false)

@TagProductArea(ProductArea.CART)
internal abstract class GetAbandonedBrandNudgeV3Test(
    val useProducers: Boolean,
) {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var dynamoRateLimiterTester: DynamoRateLimiterTester

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var stringTranslator: StringTranslator

    private lateinit var brand1: BrandEvent
    private lateinit var brand1Product1: ProductEvent
    private lateinit var brand1Product2: ProductEvent
    private lateinit var brand1ProductOption1: ProductOptionEvent
    private lateinit var brand1ProductOption2: ProductOptionEvent
    private lateinit var brand2: BrandEvent
    private lateinit var brand2Product: ProductEvent
    private lateinit var brand2ProductOption: ProductOptionEvent
    private lateinit var retailerUserTester: RetailerUserTester

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_CART_DATA_FETCHER_PRODUCER_GRAPH_260102, useProducers)

        dynamoRateLimiterTester.createRateLimitTable()
        brand1 = testSetupHelper.createBrand(
            profileImage = generateImage("https://brand1.jpg"),
            firstOrderMinimumAmountCents = 99_00,
            reorderMinimumAmountCents = 66_00,
        )
        brand1Product1 = testSetupHelper.publishProduct(
            brandToken = brand1.token,
            unitMultiplier = 1L,
            imageToken = Token.generate(),
        )
        brand1ProductOption1 = testSetupHelper.createProductOption(
            productToken = brand1Product1.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(50_00L, USD),
                    retailPrice = moneyOf(100_00L, USD),
                ),
            ),
        )
        brand1Product2 = testSetupHelper.publishProduct(
            brandToken = brand1.token,
            unitMultiplier = 1L,
            imageToken = Token.generate(),
        )
        brand1ProductOption2 = testSetupHelper.createProductOption(
            productToken = brand1Product2.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(20_00L, USD),
                    retailPrice = moneyOf(40_00L, USD),
                ),
            ),
        )
        brand2 = testSetupHelper.createBrand(
            profileImage = generateImage("https://brand2.jpg"),
            firstOrderMinimumAmountCents = 44_00,
            reorderMinimumAmountCents = 22_00,
        )
        brand2Product = testSetupHelper.publishProduct(
            brandToken = brand2.token,
            unitMultiplier = 1L,
            imageToken = Token.generate(),
        )
        brand2ProductOption = testSetupHelper.createProductOption(
            productToken = brand2Product.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(50_00L, USD),
                    retailPrice = moneyOf(100_00L, USD),
                ),
            ),
        )
        retailerUserTester = retailerUserTesterFactory.create()
    }

    @Test
    fun `fetching abandoned brand cart nudge returns brand cart nudge with correct fields`() {
        val cartToken = retailerUserTester.cartToken

        // the response should be empty since there is no abandoned cart for a new retailer
        assertThat(retailerUserTester.getAbandonedBrandCartNudgeV3(cartToken).brandCartNudge).isNull()

        retailerUserTester.addToCart(brand1Product1, brand1ProductOption1, 10L)

        with(retailerUserTester.getAbandonedBrandCartNudgeV3(cartToken).brandCartNudge!!) {
            assertThat(brandToken).isEqualTo(brand1.token.id)
            assertThat(name).isEqualTo(brand1.name)
            assertThat(title).isEqualTo(
                stringTranslator.get("cart.abandoned_brand_cart_nudge.brand_cart_title.above_minimum"),
            )
            // 10 * 50_00L
            assertThat(total).isEqualToUSD(500_00L)
            assertThat(minimum).isEqualToUSD(99_00L)
            // 99_00L - (10 * 50_00L)
            assertThat(amountBelowMinimum).isEqualToUSD(-401_00L)
            assertThat(cartSize).isEqualTo(1)
            assertThat(promotionDescription).isNull()
            assertThat(brandAvatarImage?.url).isEqualTo("https://brand1.jpg")
            assertThat(cartItemImages.single().url).isEqualTo(brand1Product1.bestImage!!.url)
            assertThat(showTopShopBadge).isFalse()
            assertThat(promoState).isEqualTo(BrandCartPromoState.NO_PROMO)
        }
    }

    @Test
    fun `Saved for later brand cart should not be fetched`() {
        val cartToken = retailerUserTester.cartToken
        retailerUserTester.updateCart(
            request = UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand1.token.id,
                        items = listOf(
                            UpdateCartRequestV2.CartItemForUpdate(
                                productOptionToken = brand1ProductOption1.token.id,
                                quantity = 10L,
                            ),
                        ),
                        savedForLater = true,
                    ),
                ),
            ),
        )

        assertThat(retailerUserTester.getAbandonedBrandCartNudgeV3(cartToken).brandCartNudge).isNull()
    }

    @Test
    fun `Checked out brand cart should not be fetched`() {
        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 10L,
                ),
            ),
        )

        assertThat(retailerUserTester.getAbandonedBrandCartNudgeV3(retailerUserTester.cartToken).brandCartNudge!!.brandToken)
            .isEqualTo(brand1.token.id)

        retailerUserTester.checkoutCart(listOf(brand1.token))

        assertThat(retailerUserTester.getAbandonedBrandCartNudgeV3(retailerUserTester.cartToken).brandCartNudge).isNull()
    }

    @Test
    fun `Empty brand cart should not be fetched`() {
        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 10L,
                ),
            ),
        )

        assertThat(retailerUserTester.getAbandonedBrandCartNudgeV3(retailerUserTester.cartToken).brandCartNudge!!.brandToken)
            .isEqualTo(brand1.token.id)

        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 0L,
                ),
            ),
        )

        assertThat(retailerUserTester.getAbandonedBrandCartNudgeV3(retailerUserTester.cartToken).brandCartNudge).isNull()
    }

    @Test
    fun `Nudged brand cart should not be nudged until the a new brand cart update`() {
        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 10L,
                ),
            ),
        )
        val cartToken = retailerUserTester.cartToken

        assertThat(retailerUserTester.getAbandonedBrandCartNudgeV3(cartToken).brandCartNudge!!.brandToken)
            .isEqualTo(brand1.token.id)
        assertThat(retailerUserTester.acknowledgeBrandCartNudged(cartToken, brand1.token).brandToken)
            .isEqualTo(brand1.token.id)

        clock.advance(8, TimeUnit.DAYS)

        // we should get empty response because the brand cart has been acknowledged nudged
        assertThat(retailerUserTester.getAbandonedBrandCartNudgeV3(cartToken).brandCartNudge).isNull()

        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 10L,
                ),
            ),
        )

        // we should get brand1 again, because the brand cart has been updated after last nudged
        assertThat(retailerUserTester.getAbandonedBrandCartNudgeV3(cartToken).brandCartNudge!!.brandToken)
            .isEqualTo(brand1.token.id)
    }

    @Test
    fun `Fetching next brand cart after the previous brand cart is nudged`() {
        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 10L,
                ),
            ),
        )
        clock.advance(1, TimeUnit.HOURS)
        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand2ProductOption.token.id,
                    quantity = 10L,
                ),
            ),
        )
        val cartToken = retailerUserTester.cartToken

        // brand 2 should be fetched because it is updated later
        assertThat(retailerUserTester.getAbandonedBrandCartNudgeV3(cartToken).brandCartNudge!!.brandToken)
            .isEqualTo(brand2.token.id)

        assertThat(retailerUserTester.acknowledgeBrandCartNudged(cartToken, brand2.token).brandToken)
            .isEqualTo(brand2.token.id)

        clock.advance(8, TimeUnit.DAYS)

        // brand 1 should be fetched because brand 2 is acknowledged nudged
        assertThat(retailerUserTester.getAbandonedBrandCartNudgeV3(cartToken).brandCartNudge!!.brandToken)
            .isEqualTo(brand1.token.id)

        assertThat(retailerUserTester.acknowledgeBrandCartNudged(cartToken, brand1.token).brandToken)
            .isEqualTo(brand1.token.id)

        clock.advance(8, TimeUnit.DAYS)

        // We should get empty response now, because both brand carts are acknowledged nudged
        assertThat(retailerUserTester.getAbandonedBrandCartNudgeV3(cartToken).brandCartNudge).isNull()
    }

    @Test
    fun `Rate limiting for brand carts - for each retailer 1 nudge per 7 days`() {
        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 1L,
                ),
            ),
        )
        val cartToken = retailerUserTester.cartToken

        assertThat(retailerUserTester.getAbandonedBrandCartNudgeV3(cartToken).brandCartNudge!!.brandToken)
            .isEqualTo(brand1.token.id)

        assertThat(retailerUserTester.acknowledgeBrandCartNudged(cartToken, brand1.token).brandToken)
            .isEqualTo(brand1.token.id)

        clock.advance(4, TimeUnit.DAYS)

        // new abandonment so it can be nudged again
        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 2L,
                ),
            ),
        )

        // rate limited since only 4 hrs passed
        assertThat(retailerUserTester.getAbandonedBrandCartNudgeV3(cartToken).brandCartNudge).isNull()

        clock.advance(4, TimeUnit.DAYS)

        // we can get the nudge again, because 8 days passed
        assertThat(retailerUserTester.acknowledgeBrandCartNudged(cartToken, brand1.token).brandToken)
            .isEqualTo(brand1.token.id)
    }

    @Test
    fun `Rate limiting is applied to each retailer and other retailers won't be effected`() {
        retailerUserTester.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 1L,
                ),
            ),
        )
        val cartToken = retailerUserTester.cartToken

        assertThat(retailerUserTester.getAbandonedBrandCartNudgeV3(cartToken).brandCartNudge!!.brandToken)
            .isEqualTo(brand1.token.id)
        assertThat(retailerUserTester.acknowledgeBrandCartNudged(cartToken, brand1.token).brandToken)
            .isEqualTo(brand1.token.id)
        assertThat(retailerUserTester.getAbandonedBrandCartNudgeV3(cartToken).brandCartNudge).isNull()

        val retailerUserTester2 = retailerUserTesterFactory.create()
        retailerUserTester2.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 1L,
                ),
            ),
        )
        val cartToken2 = retailerUserTester2.cartToken
        assertThat(retailerUserTester2.getAbandonedBrandCartNudgeV3(cartToken2).brandCartNudge!!.brandToken)
            .isEqualTo(brand1.token.id)
    }

    @Test
    fun `Users without permission to place order should get nudged`() {
        val retailerOwnerUser = retailerUserTesterFactory.create()
        val subUser = retailerUserTesterFactory.createSubUser(
            retailerToken = retailerOwnerUser.retailerToken,
            cartToken = retailerOwnerUser.cartToken,
        )

        retailerOwnerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1ProductOption1.token.id,
                    quantity = 1L,
                ),
            ),
        )

        val cartToken = retailerOwnerUser.cartToken

        assertThat(subUser.getAbandonedBrandCartNudgeV3(cartToken).brandCartNudge!!.brandToken)
            .isEqualTo(brand1.token.id)
        assertThat(retailerOwnerUser.getAbandonedBrandCartNudgeV3(cartToken).brandCartNudge!!.brandToken)
            .isEqualTo(brand1.token.id)
    }

    @Test
    fun `non-replicated retailer returns empty response`() {
        val retailerOwnerUser = retailerUserTesterFactory.create(skipRetailerPersistence = true)
        val cartToken = retailerOwnerUser.getCart().token!!.toToken<CART>()

        assertThat(retailerOwnerUser.getAbandonedBrandCartNudgeV3(cartToken))
            .isEqualTo(GetAbandonedBrandCartNudgeV3Response())
    }

    private fun generateImage(imageName: String): Image {
        return Image(
            token = Token.generate<IMAGE>().id,
            url = imageName,
        )
    }
}
