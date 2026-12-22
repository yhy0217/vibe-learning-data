package com.faire.layout.cart

import com.faire.brand.createShopPreferences
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.CartRecommendationSetting.CART_PAGE_REORDER_CAROUSEL_API_ENABLED_260624
import com.faire.layout.CartRecommendationSetting.CART_PAGE_REORDER_CAROUSEL_ENABLED_260407
import com.faire.layout.CartRecommendationSetting.CART_PAGE_REORDER_CAROUSEL_MIN_PRODUCTS
import com.faire.layout.CartRecommendationSetting.CART_PAGE_REORDER_CAROUSEL_REORDER_LOOKBACK_DAYS
import com.faire.layout.OnClickEventNames.CART_PAGE_REORDER_PRODUCTS_ASSIGNMENT
import com.faire.layout.OnClickEventNames.CHECKOUT_BRAND_REORDER_PRODUCTS
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.carouselProductTokens
import com.faire.layout.getComponentByName
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.CarouselStyle.LoopBehavior
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.OrderItem
import com.faire.proto.data.Product
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.logging.ProductSurfaceContainer.CHECKOUT_BRAND_REORDER_PRODUCTS as CHECKOUT_BRAND_REORDER_PRODUCTS_SURFACE_CONTAINER

/**
 * End-to-end coverage for [CartDetailsPageReorderSduiProducerRecommender] running through
 * the cart-details compiler.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
internal class CartDetailsPageReorderSduiProducerRecommenderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory
    @Inject private lateinit var testSetupHelper: TestSetupHelper
    @Inject private lateinit var settingsMutator: SettingsMutator
    @Inject private lateinit var clock: Clock
    @Inject private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
        settingsMutator.writeSingleValue(CART_PAGE_REORDER_CAROUSEL_REORDER_LOOKBACK_DAYS, 0)
        settingsMutator.writeSingleValue(CART_PAGE_REORDER_CAROUSEL_API_ENABLED_260624, true)
        settingsMutator.writeSingleValue(CART_PAGE_REORDER_CAROUSEL_ENABLED_260407, true)
        settingsMutator.writeSingleValue(SDUI_SLATE_CAROUSEL_261006, false)
    }

    private fun carouselTokens(brandToken: Token<BRAND>): List<String> =
        retailerUser.getCartDetails(brandToken)
            .getComponentByName(CHECKOUT_BRAND_REORDER_PRODUCTS)
            ?.carouselProductTokens()
            .orEmpty()

    @Test
    fun `produces reorder carousel`() {
        val brand = testSetupHelper.createBrand()
        val product1 = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val product2 = testSetupHelper.createProductForBrand(brandToken = brand.token)
        publishOrderItemEvent(brand.token, product1.token, OrderItem.State.DELIVERED)
        publishOrderItemEvent(brand.token, product2.token, OrderItem.State.DELIVERED)

        assertThat(carouselTokens(brand.token))
            .containsExactlyInAnyOrder(product1.token.id, product2.token.id)

        val carousel = retailerUser.getCartDetails(brand.token).getComponentByName(CHECKOUT_BRAND_REORDER_PRODUCTS)
        assertThat(carousel!!.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(SDUI_SLATE_CAROUSEL_261006.name, CART_PAGE_REORDER_CAROUSEL_ENABLED_260407.name)
        assertThat(carousel.style?.contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
        with(carousel.carouselComponent!!.style!!) {
            assertThat(loopBehavior).isEqualTo(LoopBehavior.NO_LOOP)
        }
        assertThat(carousel.loggingData?.componentContainerDefinition?.productContainerDefinition?.productSurfaceContainer)
            .isEqualTo(CHECKOUT_BRAND_REORDER_PRODUCTS_SURFACE_CONTAINER)
    }

    @Test
    fun `no purchase history returns no carousel`() {
        val brand = testSetupHelper.createBrand()
        testSetupHelper.createProductForBrand(brandToken = brand.token)

        val viewLayout = retailerUser.getCartDetails(brand.token)

        assertThat(viewLayout.getComponentByName(CHECKOUT_BRAND_REORDER_PRODUCTS)).isNull()
    }

    @Test
    fun `sets show vertical imagery from brand preference`() {
        val brand = testSetupHelper.createBrand()
        val verticalImageryBrand = testSetupHelper.createBrand()
        serviceEventFixture.createShopPreferences(verticalImageryBrand.token, shouldShowVerticalImage = true)

        for (b in listOf(brand, verticalImageryBrand)) {
            val product1 = testSetupHelper.createProductForBrand(brandToken = b.token)
            val product2 = testSetupHelper.createProductForBrand(brandToken = b.token)
            publishOrderItemEvent(b.token, product1.token, OrderItem.State.DELIVERED)
            publishOrderItemEvent(b.token, product2.token, OrderItem.State.DELIVERED)
        }

        val carousel = retailerUser.getCartDetails(brand.token).getComponentByName(CHECKOUT_BRAND_REORDER_PRODUCTS)
        assertThat(carousel!!.carouselComponent!!.tiles).allSatisfy { tile ->
            assertThat(tile.productTile!!.product!!.imageOrientation)
                .isNotEqualTo(LeanProductTile.ImageOrientation.PORTRAIT)
        }

        val verticalCarousel = retailerUser.getCartDetails(verticalImageryBrand.token)
            .getComponentByName(CHECKOUT_BRAND_REORDER_PRODUCTS)
        assertThat(verticalCarousel!!.carouselComponent!!.tiles).allSatisfy { tile ->
            assertThat(tile.productTile!!.product!!.imageOrientation)
                .isEqualTo(LeanProductTile.ImageOrientation.PORTRAIT)
        }
    }

    /**
     * Regression test for the reorder carousel serving a stale (offline-cached) vertical-imagery
     * preference: proves the preference is read live at online update time, not baked in during
     * offline generation.
     */
    @Test
    fun `reflects brand preference set after offline generation`() {
        val brand = testSetupHelper.createBrand()
        val product1 = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val product2 = testSetupHelper.createProductForBrand(brandToken = brand.token)
        publishOrderItemEvent(brand.token, product1.token, OrderItem.State.DELIVERED)
        publishOrderItemEvent(brand.token, product2.token, OrderItem.State.DELIVERED)

        // First request: generate() caches the carousel before the preference exists.
        val firstCarousel = retailerUser.getCartDetails(brand.token).getComponentByName(CHECKOUT_BRAND_REORDER_PRODUCTS)
        assertThat(firstCarousel!!.carouselComponent!!.tiles).allSatisfy { tile ->
            assertThat(tile.productTile!!.product!!.imageOrientation)
                .isNotEqualTo(LeanProductTile.ImageOrientation.PORTRAIT)
        }

        // Preference set AFTER offline generation.
        serviceEventFixture.createShopPreferences(brand.token, shouldShowVerticalImage = true)

        // update() must reflect the current preference rather than the offline-cached snapshot.
        val secondCarousel = retailerUser.getCartDetails(brand.token).getComponentByName(CHECKOUT_BRAND_REORDER_PRODUCTS)
        assertThat(secondCarousel!!.carouselComponent!!.tiles).allSatisfy { tile ->
            assertThat(tile.productTile!!.product!!.imageOrientation)
                .isEqualTo(LeanProductTile.ImageOrientation.PORTRAIT)
        }
    }

    @Test
    fun `control user gets assignment spacer without carousel`() {
        settingsMutator.writeSingleValue(CART_PAGE_REORDER_CAROUSEL_ENABLED_260407, false)
        val brand = testSetupHelper.createBrand()
        val product1 = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val product2 = testSetupHelper.createProductForBrand(brandToken = brand.token)
        publishOrderItemEvent(brand.token, product1.token, OrderItem.State.DELIVERED)
        publishOrderItemEvent(brand.token, product2.token, OrderItem.State.DELIVERED)

        val viewLayout = retailerUser.getCartDetails(brand.token)

        assertThat(viewLayout.getComponentByName(CHECKOUT_BRAND_REORDER_PRODUCTS)).isNull()
        val assignmentSpacer = viewLayout.getComponentByName(CART_PAGE_REORDER_PRODUCTS_ASSIGNMENT)
        assertThat(assignmentSpacer).isNotNull()
        assertThat(assignmentSpacer!!.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(CART_PAGE_REORDER_CAROUSEL_ENABLED_260407.name)
    }

    @Test
    fun `returns no carousel when fewer than minimum eligible products`() {
        settingsMutator.writeSingleValue(CART_PAGE_REORDER_CAROUSEL_MIN_PRODUCTS, 3)
        val brand = testSetupHelper.createBrand()
        val product1 = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val product2 = testSetupHelper.createProductForBrand(brandToken = brand.token)
        publishOrderItemEvent(brand.token, product1.token, OrderItem.State.DELIVERED)
        publishOrderItemEvent(brand.token, product2.token, OrderItem.State.DELIVERED)

        val carousel = retailerUser.getCartDetails(brand.token).getComponentByName(CHECKOUT_BRAND_REORDER_PRODUCTS)

        assertThat(carousel).isNull()
    }

    @Test
    fun `excludes products not in ORDERED state`() {
        val brand = testSetupHelper.createBrand()
        val ordered1 = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val ordered2 = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val pending = testSetupHelper.createProductForBrand(brandToken = brand.token)
        publishOrderItemEvent(brand.token, ordered1.token, OrderItem.State.DELIVERED)
        publishOrderItemEvent(brand.token, ordered2.token, OrderItem.State.DELIVERED)
        publishOrderItemEvent(brand.token, pending.token, OrderItem.State.WAITING_ON_ORDER)

        assertThat(carouselTokens(brand.token))
            .containsExactlyInAnyOrder(ordered1.token.id, ordered2.token.id)
            .doesNotContain(pending.token.id)
    }

    @Test
    fun `excludes products from other brands`() {
        val brand1 = testSetupHelper.createBrand()
        val brand2 = testSetupHelper.createBrand()
        val brand1Product1 = testSetupHelper.createProductForBrand(brandToken = brand1.token)
        val brand1Product2 = testSetupHelper.createProductForBrand(brandToken = brand1.token)
        val brand2Product = testSetupHelper.createProductForBrand(brandToken = brand2.token)
        publishOrderItemEvent(brand1.token, brand1Product1.token, OrderItem.State.DELIVERED)
        publishOrderItemEvent(brand1.token, brand1Product2.token, OrderItem.State.DELIVERED)
        publishOrderItemEvent(brand2.token, brand2Product.token, OrderItem.State.DELIVERED)

        assertThat(carouselTokens(brand1.token))
            .containsExactlyInAnyOrder(brand1Product1.token.id, brand1Product2.token.id)
            .doesNotContain(brand2Product.token.id)
    }

    @Test
    fun `excludes unpublished products`() {
        val brand = testSetupHelper.createBrand()
        val published1 = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val published2 = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val unpublished = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            lifecycleState = Product.LifecycleState.UNPUBLISHED,
        )
        publishOrderItemEvent(brand.token, published1.token, OrderItem.State.DELIVERED)
        publishOrderItemEvent(brand.token, published2.token, OrderItem.State.DELIVERED)
        publishOrderItemEvent(brand.token, unpublished.token, OrderItem.State.DELIVERED)

        assertThat(carouselTokens(brand.token))
            .containsExactlyInAnyOrder(published1.token.id, published2.token.id)
            .doesNotContain(unpublished.token.id)
    }

    @Test
    fun `live cart filter excludes product added to cart after offline generation`() {
        settingsMutator.writeSingleValue(CART_PAGE_REORDER_CAROUSEL_MIN_PRODUCTS, 1)
        val brand = testSetupHelper.createBrand()
        val productInCart = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val product2 = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val product3 = testSetupHelper.createProductForBrand(brandToken = brand.token)
        publishOrderItemEvent(brand.token, productInCart.token, OrderItem.State.DELIVERED)
        publishOrderItemEvent(brand.token, product2.token, OrderItem.State.DELIVERED)
        publishOrderItemEvent(brand.token, product3.token, OrderItem.State.DELIVERED)

        // First request: generate() caches all three products (no cart filter).
        assertThat(carouselTokens(brand.token))
            .containsExactlyInAnyOrder(productInCart.token.id, product2.token.id, product3.token.id)

        // Cart item added AFTER offline generation.
        val cartToken = retailerUser.getRetailer().activeCartToken!!.toToken<CART>()
        seedCartItem(cartToken = cartToken, brandToken = brand.token, productToken = productInCart.token)

        // Second request: update() applies live filter — in-cart product must be absent.
        assertThat(carouselTokens(brand.token))
            .doesNotContain(productInCart.token.id)
            .containsExactlyInAnyOrder(product2.token.id, product3.token.id)
    }

    @Test
    fun `drops carousel online when cart filtering reduces count below minimum`() {
        settingsMutator.writeSingleValue(CART_PAGE_REORDER_CAROUSEL_MIN_PRODUCTS, 2)
        val brand = testSetupHelper.createBrand()
        val product1 = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val product2 = testSetupHelper.createProductForBrand(brandToken = brand.token)
        publishOrderItemEvent(brand.token, product1.token, OrderItem.State.DELIVERED)
        publishOrderItemEvent(brand.token, product2.token, OrderItem.State.DELIVERED)

        val cartToken = retailerUser.getRetailer().activeCartToken!!.toToken<CART>()
        seedCartItem(cartToken = cartToken, brandToken = brand.token, productToken = product1.token)

        val carousel = retailerUser.getCartDetails(brand.token).getComponentByName(CHECKOUT_BRAND_REORDER_PRODUCTS)

        assertThat(carousel).isNull()
    }

    @Test
    fun `online filter excludes only active cart items, not zero-quantity removals`() {
        settingsMutator.writeSingleValue(CART_PAGE_REORDER_CAROUSEL_MIN_PRODUCTS, 1)
        val brand = testSetupHelper.createBrand()
        val activeInCart = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val removedFromCart = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val notInCart = testSetupHelper.createProductForBrand(brandToken = brand.token)
        publishOrderItemEvent(brand.token, activeInCart.token, OrderItem.State.DELIVERED)
        publishOrderItemEvent(brand.token, removedFromCart.token, OrderItem.State.DELIVERED)
        publishOrderItemEvent(brand.token, notInCart.token, OrderItem.State.DELIVERED)

        val cartToken = retailerUser.getRetailer().activeCartToken!!.toToken<CART>()
        seedCartItem(cartToken = cartToken, brandToken = brand.token, productToken = activeInCart.token, quantity = 1L)
        seedCartItem(cartToken = cartToken, brandToken = brand.token, productToken = removedFromCart.token, quantity = 0L)

        assertThat(carouselTokens(brand.token))
            .doesNotContain(activeInCart.token.id)
            .containsExactlyInAnyOrder(removedFromCart.token.id, notInCart.token.id)
    }

    private fun seedCartItem(
        cartToken: Token<CART>,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        quantity: Long = 1L,
    ) {
        testSetupHelper.createCartItemEvent(
            cartToken = cartToken,
            brandToken = brandToken,
            retailerToken = retailerUser.token,
            productToken = productToken,
            quantity = quantity,
        )
    }

    private fun publishOrderItemEvent(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        state: OrderItem.State,
    ) {
        testSetupHelper.createOrderItemEvent(
            retailerToken = retailerUser.token,
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            state = state,
            now = clock.currentDateTime(),
        )
    }
}
