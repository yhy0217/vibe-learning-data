package com.faire.carts.producers

import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.carts.CartItemFixture
import com.faire.carts.CartProductForCartRetrievalFixture
import com.faire.carts.CartProductOptionForCartRetrievalFixture
import com.faire.carts.CartRetailerFixture
import com.faire.carts.issues.CartsPrePackQuantitiesFetcherDataLoader
import com.faire.carts.v2.CartProductCustomization
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartProductOptionForCartRetrieval
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.TestWireAdapterModule
import com.faire.core.env.FakeEnvModule
import com.faire.core.event.TestEventFilterDependenciesModule
import com.faire.core.executors.FaireExecutorsModule
import com.faire.core.localization.ActionScopedLocaleKeyModule
import com.faire.core.localization.RealDateFormatter
import com.faire.core.localization.StringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.CurrentUser
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.core.time.TestClockModule
import com.faire.deadline.ActionScopedDeadlineModule
import com.faire.images.FastlyImageUtil
import com.faire.localization.DateFormatter
import com.faire.metrics.NoOpMetricsModule
import com.faire.money.ConversionRateRetriever
import com.faire.money.FakeConversionRateRetriever
import com.faire.money.MoneyModule
import com.faire.prepack.PrePackQuantitiesFetcher
import com.faire.prepack.PrePacksModule
import com.faire.product.AutoCapitalization
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.proto.badges.BadgeList
import com.faire.proto.carts.CartItemV2
import com.faire.proto.data.CartItem
import com.faire.proto.data.Image
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.Product.NonReturnableReason
import com.faire.scope.LegacyRenderingConfig
import com.faire.settings.DefaultSettingsModule
import com.faire.settings.audience.TestAudienceProfileDynamoModule
import com.faire.settings.audience.TestAudienceProfileLookupCacheModule
import com.faire.tracer.TestTracerModule
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class CartItemV2ProducerTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(DefaultSettingsModule())
            install(FakeEnvModule)
            install(TestWireAdapterModule)
            install(StringTranslatorModule)
            bind<DateFormatter>().to<RealDateFormatter>()
            install(ActionScopedLocaleKeyModule())
            install(TestSessionDataProviderModule())
            install(MoneyModule)
            bind<ConversionRateRetriever>().to<FakeConversionRateRetriever>()
            install(FaireExecutorsModule())
            install(NoOpMetricsModule)
            install(TestAudienceProfileLookupCacheModule)
            install(TestAudienceProfileDynamoModule)
            install(TestTracerModule)
            install(ActionScopedDeadlineModule)
            install(TestClockModule())
            install(PrePacksModule)
            bind<PrePackQuantitiesFetcher.DataLoader>().to<CartsPrePackQuantitiesFetcherDataLoader>()
            install(ActionScopedRequestInformationModule)
            install(ActionScopedHttpServletRequestModule)
            install(TestEventFilterDependenciesModule)
        }
    }

    @Inject
    private lateinit var cartItemV2Producer: CartItemV2Producer

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @BeforeEach
    fun setup() {
        sessionDataProvider.setRetailerUser()
    }

    @Test
    fun `non-returnable reason message uses cart redesign short message`() {
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val cartItem = CartItemFixture.create(productToken = productToken, productOptionToken = productOptionToken)
        val product = CartProductForCartRetrievalFixture.create(
            token = productToken,
            nonReturnableReason = NonReturnableReason.NOT_RETURNABLE_FOR_BRAND,
        )
        val productOption = CartProductOptionForCartRetrievalFixture.create(token = productOptionToken)

        val cartItems = getCartItems(
            cartItems = listOf(cartItem),
            cartProducts = mapOf(productToken to product),
            cartProductOptions = mapOf(productOptionToken to productOption),
        )

        with(cartItems.single().nonReturnableReasonData!!) {
            assertThat(nonReturnableReason).isEqualTo(NonReturnableReason.NOT_RETURNABLE_FOR_BRAND)
            assertThat(defaultMessage).isEqualTo("Items from this brand are not returnable")
            assertThat(shortMessage).isEqualTo("This item is not returnable")
        }
    }

    @Test
    fun `when vertical imagery is enabled for brand, cart item image is converted to 3x4`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val imageUrl = "https://cdn.faire.com/products/images/i_test"

        val cartItem = CartItemFixture.create(
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
        )
        val product = CartProductForCartRetrievalFixture.create(
            token = productToken,
            brandToken = brandToken,
            bestImage = Image(url = imageUrl),
        )
        val productOption = CartProductOptionForCartRetrievalFixture.create(token = productOptionToken)

        val cartItems = getCartItems(
            cartItems = listOf(cartItem),
            cartProducts = mapOf(productToken to product),
            cartProductOptions = mapOf(productOptionToken to productOption),
            showVerticalImageryByBrand = mapOf(brandToken to true),
        )

        assertThat(cartItems).hasSize(1)
        assertThat(cartItems.single().image?.url).isEqualTo(imageUrl)
        assertThat(cartItems.single().image?.optimizedUrl).isNotNull()
    }

    @Test
    fun `when vertical imagery is disabled for brand, cart item image is converted to 1x1`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val imageUrl = "https://cdn.faire.com/products/images/i_test"

        val cartItem = CartItemFixture.create(
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
        )
        val tags = listOf(
            "fastly_1x1:{\"preCrop\":\"200,200,x10,y20\",\"canvas\":\"127.3p,100.0p\",\"bgColor\":\"#F1EBE6\"}",
            "fastly_3x4:{\"preCrop\":\"300,400,x30,y40\",\"canvas\":\"100.0p,133.3p\",\"bgColor\":\"#000000\"}",
        )
        val product = CartProductForCartRetrievalFixture.create(
            token = productToken,
            brandToken = brandToken,
            bestImage = Image(url = imageUrl, tags = tags),
        )
        val productOption = CartProductOptionForCartRetrievalFixture.create(token = productOptionToken)

        val cartItems = getCartItems(
            cartItems = listOf(cartItem),
            cartProducts = mapOf(productToken to product),
            cartProductOptions = mapOf(productOptionToken to productOption),
            showVerticalImageryByBrand = mapOf(brandToken to false),
        )

        assertThat(cartItems).hasSize(1)
        assertThat(cartItems.single().image?.url).isEqualTo(imageUrl)
        assertThat(cartItems.single().image?.optimizedUrl)
            .isEqualTo(FastlyImageUtil.buildOptimizeUrl1x1(imageUrl, tags.toSet()))
    }

    @Test
    fun `identifying item for open-sizing style group excludes a sibling excluded by the cart item partition`() {
        val productToken = Token.generate<PRODUCT>()
        val outOfStockOptionToken = Token.generate<PRODUCT_OPTION>()
        val inStockOptionToken = Token.generate<PRODUCT_OPTION>()

        var outOfStockCartItem = CartItemFixture.create(productToken = productToken, productOptionToken = outOfStockOptionToken)
        var inStockCartItem = CartItemFixture.create(productToken = productToken, productOptionToken = inStockOptionToken)
        // Force the out-of-stock item's token to sort first, so the pre-fix logic (which always
        // picks the lexicographically-smallest token with no availability awareness) would have
        // chosen it as the "identifying" item, reproducing the production bug.
        if (inStockCartItem.token!! < outOfStockCartItem.token!!) {
            val tmp = outOfStockCartItem
            outOfStockCartItem = inStockCartItem
            inStockCartItem = tmp
        }
        outOfStockCartItem = outOfStockCartItem.copy(quantity = 0)

        val cartItems = listOf(outOfStockCartItem, inStockCartItem)

        val product = CartProductForCartRetrievalFixture.create(token = productToken, isOpenSizing = true)
        val outOfStockOption = CartProductOptionForCartRetrievalFixture.create(
            token = outOfStockCartItem.productOptionToken!!.toToken(),
        )
        val inStockOption = CartProductOptionForCartRetrievalFixture.create(
            token = inStockCartItem.productOptionToken!!.toToken(),
        )

        val partition = CartItemPartition(
            activeTokens = setOf(inStockCartItem.token!!.toToken()),
            savedForLaterTokens = setOf(),
            removedTokens = setOf(outOfStockCartItem.token!!.toToken()),
        )

        val cartItemsV2 = getCartItems(
            cartItems = cartItems,
            cartProducts = mapOf(productToken to product),
            cartProductOptions = mapOf(
                outOfStockOption.token to outOfStockOption,
                inStockOption.token to inStockOption,
            ),
            partition = partition,
        )

        assertThat(cartItemsV2).hasSize(1)
        assertThat(cartItemsV2.single().productOptionToken).isEqualTo(inStockCartItem.productOptionToken)
    }

    @Test
    fun `selected is propagated from the cart item to the produced cart item`() {
        val productToken = Token.generate<PRODUCT>()
        val unselectedOptionToken = Token.generate<PRODUCT_OPTION>()
        val selectedOptionToken = Token.generate<PRODUCT_OPTION>()

        val unselectedCartItem = CartItemFixture.create(
            productToken = productToken,
            productOptionToken = unselectedOptionToken,
        ).copy(selected = false)
        val selectedCartItem = CartItemFixture.create(
            productToken = productToken,
            productOptionToken = selectedOptionToken,
        ).copy(selected = true)

        val product = CartProductForCartRetrievalFixture.create(token = productToken)
        val unselectedOption = CartProductOptionForCartRetrievalFixture.create(token = unselectedOptionToken)
        val selectedOption = CartProductOptionForCartRetrievalFixture.create(token = selectedOptionToken)

        val cartItemsV2 = getCartItems(
            cartItems = listOf(unselectedCartItem, selectedCartItem),
            cartProducts = mapOf(productToken to product),
            cartProductOptions = mapOf(
                unselectedOptionToken to unselectedOption,
                selectedOptionToken to selectedOption,
            ),
        )

        assertThat(cartItemsV2.associate { it.token to it.selected }).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                unselectedCartItem.token to false,
                selectedCartItem.token to true,
            ),
        )
    }

    @Test
    fun `addedToCartAt is propagated from the cart item to the produced cart item`() {
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val cartItem = CartItemFixture.create(
            productToken = productToken,
            productOptionToken = productOptionToken,
            addedToCartAt = ADDED_TO_CART_AT,
        )
        val product = CartProductForCartRetrievalFixture.create(token = productToken)
        val productOption = CartProductOptionForCartRetrievalFixture.create(token = productOptionToken)

        val cartItemsV2 = getCartItems(
            cartItems = listOf(cartItem),
            cartProducts = mapOf(productToken to product),
            cartProductOptions = mapOf(productOptionToken to productOption),
        )

        assertThat(cartItemsV2.single().addedToCartAt).isEqualTo(ADDED_TO_CART_AT)
    }

    @Test
    fun `merged open-sizing item uses the most recent addedToCartAt across its members`() {
        val productToken = Token.generate<PRODUCT>()
        val olderCartItem = CartItemFixture.create(productToken = productToken, addedToCartAt = ADDED_TO_CART_AT)
        val newerCartItem = CartItemFixture.create(productToken = productToken, addedToCartAt = ADDED_TO_CART_AT + 1)

        val product = CartProductForCartRetrievalFixture.create(token = productToken, isOpenSizing = true)
        val olderOption = CartProductOptionForCartRetrievalFixture.create(
            token = olderCartItem.productOptionToken!!.toToken(),
        )
        val newerOption = CartProductOptionForCartRetrievalFixture.create(
            token = newerCartItem.productOptionToken!!.toToken(),
        )

        val cartItemsV2 = getCartItems(
            cartItems = listOf(olderCartItem, newerCartItem),
            cartProducts = mapOf(productToken to product),
            cartProductOptions = mapOf(olderOption.token to olderOption, newerOption.token to newerOption),
        )

        with(cartItemsV2.single()) {
            assertThat(type).isEqualTo(CartItemV2.Type.OPEN_SIZING)
            assertThat(addedToCartAt).isEqualTo(ADDED_TO_CART_AT + 1)
        }
    }

    @Test
    fun `open-sizing grouping follows the derived style keys, not the legacy style names`() {
        val productToken = Token.generate<PRODUCT>()
        val redCartItem = CartItemFixture.create(productToken = productToken)
        val blueCartItem = CartItemFixture.create(productToken = productToken)

        val product = CartProductForCartRetrievalFixture.create(token = productToken, isOpenSizing = true)
        val red = CartProductOptionForCartRetrievalFixture.create(
            token = redCartItem.productOptionToken!!.toToken(),
        )
        val blue = CartProductOptionForCartRetrievalFixture.create(
            token = blueCartItem.productOptionToken!!.toToken(),
        )

        val cartItemsV2 = getCartItems(
            cartItems = listOf(redCartItem, blueCartItem),
            cartProducts = mapOf(productToken to product),
            cartProductOptions = mapOf(red.token to red, blue.token to blue),
            // Both options carry the fixture's shared legacy style name, so grouping on that would
            // merge them into one open-sizing item.
            styleKeysByProductOptionToken = mapOf(red.token to "Color=Red", blue.token to "Color=Blue"),
        )

        assertThat(cartItemsV2).hasSize(2)
    }

    @Test
    fun `open-sizing item shows the applied optional customization minimum over the per-style minimum`() {
        val productToken = Token.generate<PRODUCT>()
        val customization = buildCartProductCustomization(productToken, minOrderQuantity = 5L, required = false)

        val cartItemV2 = getOpenSizingCartItem(
            productToken = productToken,
            productCustomizations = listOf(customization),
            appliedCustomizationTokens = listOf(customization.token),
        )

        assertThat(cartItemV2.minOrderQuantity).isEqualTo(5L)
    }

    @Test
    fun `open-sizing item shows the per-style minimum when the applied customization is required`() {
        val productToken = Token.generate<PRODUCT>()
        val customization = buildCartProductCustomization(productToken, minOrderQuantity = 5L, required = true)

        val cartItemV2 = getOpenSizingCartItem(
            productToken = productToken,
            productCustomizations = listOf(customization),
            appliedCustomizationTokens = listOf(customization.token),
        )

        assertThat(cartItemV2.minOrderQuantity).isEqualTo(PER_STYLE_MIN_ORDER_QUANTITY)
    }

    @Test
    fun `open-sizing item shows the per-style minimum when no customization is applied`() {
        val productToken = Token.generate<PRODUCT>()
        val customization = buildCartProductCustomization(productToken, minOrderQuantity = 5L, required = false)

        val cartItemV2 = getOpenSizingCartItem(
            productToken = productToken,
            productCustomizations = listOf(customization),
            appliedCustomizationTokens = listOf(),
        )

        assertThat(cartItemV2.minOrderQuantity).isEqualTo(PER_STYLE_MIN_ORDER_QUANTITY)
    }

    private fun getOpenSizingCartItem(
        productToken: Token<PRODUCT>,
        productCustomizations: List<CartProductCustomization>,
        appliedCustomizationTokens: List<Token<PRODUCT_CUSTOMIZATION>>,
    ): CartItemV2 {
        val itemCustomizations = appliedCustomizationTokens.map {
            ItemCustomization(productCustomizationToken = it.id, value_ = "Alice")
        }
        val smallCartItem = CartItemFixture.create(productToken = productToken, quantity = 1L)
            .copy(customizations = itemCustomizations)
        val largeCartItem = CartItemFixture.create(productToken = productToken, quantity = 2L)
            .copy(customizations = itemCustomizations)
        val product = CartProductForCartRetrievalFixture.create(
            token = productToken,
            isOpenSizing = true,
            perStyleMinOrderQuantity = PER_STYLE_MIN_ORDER_QUANTITY,
            customizations = productCustomizations,
        )
        val smallOption = CartProductOptionForCartRetrievalFixture.create(
            token = smallCartItem.productOptionToken!!.toToken(),
        )
        val largeOption = CartProductOptionForCartRetrievalFixture.create(
            token = largeCartItem.productOptionToken!!.toToken(),
        )

        return getCartItems(
            cartItems = listOf(smallCartItem, largeCartItem),
            cartProducts = mapOf(productToken to product),
            cartProductOptions = mapOf(smallOption.token to smallOption, largeOption.token to largeOption),
        ).single()
    }

    private fun buildCartProductCustomization(
        productToken: Token<PRODUCT>,
        minOrderQuantity: Long,
        required: Boolean,
    ): CartProductCustomization {
        return CartProductCustomization(
            brandToken = Token.generate(),
            token = Token.generate(),
            minOrderQuantity = minOrderQuantity,
            additionalCharges = listOf(),
            active = true,
            productToken = productToken,
            required = required,
        )
    }

    private fun getCartItems(
        cartItems: List<CartItem>,
        cartRetailer: CartRetailer = CartRetailerFixture.create(),
        @CurrentUser currencyUnit: CurrencyUnit = CurrencyUnit.USD,
        cartProducts: Map<Token<PRODUCT>, CartProductForCartRetrieval> = mapOf(),
        cartProductOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval> = mapOf(),
        productContentSuggestions: Map<Token<PRODUCT>, ProductContentSuggestion> = mapOf(),
        badgeListByRenderingConfigAndProductToken: Map<Pair<LegacyRenderingConfig, Token<PRODUCT>>, BadgeList> = mapOf(),
        brandProductPromoPriceCalculator: BrandProductPromoPriceCalculator? = null,
        autoCapitalization: AutoCapitalization = mockk(relaxed = true),
        showVerticalImageryByBrand: Map<Token<BRAND>, Boolean> = mapOf(),
        partition: CartItemPartition = CartItemPartition(
            activeTokens = cartItems.mapToSet { it.token!!.toToken<CART_ITEM>() },
            savedForLaterTokens = setOf(),
            removedTokens = setOf(),
        ),
        styleKeysByProductOptionToken: Map<Token<PRODUCT_OPTION>, String?> =
            cartProductOptions.mapValues { it.value.styleName },
    ): List<CartItemV2> {
        return cartItemV2Producer.produces(
            cartRetailer = cartRetailer,
            cartItems = cartItems,
            currencyUnit = currencyUnit,
            cartProducts = cartProducts,
            cartProductOptions = cartProductOptions,
            productContentSuggestions = productContentSuggestions,
            badgeListByRenderingConfigAndProductToken = badgeListByRenderingConfigAndProductToken,
            brandProductPromoPriceCalculator = brandProductPromoPriceCalculator,
            autoCapitalization = autoCapitalization,
            showVerticalImageryByBrand = showVerticalImageryByBrand,
            partition = partition,
            openSizingStyleKeys = OpenSizingStyleKeys(styleKeysByProductOptionToken),
        )
    }
}

private const val ADDED_TO_CART_AT = 1_700_000_000_000L
private const val PER_STYLE_MIN_ORDER_QUANTITY = 2L
