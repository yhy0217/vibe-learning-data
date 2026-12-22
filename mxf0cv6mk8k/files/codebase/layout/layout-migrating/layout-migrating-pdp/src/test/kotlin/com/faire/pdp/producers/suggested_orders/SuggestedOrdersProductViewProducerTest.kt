package com.faire.pdp.producers.suggested_orders

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ShippingWindow
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.time.TestClock
import com.faire.pdp.PdpSetting.QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727
import com.faire.product.ProductOptionPriceProvider
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.SellingMethod
import com.faire.proto.data.Product.State
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollectionItem
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val OPTION_SHIP_DATE = DateTime(2026, 9, 10, 0, 0, DateTimeZone.UTC)
private val PRODUCT_SHIP_DATE = DateTime(2026, 10, 1, 0, 0, DateTimeZone.UTC)

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class SuggestedOrdersProductViewProducerTest {
    private val productOptionPriceProvider = mockk<ProductOptionPriceProvider>()
    private val settings = mockk<Settings>()

    private val clock = TestClock(now = DateTime(2026, 8, 1, 0, 0, DateTimeZone.UTC))

    private val producer = SuggestedOrdersProductViewProducer(
        clock = clock,
        productOptionPriceProvider = productOptionPriceProvider,
        settings = settings,
    )

    private val sessionData = FakeRetailerSessionData(retailerToken = Token.generate())
    private val productToken = Token.generate<PRODUCT>()
    private val optionToken = Token.generate<PRODUCT_OPTION>()
    private val prepackToken = Token.generate<PREPACK>()

    @BeforeEach
    fun setUp() {
        every { settings.get(sessionData, QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727) } returns true
        every { productOptionPriceProvider.get(any<List<ProductOption>>()) } returns mapOf()
    }

    @Test
    fun `emits no view for a session with no retailer`() {
        val view = producer.produces(
            productPrepacks = ProductPrepacks(publishedPrepacks = listOf()),
            product = Product(),
            productOptions = mapOf(optionToken to ProductOption(token = optionToken.id)),
            sessionData = FakeLoggedOutSessionData,
        )

        assertThat(view).isNull()
    }

    @Test
    fun `emits no view when the data loading toggle is off`() {
        every { settings.get(sessionData, QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727) } returns false

        val view = producer.produces(
            productPrepacks = ProductPrepacks(publishedPrepacks = listOf()),
            product = Product(),
            productOptions = mapOf(optionToken to ProductOption(token = optionToken.id)),
            sessionData = sessionData,
        )

        assertThat(view).isNull()
    }

    @Test
    fun `maps option tokens, display names, session prices, and images from the product`() {
        val optionImage = Image(token = Token.generate<IMAGE>().id, url = "option.jpg")
        val productImage = Image(token = Token.generate<IMAGE>().id, url = "product.jpg")
        val wholesale = FaireMoney(amountCents = 1000L, currency = "USD")
        val retail = FaireMoney(amountCents = 2000L, currency = "USD")
        every { productOptionPriceProvider.get(any<List<ProductOption>>()) } returns mapOf(
            optionToken to ProductOption.Price(wholesalePrice = wholesale, retailPrice = retail),
        )

        val view = produce(
            Product(token = productToken.id, name = "Heavy Hightide Short", images = listOf(productImage)),
            ProductOption(
                token = optionToken.id,
                name = "legacy name",
                variations = listOf(
                    ProductVariation(name = "Color", value_ = "Blue", type = ProductVariationType.COLOR),
                    ProductVariation(name = "Size", value_ = "Large", type = ProductVariationType.SIZE),
                ),
                images = listOf(optionImage),
            ),
        )

        with(view) {
            assertThat(productName).isEqualTo("Heavy Hightide Short")
            assertThat(productImages).containsExactly(productImage)
            assertThat(openSizingMinimumOrderQuantity).isNull()
            assertThat(productMinimumOrderQuantity).isNull()
            assertThat(optionsByToken).hasSize(1)
        }
        with(view.optionsByToken.getValue(optionToken)) {
            assertThat(token).isEqualTo(optionToken)
            assertThat(displayName).isEqualTo("Blue, Large")
            assertThat(styleName).isEqualTo("Blue")
            assertThat(sizeSortIndex).isEqualTo(Int.MAX_VALUE)
            assertThat(wholesalePrice).isEqualTo(wholesale)
            assertThat(retailPrice).isEqualTo(retail)
            assertThat(images).containsExactly(optionImage)
        }
    }

    @Test
    fun `maps style name, size sort index, and per-style minimum order quantity`() {
        val extraSmallToken = Token.generate<PRODUCT_OPTION>()
        val extraLargeToken = Token.generate<PRODUCT_OPTION>()
        val view = produce(
            Product(
                styleGroups = mapOf(
                    "Red" to Product.OptionTokenList(
                        optionTokens = listOf(extraSmallToken.id, extraLargeToken.id),
                    ),
                ),
                perStyleMinOrderQuantity = 12L,
            ),
            ProductOption(
                token = extraSmallToken.id,
                variations = listOf(
                    ProductVariation(name = "couleur", value_ = "Rouge", type = ProductVariationType.COLOR),
                    ProductVariation(name = "taille", value_ = "Large", type = ProductVariationType.SIZE),
                ),
            ),
            ProductOption(token = extraLargeToken.id),
        )

        with(view) {
            assertThat(productMinimumOrderQuantity).isNull()
            assertThat(openSizingMinimumOrderQuantity).isEqualTo(12L)
            assertThat(optionsByToken.getValue(extraSmallToken).styleName).isEqualTo("Rouge")
            assertThat(optionsByToken.getValue(extraSmallToken).variationsLabel).isEqualTo("Rouge Large")
            assertThat(optionsByToken.getValue(extraSmallToken).sizeSortIndex).isEqualTo(0)
            assertThat(optionsByToken.getValue(extraLargeToken).sizeSortIndex).isEqualTo(1)
        }
    }

    @Test
    fun `maps product-level minimum order quantity`() {
        val view = produce(Product(minOrderQuantity = 8L))

        with(view) {
            assertThat(productMinimumOrderQuantity).isEqualTo(8L)
            assertThat(openSizingMinimumOrderQuantity).isNull()
        }
    }

    @Test
    fun `treats zero minimum order quantities as unset`() {
        val view = produce(
            Product(minOrderQuantity = 0L, perStyleMinOrderQuantity = 0L),
            ProductOption(token = optionToken.id, minOrderQuantity = 0L),
        )

        with(view) {
            assertThat(productMinimumOrderQuantity).isNull()
            assertThat(openSizingMinimumOrderQuantity).isNull()
        }
        assertThat(view.optionsByToken.getValue(optionToken).minimumOrderQuantity).isNull()
    }

    /**
     * An option's zero means it carries none of its own, so the product's has to stand. Reading it
     * as a minimum of zero would let reconciliation suggest a quantity the cart rejects.
     */
    @Test
    fun `falls back to the product minimum when the option's is zero`() {
        val view = produce(
            Product(minOrderQuantity = 8L),
            ProductOption(token = optionToken.id, minOrderQuantity = 0L),
        )

        assertThat(view.optionsByToken.getValue(optionToken).minimumOrderQuantity).isNull()
        assertThat(view.productMinimumOrderQuantity).isEqualTo(8L)
    }

    /**
     * A blank title here is what lets the caller fall back to the localized "Default" title
     * instead; the legacy `name` field (e.g. "default") is not localized, so it must not leak
     * through as the title.
     */
    @Test
    fun `leaves the display name empty for an option with no variations, regardless of the legacy name`() {
        val view = produce(Product(), ProductOption(token = optionToken.id, name = "legacy name"))

        assertThat(view.optionsByToken.getValue(optionToken).displayName).isEmpty()
    }

    @Test
    fun `carries available units and minimum order quantity from the inventory-enriched options`() {
        val view = produce(
            Product(),
            ProductOption(token = optionToken.id, availableUnits = 7L, minOrderQuantity = 3L),
        )

        with(view.optionsByToken.getValue(optionToken)) {
            assertThat(availableUnits).isEqualTo(7L)
            assertThat(minimumOrderQuantity).isEqualTo(3L)
        }
    }

    /**
     * The product holds the case size. An option's own copy is filled in from the product at
     * serialization and goes stale in the wire cache, so it is not read here.
     */
    @Test
    fun `carries the case size the product ships in`() {
        val view = produce(
            Product(unitMultiplier = 6L),
            ProductOption(token = optionToken.id, unitMultiplier = 2L),
        )

        assertThat(view.optionsByToken.getValue(optionToken).caseSize).isEqualTo(6L)
    }

    /** A case size of zero is the catalog saying there is none, not a case that holds nothing. */
    @Test
    fun `treats a zero case size as unset`() {
        val view = produce(Product(unitMultiplier = 0L), ProductOption(token = optionToken.id))

        assertThat(view.optionsByToken.getValue(optionToken).caseSize).isNull()
    }

    @Test
    fun `leaves stock null for an option that is not inventory tracked`() {
        val view = produce(Product(), ProductOption(token = optionToken.id))

        assertThat(view.optionsByToken.getValue(optionToken).availableUnits).isNull()
    }

    @Test
    fun `carries the selling method of the style the option belongs to`() {
        val navyToken = Token.generate<PRODUCT_OPTION>()
        val view = produce(
            Product(
                styleGroups = mapOf(
                    "Black" to Product.OptionTokenList(
                        optionTokens = listOf(optionToken.id),
                        sellingMethod = SellingMethod.PER_STYLE_MOQ,
                    ),
                    "Navy" to Product.OptionTokenList(optionTokens = listOf(navyToken.id)),
                ),
            ),
            ProductOption(token = optionToken.id),
            ProductOption(token = navyToken.id),
        )

        assertThat(view.optionsByToken.getValue(optionToken).sellingMethod).isEqualTo(SellingMethod.PER_STYLE_MOQ)
        assertThat(view.optionsByToken.getValue(navyToken).sellingMethod).isNull()
    }

    /**
     * The catalog's synthetic option for a pack carries a prepack token, so leaving it among the
     * product options would key the map by a token that is not a product option's.
     */
    @Test
    fun `keeps the synthetic prepack option out of the product options`() {
        val view = produce(
            Product(),
            ProductOption(token = optionToken.id),
            ProductOption(token = prepackToken.id, type = ProductOption.Type.PRE_PACK),
            publishedPrepacks = listOf(prepack(optionToken to 1L)),
        )

        assertThat(view.optionsByToken.keys).containsExactly(optionToken)
        assertThat(view.prepacksByToken.keys).containsExactly(prepackToken)
    }

    @Test
    fun `marks a published option that is for sale as purchasable`() {
        val view = produce(Product(), forSaleOption())

        assertThat(view.optionsByToken.getValue(optionToken).isPurchasable).isTrue()
    }

    @Test
    fun `marks an unpublished option as not purchasable`() {
        val view = produce(Product(), forSaleOption().copy(lifecycleState = LifecycleState.UNPUBLISHED))

        assertThat(view.optionsByToken.getValue(optionToken).isPurchasable).isFalse()
    }

    @Test
    fun `marks a paused option as purchasable only when the brand sells it out of stock`() {
        val pausedOption = forSaleOption().copy(state = State.SALES_PAUSED)

        assertThat(produce(Product(), pausedOption).optionsByToken.getValue(optionToken).isPurchasable).isFalse()
        assertThat(
            produce(Product(allowSalesWhenOutOfStock = true), pausedOption)
                .optionsByToken.getValue(optionToken).isPurchasable,
        ).isTrue()
    }

    /**
     * Once any option of a style sells in prepacks the whole style is pack-only, so a size a
     * retailer bought before the brand switched over is still on the product but unorderable.
     */
    @Test
    fun `marks every option of a style sold in prepacks as not individually orderable`() {
        val largeToken = Token.generate<PRODUCT_OPTION>()
        val view = produce(
            Product(),
            blackOption(optionToken, size = "S", soldInPrePacks = true),
            blackOption(largeToken, size = "L", soldInPrePacks = false),
        )

        assertThat(view.optionsByToken.getValue(optionToken).isNotForIndividualSale).isTrue()
        assertThat(view.optionsByToken.getValue(largeToken).isNotForIndividualSale).isTrue()
    }

    @Test
    fun `leaves options of a style with no prepacks individually orderable`() {
        val view = produce(Product(), blackOption(optionToken, size = "S", soldInPrePacks = false))

        assertThat(view.optionsByToken.getValue(optionToken).isNotForIndividualSale).isFalse()
    }

    /**
     * The pack's presentation comes from the synthetic option, whose price, stock and sale state
     * the catalog has already aggregated over the members.
     */
    @Test
    fun `maps a published prepack to its composition and the catalog's aggregates`() {
        val smallToken = Token.generate<PRODUCT_OPTION>()
        val mediumToken = Token.generate<PRODUCT_OPTION>()
        val view = produce(
            Product(),
            ProductOption(
                token = prepackToken.id,
                type = ProductOption.Type.PRE_PACK,
                availableUnits = 5L,
                minOrderQuantity = 1L,
                variations = listOf(
                    ProductVariation(name = "Color", value_ = "Red", type = ProductVariationType.COLOR),
                    ProductVariation(name = "Size", value_ = "1-3; S-M", type = ProductVariationType.SIZE),
                ),
            ),
            publishedPrepacks = listOf(prepack(smallToken to 1L, mediumToken to 3L)),
        )

        with(view.prepacksByToken.getValue(prepackToken)) {
            assertThat(token).isEqualTo(prepackToken)
            assertThat(tokenId).isEqualTo(prepackToken.id)
            assertThat(displayName).isEqualTo("Red, 1-3; S-M")
            assertThat(variationsLabel).isEqualTo("Red 1-3; S-M")
            assertThat(availableUnits).isEqualTo(5L)
            assertThat(minimumOrderQuantity).isEqualTo(1L)
            assertThat(sellingMethod).isEqualTo(SellingMethod.PREPACK)
            assertThat(isNotForIndividualSale).isFalse()
            assertThat(memberQuantities).containsExactlyInAnyOrderEntriesOf(
                mapOf(smallToken to 1L, mediumToken to 3L),
            )
        }
    }

    @Test
    fun `skips a prepack with no members`() {
        val view = produce(
            Product(),
            ProductOption(token = prepackToken.id, type = ProductOption.Type.PRE_PACK),
            publishedPrepacks = listOf(prepack()),
        )

        assertThat(view.prepacksByToken).isEmpty()
    }

    /** Without the synthetic option there is no price, stock or name to present the pack with. */
    @Test
    fun `skips a prepack the catalog generated no option for`() {
        val view = produce(Product(), publishedPrepacks = listOf(prepack(optionToken to 1L)))

        assertThat(view.prepacksByToken).isEmpty()
    }

    /**
     * The pack is priced by the same path as an option: the catalog fills the synthetic option's
     * price list with each geo's member prices already summed at the pack's ratio, and the price
     * provider only picks the geo.
     */
    @Test
    fun `prices a prepack from its synthetic option`() {
        val packPrice = ProductOption.Price(
            wholesalePrice = FaireMoney(amountCents = 4_000L, currency = "USD"),
            retailPrice = FaireMoney(amountCents = 8_000L, currency = "USD"),
        )
        every { productOptionPriceProvider.get(any<List<ProductOption>>()) } returns mapOf(
            prepackToken.id.toToken<PRODUCT_OPTION>() to packPrice,
        )

        val view = produce(
            Product(),
            ProductOption(token = prepackToken.id, type = ProductOption.Type.PRE_PACK),
            publishedPrepacks = listOf(prepack(optionToken to 1L)),
        )

        with(view.prepacksByToken.getValue(prepackToken)) {
            assertThat(wholesalePrice).isEqualTo(packPrice.wholesalePrice)
            assertThat(retailPrice).isEqualTo(packPrice.retailPrice)
        }
    }

    @Test
    fun `takes a preorder option's ship window from the option over the product`() {
        val view = produce(
            Product(expectedShipDate = PRODUCT_SHIP_DATE.millis, expectedShipWindowDays = 3L),
            preorderOption(optionToken, expectedShipDate = OPTION_SHIP_DATE.millis, expectedShipWindowDays = 5L),
        )

        assertThat(view.optionsByToken.getValue(optionToken).preorderShippingWindow)
            .isEqualTo(ShippingWindow(start = OPTION_SHIP_DATE, durationDays = 5))
    }

    @Test
    fun `falls back to the product's ship window for a preorder option with none of its own`() {
        val view = produce(
            Product(expectedShipDate = PRODUCT_SHIP_DATE.millis, expectedShipWindowDays = 3L),
            preorderOption(optionToken, expectedShipDate = null, expectedShipWindowDays = null),
        )

        assertThat(view.optionsByToken.getValue(optionToken).preorderShippingWindow)
            .isEqualTo(ShippingWindow(start = PRODUCT_SHIP_DATE, durationDays = 3))
    }

    @Test
    fun `does not fall back to the product's ship window when the product has mixed ship dates`() {
        val view = produce(
            Product(expectedShipDate = PRODUCT_SHIP_DATE.millis, expectedShipWindowDays = 3L, hasMixedShipDates = true),
            preorderOption(optionToken, expectedShipDate = null, expectedShipWindowDays = null),
        )

        assertThat(view.optionsByToken.getValue(optionToken).preorderShippingWindow).isNull()
    }

    @Test
    fun `leaves a preorder option with no ship date anywhere without a ship window`() {
        val view = produce(
            Product(),
            preorderOption(optionToken, expectedShipDate = null, expectedShipWindowDays = null),
        )

        assertThat(view.optionsByToken.getValue(optionToken).preorderShippingWindow).isNull()
    }

    @Test
    fun `leaves a preorder option whose ship window has ended without a ship window`() {
        clock.setNow(OPTION_SHIP_DATE.plusDays(6))

        val view = produce(
            Product(),
            preorderOption(optionToken, expectedShipDate = OPTION_SHIP_DATE.millis, expectedShipWindowDays = 5L),
        )

        assertThat(view.optionsByToken.getValue(optionToken).preorderShippingWindow).isNull()
    }

    @Test
    fun `leaves an option that ships immediately without a ship window`() {
        val view = produce(
            Product(expectedShipDate = PRODUCT_SHIP_DATE.millis, expectedShipWindowDays = 3L),
            preorderOption(optionToken, expectedShipDate = OPTION_SHIP_DATE.millis, expectedShipWindowDays = 5L)
                .copy(orderabilityType = OrderabilityType.IMMEDIATE),
        )

        assertThat(view.optionsByToken.getValue(optionToken).preorderShippingWindow).isNull()
    }

    @Test
    fun `takes a preorder prepack's ship window from its synthetic option`() {
        val view = produce(
            Product(),
            preorderOption(
                token = prepackToken.id.toToken(),
                expectedShipDate = OPTION_SHIP_DATE.millis,
                expectedShipWindowDays = 5L,
            ).copy(type = ProductOption.Type.PRE_PACK),
            publishedPrepacks = listOf(prepack(optionToken to 1L)),
        )

        assertThat(view.prepacksByToken.getValue(prepackToken).preorderShippingWindow)
            .isEqualTo(ShippingWindow(start = OPTION_SHIP_DATE, durationDays = 5))
    }

    @Test
    fun `reports no customizations for a product the brand has never offered one on`() {
        val view = produce(Product(), ProductOption(token = optionToken.id))

        assertThat(view.hasCustomizations).isFalse()
    }

    @Test
    fun `reports a customization the brand offers today`() {
        val view = produce(Product(customizations = listOf(customization(active = true))))

        assertThat(view.hasCustomizations).isTrue()
    }

    @Test
    fun `reports a customization the brand has since retired`() {
        val view = produce(Product(customizations = listOf(customization(active = false))))

        assertThat(view.hasCustomizations).isTrue()
    }

    private fun customization(active: Boolean): ProductCustomization = ProductCustomization(
        token = Token.generate<PRODUCT_CUSTOMIZATION>().id,
        active = active,
    )

    private fun prepack(vararg members: Pair<Token<PRODUCT_OPTION>, Long>): ProductCollection = ProductCollection(
        token = prepackToken.id,
        items = members.map { (memberToken, quantity) ->
            ProductCollectionItem(productOptionToken = memberToken.id, quantity = quantity)
        },
    )

    private fun forSaleOption(): ProductOption = ProductOption(
        token = optionToken.id,
        lifecycleState = LifecycleState.PUBLISHED,
        state = State.FOR_SALE,
    )

    private fun preorderOption(
        token: Token<PRODUCT_OPTION>,
        expectedShipDate: Long?,
        expectedShipWindowDays: Long?,
    ): ProductOption = ProductOption(
        token = token.id,
        orderabilityType = OrderabilityType.PREORDER,
        expectedShipDate = expectedShipDate,
        expectedShipWindowDays = expectedShipWindowDays,
    )

    private fun blackOption(
        token: Token<PRODUCT_OPTION>,
        size: String,
        soldInPrePacks: Boolean,
    ): ProductOption = ProductOption(
        token = token.id,
        soldInPrePacks = soldInPrePacks,
        variations = listOf(
            ProductVariation(name = "Color", value_ = "Black", type = ProductVariationType.COLOR),
            ProductVariation(name = "Size", value_ = size, type = ProductVariationType.SIZE),
        ),
    )

    /**
     * `ProductOptionsProducer` derives its map from `Product.options`, so the fixture puts the
     * options on both — some of the mapping reads the product to see an option's siblings.
     */
    private fun produce(
        product: Product,
        vararg options: ProductOption,
        publishedPrepacks: List<ProductCollection> = listOf(),
    ): SuggestedOrdersProductView = producer.produces(
        productPrepacks = ProductPrepacks(publishedPrepacks = publishedPrepacks),
        product = product.copy(options = options.toList()),
        productOptions = options.associateBy { it.token!!.toToken<PRODUCT_OPTION>() },
        sessionData = sessionData,
    )!!
}
