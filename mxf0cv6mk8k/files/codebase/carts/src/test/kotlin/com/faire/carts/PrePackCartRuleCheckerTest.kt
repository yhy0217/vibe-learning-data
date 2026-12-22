package com.faire.carts

import com.faire.address.Country
import com.faire.carts.CartSetting.ENABLE_PREPACK_PACK_LEVEL_STOCK_ISSUE_261014
import com.faire.carts.pricing.CartItemPriceProvider
import com.faire.carts.v2.CartProductCollection
import com.faire.carts.v2.CartProductCollectionItem
import com.faire.carts.v2.CartProductLoader
import com.faire.carts.validators.CartItemForValidation
import com.faire.carts.validators.ProductForValidation
import com.faire.carts.validators.ProductOptionForValidation
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PREPACK_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductOption
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

private const val USD_WHOLESALE_CENTS = 2000L
private const val EUR_WHOLESALE_CENTS = 1250L
private val USD_PRICE = moneyOf(USD_WHOLESALE_CENTS, USD)

@TagProductArea(ProductArea.CART)
internal class PrePackCartRuleCheckerTest {
    private val cartItemPriceProvider = mockk<CartItemPriceProvider>()
    private val cartProductLoader = mockk<CartProductLoader>()
    private val settings = mockk<Settings> {
        every { get(any<Token<BRAND>>(), ENABLE_PREPACK_PACK_LEVEL_STOCK_ISSUE_261014) } returns true
    }
    private val checker = PrePackCartRuleChecker(
        cartItemPriceProvider = cartItemPriceProvider,
        cartProductLoader = cartProductLoader,
        settings = settings,
    )

    @Test
    fun `does not flag mixed-currency packs when each pack total is unchanged`() {
        val eurPack = prePack()
        val usdPack = prePack()
        val eurItem = prePackCartItem(
            productCollectionToken = eurPack.token,
            quantity = 1L,
            singleItemPrice = moneyOf(EUR_WHOLESALE_CENTS, EUR),
        )
        val usdItem = prePackCartItem(
            productCollectionToken = usdPack.token,
            quantity = 1L,
            singleItemPrice = moneyOf(USD_WHOLESALE_CENTS, USD),
        )

        val stalePackTokens = stalePrepackTokens(
            cartItems = setOf(eurItem, usdItem),
            prePacks = mapOf(
                eurPack.token to eurPack.withActiveItems(eurItem),
                usdPack.token to usdPack.withActiveItems(usdItem),
            ),
            prices = mapOf(
                eurItem.token to wholesalePrice(EUR_WHOLESALE_CENTS, EUR),
                usdItem.token to wholesalePrice(USD_WHOLESALE_CENTS, USD),
            ),
        )

        assertThat(stalePackTokens).isEmpty()
    }

    @Test
    fun `flags a pack when its own wholesale total changed`() {
        val usdPack = prePack()
        val usdItem = prePackCartItem(
            productCollectionToken = usdPack.token,
            quantity = 1L,
            singleItemPrice = moneyOf(USD_WHOLESALE_CENTS, USD),
        )

        val stalePackTokens = stalePrepackTokens(
            cartItems = setOf(usdItem),
            prePacks = mapOf(usdPack.token to usdPack.withActiveItems(usdItem)),
            prices = mapOf(
                usdItem.token to wholesalePrice(USD_WHOLESALE_CENTS + 100L, USD),
            ),
        )

        assertThat(stalePackTokens).containsExactly(usdPack.token)
    }

    @Test
    fun `flags a pack when its own wholesale currency changed`() {
        val usdPack = prePack()
        val usdItem = prePackCartItem(
            productCollectionToken = usdPack.token,
            quantity = 1L,
            singleItemPrice = moneyOf(USD_WHOLESALE_CENTS, USD),
        )

        val stalePackTokens = stalePrepackTokens(
            cartItems = setOf(usdItem),
            prePacks = mapOf(usdPack.token to usdPack.withActiveItems(usdItem)),
            prices = mapOf(
                usdItem.token to wholesalePrice(USD_WHOLESALE_CENTS, EUR),
            ),
        )

        assertThat(stalePackTokens).containsExactly(usdPack.token)
    }

    @Test
    fun `flags only the pack whose total changed in a mixed-currency cart`() {
        val eurPack = prePack()
        val usdPack = prePack()
        val eurItem = prePackCartItem(
            productCollectionToken = eurPack.token,
            quantity = 1L,
            singleItemPrice = moneyOf(EUR_WHOLESALE_CENTS, EUR),
        )
        val usdItem = prePackCartItem(
            productCollectionToken = usdPack.token,
            quantity = 1L,
            singleItemPrice = moneyOf(USD_WHOLESALE_CENTS, USD),
        )

        val stalePackTokens = stalePrepackTokens(
            cartItems = setOf(eurItem, usdItem),
            prePacks = mapOf(
                eurPack.token to eurPack.withActiveItems(eurItem),
                usdPack.token to usdPack.withActiveItems(usdItem),
            ),
            prices = mapOf(
                eurItem.token to wholesalePrice(EUR_WHOLESALE_CENTS, EUR),
                usdItem.token to wholesalePrice(USD_WHOLESALE_CENTS + 100L, USD),
            ),
        )

        assertThat(stalePackTokens).containsExactly(usdPack.token)
    }

    @Test
    fun `flags a pack when a non-first item's currency changes even though total cents are unchanged`() {
        // Regression test for a gap noted on PR #300787: items within a single prepack are only
        // expected to share one currency (see FD-309973), but nothing re-validates that at
        // checkout time. If just one item's currency drifts while every item's cents stay the
        // same, summing raw cents and reading the currency off the first item alone would miss it.
        val usdPack = prePack()
        val firstItem = prePackCartItem(
            productCollectionToken = usdPack.token,
            quantity = 1L,
            singleItemPrice = moneyOf(USD_WHOLESALE_CENTS, USD),
        )
        val secondItem = prePackCartItem(
            productCollectionToken = usdPack.token,
            quantity = 1L,
            singleItemPrice = moneyOf(EUR_WHOLESALE_CENTS, USD),
        )

        val stalePackTokens = stalePrepackTokens(
            cartItems = setOf(firstItem, secondItem),
            prePacks = mapOf(usdPack.token to usdPack.withActiveItems(firstItem, secondItem)),
            prices = mapOf(
                firstItem.token to wholesalePrice(USD_WHOLESALE_CENTS, USD),
                // Same cent amount as before, but now denominated in EUR.
                secondItem.token to wholesalePrice(EUR_WHOLESALE_CENTS, EUR),
            ),
        )

        assertThat(stalePackTokens).containsExactly(usdPack.token)
    }

    @Test
    fun `does not fabricate a cross-currency total when a pack's items disagree on currency`() {
        // cartItemIssueBuilder.stalePrice() shows the reported "new" price to the retailer, and
        // auto-resolution declines to fix a mixed-currency prepack (see PriceUpdateCartItemIssueResolver),
        // so it must never be a raw-cents sum mislabeled with the old currency.
        val usdPack = prePack()
        val firstItem = prePackCartItem(
            productCollectionToken = usdPack.token,
            quantity = 1L,
            singleItemPrice = moneyOf(USD_WHOLESALE_CENTS, USD),
        )
        val secondItem = prePackCartItem(
            productCollectionToken = usdPack.token,
            quantity = 1L,
            singleItemPrice = moneyOf(EUR_WHOLESALE_CENTS, USD),
        )

        val stalePrices = stalePrepackPrices(
            cartItems = setOf(firstItem, secondItem),
            prePacks = mapOf(usdPack.token to usdPack.withActiveItems(firstItem, secondItem)),
            prices = mapOf(
                firstItem.token to wholesalePrice(USD_WHOLESALE_CENTS, USD),
                secondItem.token to wholesalePrice(EUR_WHOLESALE_CENTS, EUR),
            ),
        )

        val (oldPrice, newPrice) = stalePrices.getValue(usdPack.token)
        assertThat(newPrice).isEqualTo(oldPrice)
    }

    @Test
    fun `flags an option added without its prepack while the prepack is sellable`() {
        val pack = prePack()
        val looseItem = prePackCartItem(
            productCollectionToken = null,
            quantity = 1L,
            singleItemPrice = moneyOf(USD_WHOLESALE_CENTS, USD),
        )

        val flagged = missingCollectionTokenItems(setOf(looseItem), pack.withActiveItems(looseItem))

        assertThat(flagged).containsExactly(looseItem)
    }

    @Test
    fun `does not flag an option added without its prepack once the prepack is unsellable`() {
        val pack = prePack().copy(isSellable = false)
        val looseItem = prePackCartItem(
            productCollectionToken = null,
            quantity = 1L,
            singleItemPrice = moneyOf(USD_WHOLESALE_CENTS, USD),
        )

        val flagged = missingCollectionTokenItems(setOf(looseItem), pack.withActiveItems(looseItem))

        assertThat(flagged).isEmpty()
    }

    @ParameterizedTest
    @CsvSource(
        "3, 1",
        "4, ",
    )
    fun `flags a pack only when stock can't fill the cart's pack count, with how many packs still fit`(
        mediumAvailableUnits: Long,
        expectedMaxFillablePrepacks: Long?,
    ) {
        val pack = prePack()
        val small = prePackCartItem(pack.token, quantity = 2L, singleItemPrice = USD_PRICE, availableUnits = 10L)
        val medium = prePackCartItem(
            productCollectionToken = pack.token,
            quantity = 4L,
            singleItemPrice = USD_PRICE,
            availableUnits = mediumAvailableUnits,
        )

        val flagged = insufficientStockPacks(
            cartItems = setOf(small, medium),
            prePack = pack.withQuantitiesPerPack(small to 1L, medium to 2L),
        )

        assertThat(flagged[pack.token]).isEqualTo(expectedMaxFillablePrepacks)
    }

    @Test
    fun `does not flag a pack the stock can't fill when the brand's pack-level stock setting is off`() {
        val brandToken = Token.generate<BRAND>()
        val pack = prePack().copy(brandToken = brandToken)
        every { settings.get(brandToken, ENABLE_PREPACK_PACK_LEVEL_STOCK_ISSUE_261014) } returns false
        val small = prePackCartItem(pack.token, quantity = 2L, singleItemPrice = USD_PRICE, availableUnits = 10L)
        val medium = prePackCartItem(pack.token, quantity = 4L, singleItemPrice = USD_PRICE, availableUnits = 3L)

        val flagged = insufficientStockPacks(
            cartItems = setOf(small, medium),
            prePack = pack.withQuantitiesPerPack(small to 1L, medium to 2L),
        )

        assertThat(flagged).isEmpty()
    }

    @Test
    fun `a size that allows sales when out of stock does not limit the pack`() {
        val pack = prePack()
        val small = prePackCartItem(pack.token, quantity = 2L, singleItemPrice = USD_PRICE, availableUnits = 10L)
        val medium = prePackCartItem(
            productCollectionToken = pack.token,
            quantity = 4L,
            singleItemPrice = USD_PRICE,
            availableUnits = 0L,
            allowSalesWhenOutOfStock = true,
        )

        val flagged = insufficientStockPacks(
            cartItems = setOf(small, medium),
            prePack = pack.withQuantitiesPerPack(small to 1L, medium to 2L),
        )

        assertThat(flagged).isEmpty()
    }

    private fun insufficientStockPacks(
        cartItems: Set<CartItemForValidation>,
        prePack: CartProductCollection,
    ): Map<Token<PREPACK>, Long> {
        every { cartProductLoader.loadCartPrePacksByProductTokens(any()) } returns mapOf(prePack.token to prePack)
        every { cartProductLoader.loadCartProductCollections(any()) } returns mapOf()
        every { cartItemPriceProvider.getPrices(any(), any(), any()) } returns
            cartItems.associate { it.token to wholesalePrice(USD_WHOLESALE_CENTS, USD) }

        val flagged = mutableMapOf<Token<PREPACK>, Long>()
        checker.findAndActionStalePrePackCartItems(
            retailerCountry = null,
            cartItems = cartItems,
            cartItemMissingCollectionTokenConsumer = {},
            cartItemDeactivatedPrePackCartConsumer = { _, _ -> },
            prePackItemsMissingFromCartConsumer = { _, _, _ -> },
            cartItemIsNoLongerInPrePackConsumer = { _, _ -> },
            cartItemHasInvalidQuantity = { _, _, _, _, _ -> },
            prePackHasInsufficientStock = { prePack, maxFillablePrepacks -> flagged[prePack.token] = maxFillablePrepacks },
            prePackHasStalePrice = { _, _, _, _, _ -> },
        )
        return flagged
    }

    private fun missingCollectionTokenItems(
        cartItems: Set<CartItemForValidation>,
        prePack: CartProductCollection,
    ): List<CartItemForValidation> {
        every { cartProductLoader.loadCartPrePacksByProductTokens(any()) } returns mapOf(prePack.token to prePack)
        every { cartProductLoader.loadCartProductCollections(any()) } returns mapOf()

        val flagged = mutableListOf<CartItemForValidation>()
        checker.findAndActionStalePrePackCartItems(
            retailerCountry = null,
            cartItems = cartItems,
            cartItemMissingCollectionTokenConsumer = { flagged += it },
            cartItemDeactivatedPrePackCartConsumer = { _, _ -> },
            prePackItemsMissingFromCartConsumer = { _, _, _ -> },
            cartItemIsNoLongerInPrePackConsumer = { _, _ -> },
            cartItemHasInvalidQuantity = { _, _, _, _, _ -> },
            prePackHasInsufficientStock = { _, _ -> },
            prePackHasStalePrice = { _, _, _, _, _ -> },
        )
        return flagged
    }

    private fun stalePrepackTokens(
        cartItems: Set<CartItemForValidation>,
        prePacks: Map<Token<PREPACK>, CartProductCollection>,
        prices: Map<Token<CART_ITEM>, ProductOption.Price>,
    ): List<Token<PREPACK>> {
        return stalePrepackPrices(cartItems, prePacks, prices).keys.toList()
    }

    private fun stalePrepackPrices(
        cartItems: Set<CartItemForValidation>,
        prePacks: Map<Token<PREPACK>, CartProductCollection>,
        prices: Map<Token<CART_ITEM>, ProductOption.Price>,
    ): Map<Token<PREPACK>, Pair<FaireMoney, FaireMoney>> {
        every { cartProductLoader.loadCartPrePacksByProductTokens(any()) } returns prePacks
        every { cartProductLoader.loadCartProductCollections(any()) } returns mapOf()
        every { cartItemPriceProvider.getPrices(any(), any(), any()) } returns prices

        val stalePrices = mutableMapOf<Token<PREPACK>, Pair<FaireMoney, FaireMoney>>()
        checker.findAndActionStalePrePackCartItems(
            retailerCountry = null,
            cartItems = cartItems,
            cartItemMissingCollectionTokenConsumer = {},
            cartItemDeactivatedPrePackCartConsumer = { _, _ -> },
            prePackItemsMissingFromCartConsumer = { _, _, _ -> },
            cartItemIsNoLongerInPrePackConsumer = { _, _ -> },
            cartItemHasInvalidQuantity = { _, _, _, _, _ -> },
            prePackHasInsufficientStock = { _, _ -> },
            prePackHasStalePrice = { prePack, _, _, oldPrice, newPrice ->
                stalePrices[prePack.token] = oldPrice to newPrice
            },
        )
        return stalePrices
    }

    private fun prePack(): CartProductCollection {
        return CartProductCollection(
            token = Token.generate<PREPACK>(),
            brandToken = Token.generate<BRAND>(),
            prepackStructure = "A",
            isActive = true,
            isSellable = true,
            allItems = listOf(),
            activeItems = listOf(),
        )
    }

    private fun prePackCartItem(
        productCollectionToken: Token<PREPACK>?,
        quantity: Long,
        singleItemPrice: FaireMoney,
        availableUnits: Long = 10L,
        allowSalesWhenOutOfStock: Boolean = false,
    ): CartItemForValidation {
        val cartItemToken = Token.generate<CART_ITEM>()
        val brandToken = Token.generate<BRAND>()
        return CartItemForValidation(
            token = cartItemToken,
            version = 1L,
            cartToken = Token.generate<CART>(),
            brandToken = brandToken,
            brandCartToken = Token.generate<BRAND_CART>(),
            retailerToken = null,
            brandIsActive = true,
            brandShipsFromCountry = Country.USA,
            product = ProductForValidation(
                token = Token.generate<PRODUCT>(),
                name = "product",
                isForSale = true,
                isSalesPaused = false,
                isOpenSizing = false,
                allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
                unitMultiplier = 1L,
                requiredCustomizationTokens = listOf(),
                taxonomyTypeToken = null,
                taxonomyTypeName = null,
                minOrderQuantity = 1L,
                perStyleMinOrderQuantity = 1L,
                testerPrices = listOf(),
                merchandisingType = null,
            ),
            productOption = ProductOptionForValidation(
                token = Token.generate<PRODUCT_OPTION>(),
                brandToken = brandToken,
                isForSale = true,
                isSalesPaused = false,
                isPreorder = false,
                availableUnits = availableUnits,
                hasTesters = false,
                prices = listOf(),
                styleKey = null,
            ),
            productCollectionToken = productCollectionToken,
            isPartOfCollection = true,
            isPrePack = true,
            quantity = quantity,
            includesTester = false,
            testerPriceCents = null,
            customizations = listOf(),
            appliedCustomizations = listOf(),
            answeredCustomizationContentHashes = mapOf(),
            singleItemPrice = singleItemPrice,
            savedForLater = false,
            hasPositiveQuantity = quantity > 0,
            staleEntityToken = cartItemToken,
            staleEntityVersion = 1L,
        )
    }

    private fun wholesalePrice(amountCents: Long, currencyUnit: CurrencyUnit): ProductOption.Price {
        return ProductOption.Price(
            wholesalePrice = moneyOf(amountCents, currencyUnit),
        )
    }
}

private fun CartProductCollection.withActiveItems(
    vararg cartItems: CartItemForValidation,
): CartProductCollection {
    val items = cartItems.map { cartItem ->
        CartProductCollectionItem(
            token = Token.generate<PREPACK_ITEM>(),
            productOptionToken = cartItem.productOption.token,
            quantity = cartItem.quantity,
        )
    }
    return copy(allItems = items, activeItems = items)
}

private fun CartProductCollection.withQuantitiesPerPack(
    vararg cartItemsToQuantityPerPack: Pair<CartItemForValidation, Long>,
): CartProductCollection {
    val items = cartItemsToQuantityPerPack.map { (cartItem, quantityPerPack) ->
        CartProductCollectionItem(
            token = Token.generate<PREPACK_ITEM>(),
            productOptionToken = cartItem.productOption.token,
            quantity = quantityPerPack,
        )
    }
    return copy(allItems = items, activeItems = items)
}
