package com.faire.carts.actions

import com.faire.address.Country
import com.faire.address.GeoConstraints
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.api.isBadRequest
import com.faire.api.isIllegalArgumentException
import com.faire.brands.BrandEvent
import com.faire.carts.PrePackTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItems
import com.faire.carts.getSingleCartItem
import com.faire.carts.persistence.CartQueries
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.VariationFields
import com.faire.catalogs.products.createProductPrepackSettings
import com.faire.common.Token
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToFaireMoney
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.infra.FaireCdns.FASTLY_CDN_BASE_URL
import com.faire.localization.LocaleKey
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.StringTranslator
import com.faire.money.FakeConversionRateRetriever
import com.faire.persistence.Transactor
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.carts.UpdateCartResponseV2
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductCollection.State.DRAFT
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType.SIZE
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.UUID
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartPrePacksTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var prePackTestUtils: PrePackTestUtils

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var conversionRateRetriever: FakeConversionRateRetriever

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent
    private lateinit var productOptions: List<ProductOptionEvent>
    private lateinit var retailerUser: RetailerUserTester
    private lateinit var prePack: ProductCollectionEvent

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        val productOptionsPair = prePackTestUtils.makeProductWithVariations(
            brandToken = brand.token,
            variations = listOf(
                ProductVariation("size", "S", type = SIZE),
                ProductVariation("size", "M", type = SIZE),
                ProductVariation("size", "L", type = SIZE),
                ProductVariation("size", "XL", type = SIZE),
            ),
            wholesalePriceCents = 40_00L,
        )
        product = productOptionsPair.first
        productOptions = productOptionsPair.second

        prePack = prePackTestUtils.make1221PrePackFrom4OptionProduct(
            product,
            productOptions.getOption("S"),
            productOptions.getOption("M"),
            productOptions.getOption("L"),
            productOptions.getOption("XL"),
        )
    }

    @Test
    fun `add & remove overlapping prepacks from cart`() {
        val newOption = testSetupHelper.createProductOption(
            product.token,
            name = "XS",
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(40_00L, USD),
                    retailPrice = moneyOf(80_00L, USD),
                ),
            ),
            variationFieldsByLocale = mapOf(
                ENGLISH to VariationFields(styleName = "", styleGroupName = "XS"),
            ),
        )

        productOptions = productOptions + listOf(newOption)

        val prePackB = prePackTestUtils.make1221PrePackFrom4OptionProduct(
            product,
            productOptions.getOption("XS"),
            productOptions.getOption("S"),
            productOptions.getOption("M"),
            productOptions.getOption("L"),
        )

        retailerUser.addPrePackToCart(prePack.token)
        retailerUser.addPrePackToCart(prePackB.token)

        check1221PrePackCartQuantities(prePack, quantity = 1L, expectedCartItemCount = 2)
        check1221PrePackCartQuantities(prePackB, quantity = 1L, expectedCartItemCount = 2, isAlternatePack = true)

        retailerUser.addPrePackToCart(prePack.token, quantity = 2L)
        retailerUser.addPrePackToCart(prePackB.token, quantity = 3L)

        check1221PrePackCartQuantities(prePack, quantity = 2L, expectedCartItemCount = 2)
        check1221PrePackCartQuantities(prePackB, quantity = 3L, expectedCartItemCount = 2, isAlternatePack = true)
    }

    @Test
    fun `add to cart & remove from cart`() {
        retailerUser.addPrePackToCart(prePack.token)
        check1221PrePackCartQuantities(prePack, quantity = 1L)

        // Add another prepack to cart

        retailerUser.addPrePackToCart(prePack.token, quantity = 2L)

        check1221PrePackCartQuantities(prePack, quantity = 2L)

        // Remove a prepack from cart

        retailerUser.addPrePackToCart(prePack.token)

        check1221PrePackCartQuantities(prePack, quantity = 1L)

        // Remove all prepacks from cart

        retailerUser.addPrePackToCart(prePack.token, quantity = 0L)

        assertThat(retailerUser.getCart().brandCarts).isEmpty()
    }

    @Test
    fun `inactive collection cannot be added to cart`() {
        testSetupHelper.updateProductCollection(prePack.token) { event -> event.copy(state = DRAFT) }

        assertThatThrownBy {
            retailerUser.addPrePackToCart(prePack.token)
        }.isBadRequest("Collection ${prePack.token} is inactive")
    }

    @Test
    fun `product collection token must be set for options that are in prepacks`() {
        val option = productOptions.first()
        assertThatThrownBy {
            retailerUser.updateCart(
                UpdateCartRequestV2(
                    items = listOf(
                        UpdateCartRequestV2.CartItemForUpdate(
                            brandToken = product.brandToken.id,
                            productToken = product.token.id,
                            productOptionToken = option.token.id,
                            quantity = 1L,
                        ),
                    ),
                ),
            )
        }.isBadRequest("Product option ${option.name} (${option.token}) must be added as part of a prepack")
    }

    @Test
    fun `pre-pack update cart errors use a localized variation value`() {
        val option = productOptions.first()
        val sizeStringId = LocalizableStringIdentifier(UUID.randomUUID())
        testSetupHelper.updateProductOption(option.token) { event ->
            event.copy(
                productVariations = event.productVariations.map { it.copy(valueLocalizableStringId = sizeStringId) },
            )
        }
        testSetupHelper.seedVariationValueTranslation(
            productToken = product.token,
            valueLocalizableStringId = sizeStringId,
            sourceText = "S",
            localeKey = LocaleKey.FRENCH,
            text = "P",
        )

        retailerUser.setLocale(LocaleKey.FRENCH)
        val expectedMessage = stringTranslator.get(
            LocaleKey.FRENCH,
            "cart.errors.product_option_prepack",
            "P",
            option.token,
        )

        assertThatThrownBy {
            retailerUser.updateCart(
                UpdateCartRequestV2(
                    items = listOf(
                        UpdateCartRequestV2.CartItemForUpdate(
                            productOptionToken = option.token.id,
                            quantity = 1L,
                        ),
                    ),
                ),
            )
        }.isBadRequest(expectedMessage)
    }

    @Test
    fun `prepack items must be added together`() {
        val option = productOptions.first()
        assertThatThrownBy {
            retailerUser.updateCart(
                UpdateCartRequestV2(
                    items = listOf(
                        UpdateCartRequestV2.CartItemForUpdate(
                            brandToken = brand.token.id,
                            productToken = product.token.id,
                            productOptionToken = option.token.id,
                            productCollectionToken = prePack.token.id,
                            quantity = 1L,
                        ),
                    ),
                ),
            )
        }.isBadRequest()
            .hasMessageStartingWith("Missing ")
            .hasMessageEndingWith(" from prepack ${prePack.token}")
    }

    @Test
    fun `prepack ratios are enforced during cart updates`() {
        assertThatThrownBy {
            add1221PrePackOptionsToCart(product, productOptions, prePack, 1L, 1L, 2L, 1L)
        }.isBadRequest("Invalid quantity for ${productOptions.getOption("M").token}: 1 is not a multiple of 2")

        assertThatThrownBy {
            add1221PrePackOptionsToCart(product, productOptions, prePack, 1L, 2L, 2L, 3L)
        }.isBadRequest()
            .hasMessageStartingWith("Prepack size ratios not expected: ")

        assertThatThrownBy {
            add1221PrePackOptionsToCart(product, productOptions, prePack, 1L, 0L, 2L, 0L)
        }.isBadRequest()
            .hasMessageStartingWith("Prepack size ratios not expected: ")
    }

    @Test
    fun `prepack items can be added individually if ratio is respected`() {
        add1221PrePackOptionsToCart(product, productOptions, prePack, 3L, 6L, 6L, 3L)
        check1221PrePackCartQuantities(prePack, quantity = 3L)

        add1221PrePackOptionsToCart(product, productOptions, prePack, 2L, 4L, 4L, 2L)
        check1221PrePackCartQuantities(prePack, quantity = 2L)

        add1221PrePackOptionsToCart(product, productOptions, prePack, 5L, 10L, 10L, 5L)
        check1221PrePackCartQuantities(prePack, quantity = 5L)
    }

    @Test
    fun `double variation product prepack in cart`() {
        val (doubleVarProduct, doubleVarProductOptions) = prePackTestUtils.makeProductWithVariations(
            brandToken = brand.token,
            variations = listOf(
                ProductVariation("color", "red"),
                ProductVariation("color", "green"),
                ProductVariation("size", "S", type = SIZE),
                ProductVariation("size", "M", type = SIZE),
                ProductVariation("size", "L", type = SIZE),
                ProductVariation("size", "XL", type = SIZE),
            ),
            wholesalePriceCents = 40_00L,
        )

        val redPack = testSetupHelper.createProductCollection(
            token = Token.generate(),
            brandToken = brand.token,
            description = "3–2–1; S–L",
            prepackItems = listOf(
                ProductCollectionEvent.Item(
                    token = Token.generate(),
                    productOptionToken = doubleVarProductOptions.getOption("S", "red").token,
                    productToken = doubleVarProduct.token,
                    quantity = 3L,
                ),
                ProductCollectionEvent.Item(
                    token = Token.generate(),
                    productOptionToken = doubleVarProductOptions.getOption("M", "red").token,
                    productToken = doubleVarProduct.token,
                    quantity = 2L,
                ),
                ProductCollectionEvent.Item(
                    token = Token.generate(),
                    productOptionToken = doubleVarProductOptions.getOption("L", "red").token,
                    productToken = doubleVarProduct.token,
                    quantity = 1L,
                ),
            ),
        )

        with(retailerUser.addPrePackToCart(redPack.token).getSingleCartItem()) {
            assertThat(quantity).isEqualTo(1)
            assertThat(price).isEqualTo(moneyOf(240_00L, USD))
            assertThat(retailPrice).isEqualTo(moneyOf(480_00L, USD))
            assertThat(totalPrice).isEqualTo(moneyOf(240_00L, USD))
            assertThat(productToken).isEqualTo(doubleVarProduct.token.id)
            assertThat(name).isEqualTo(doubleVarProduct.name)
            assertThat(styleName).isEqualTo("red")
            assertThat(styleGroupName).isEqualTo("Prepack 3–2–1; S–L")
            assertThat(minOrderQuantity).isEqualTo(1)
        }
    }

    @Test
    fun `triple variation product prepack in cart`() {
        val (tripleVarProduct, tripleVarProductOptions) = prePackTestUtils.makeProductWithVariations(
            brandToken = brand.token,
            variations = listOf(
                ProductVariation("color", "red"),
                ProductVariation("color", "green"),
                ProductVariation("ink color", "silver"),
                ProductVariation("ink color", "gold"),
                ProductVariation("size", "S", type = SIZE),
                ProductVariation("size", "M", type = SIZE),
                ProductVariation("size", "L", type = SIZE),
                ProductVariation("size", "XL", type = SIZE),
            ),
            wholesalePriceCents = 40_00L,
        )

        val redSilverPack = testSetupHelper.createProductCollection(
            token = Token.generate(),
            brandToken = brand.token,
            description = "3–2–1; S–L",
            prepackItems = listOf(
                ProductCollectionEvent.Item(
                    token = Token.generate(),
                    productOptionToken = tripleVarProductOptions.getOption("S", "red", "silver").token,
                    productToken = tripleVarProduct.token,
                    quantity = 3L,
                ),
                ProductCollectionEvent.Item(
                    token = Token.generate(),
                    productOptionToken = tripleVarProductOptions.getOption("M", "red", "silver").token,
                    productToken = tripleVarProduct.token,
                    quantity = 2L,
                ),
                ProductCollectionEvent.Item(
                    token = Token.generate(),
                    productOptionToken = tripleVarProductOptions.getOption("L", "red", "silver").token,
                    productToken = tripleVarProduct.token,
                    quantity = 1L,
                ),
            ),
        )

        with(retailerUser.addPrePackToCart(redSilverPack.token).getSingleCartItem()) {
            assertThat(quantity).isEqualTo(1)
            assertThat(price).isEqualTo(moneyOf(240_00L, USD))
            assertThat(retailPrice).isEqualTo(moneyOf(480_00L, USD))
            assertThat(totalPrice).isEqualTo(moneyOf(240_00L, USD))
            assertThat(productToken).isEqualTo(tripleVarProduct.token.id)
            assertThat(name).isEqualTo(tripleVarProduct.name)
            assertThat(styleName).isEqualTo("red, silver")
            assertThat(styleGroupName).isEqualTo("Prepack 3–2–1; S–L")
            assertThat(minOrderQuantity).isEqualTo(1)
        }
    }

    @Test
    @RunJobs
    fun `prepack cart item images prioritize product option images`() {
        val imageUrls = productOptions.map { "$FASTLY_CDN_BASE_URL/products/${it.token}.png" }

        retailerUser.addPrePackToCart(prePack.token)

        // Which option image we return doesn't seem to be deterministic
        assertThat(imageUrls).contains(retailerUser.getCart().getSingleCartItem().image!!.url)
    }

    @Test
    fun `prepack cart item addedToCartAt follows the merged prepack members on add and re-add`() {
        val firstAddedAt = clock.currentTimeMillis()
        retailerUser.addPrePackToCart(prePack.token)
        assertThat(retailerUser.getCart().getSingleCartItem().addedToCartAt).isEqualTo(firstAddedAt)

        clock.advance(1, TimeUnit.MINUTES)
        retailerUser.addPrePackToCart(prePack.token, quantity = 0L)

        clock.advance(1, TimeUnit.MINUTES)
        val reAddedAt = clock.currentTimeMillis()
        retailerUser.addPrePackToCart(prePack.token)
        assertThat(retailerUser.getCart().getSingleCartItem().addedToCartAt).isEqualTo(reAddedAt)
    }

    @Test
    fun `can mark prepacks as saved for later`() {
        retailerUser.addPrePackToCart(prePack.token)
        check1221PrePackCartQuantities(prePack, quantity = 1L)

        assertThat(retailerUser.getCart().brandCarts.single().savedForLater).isFalse()

        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        brandToken = brand.token.id,
                        productOptionToken = prePack.token.id,
                        quantity = 1L,
                        savedForLater = true,
                    ),
                ),
            ),
        )

        check1221PrePackCartQuantities(prePack, quantity = 1L)
        assertThat(retailerUser.getCart().brandCarts.single().savedForLater).isTrue()

        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        brandToken = brand.token.id,
                        productOptionToken = prePack.token.id,
                        quantity = 1L,
                        savedForLater = false,
                    ),
                ),
            ),
        )

        check1221PrePackCartQuantities(prePack, quantity = 1L)
        assertThat(retailerUser.getCart().brandCarts.single().savedForLater).isFalse()
    }

    @Test
    fun `options in inactive prepacks can be added to cart individually`() {
        testSetupHelper.updateProductCollection(prePack.token) { event -> event.copy(state = DRAFT) }

        val option = productOptions.first()
        val response = retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        brandToken = brand.token.id,
                        productToken = product.token.id,
                        productOptionToken = option.token.id,
                        quantity = 7L,
                    ),
                ),
            ),
        )

        with(response.getSingleCartItem()) {
            assertThat(quantity).isEqualTo(7L)
            assertThat(price).isEqualTo(moneyOf(40_00L, USD))
            assertThat(productToken).isEqualTo(product.token.id)
            assertThat(productCollectionToken).isNull()
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(includesTester).isFalse()
        }
    }

    @Test
    fun `draft-only prepack option cannot be added individually when open sizing is disabled`() {
        testSetupHelper.updateProductCollection(prePack.token) { event -> event.copy(state = DRAFT) }
        serviceEventFixture.createProductPrepackSettings(
            productToken = product.token,
            enableOpenSizingForUnpublishedPrePacks = false,
        )

        val option = productOptions.first()
        assertThatThrownBy {
            retailerUser.updateCart(
                UpdateCartRequestV2(
                    items = listOf(
                        UpdateCartRequestV2.CartItemForUpdate(
                            brandToken = brand.token.id,
                            productToken = product.token.id,
                            productOptionToken = option.token.id,
                            quantity = 7L,
                        ),
                    ),
                ),
            )
        }.isBadRequest("Product option ${option.name} (${option.token}) is not currently available for purchase")
    }

    @Test
    fun `draft-only prepack option can be added individually when open sizing is explicitly enabled`() {
        testSetupHelper.updateProductCollection(prePack.token) { event -> event.copy(state = DRAFT) }
        serviceEventFixture.createProductPrepackSettings(
            productToken = product.token,
            enableOpenSizingForUnpublishedPrePacks = true,
        )

        val option = productOptions.first()
        val response = retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        brandToken = brand.token.id,
                        productToken = product.token.id,
                        productOptionToken = option.token.id,
                        quantity = 7L,
                    ),
                ),
            ),
        )

        with(response.getSingleCartItem()) {
            assertThat(quantity).isEqualTo(7L)
            assertThat(productCollectionToken).isNull()
        }
    }

    @Test
    fun `published prepack option is unaffected by open sizing settings even when disabled`() {
        serviceEventFixture.createProductPrepackSettings(
            productToken = product.token,
            enableOpenSizingForUnpublishedPrePacks = false,
        )

        retailerUser.addPrePackToCart(prePack.token)

        check1221PrePackCartQuantities(prePack, quantity = 1L)
    }

    @Test
    fun `out-of-stock published prepack cannot be added to cart`() {
        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("M"), InventoryQuantity.Quantity(1L))

        assertThatThrownBy {
            retailerUser.addPrePackToCart(prePack.token)
        }.isBadRequest("Prepack 1–2–2–1 (${prePack.token}) is not currently available for purchase")
    }

    @Test
    fun `sizes of an out-of-stock published prepack can be added individually when open sizing is enabled`() {
        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("M"), InventoryQuantity.Quantity(0L))
        // Catalogs clears soldInPrePacks once the only prepack holding these sizes is unsellable.
        for (option in productOptions) {
            testSetupHelper.updateProductOption(option.token) { it.copy(soldInPrePacks = false) }
        }
        serviceEventFixture.createProductPrepackSettings(
            productToken = product.token,
            enableOpenSizingForUnpublishedPrePacks = true,
        )

        val response = addSingleOptionToCart(productOptions.getOption("S"), quantity = 7L)

        with(response.getSingleCartItem()) {
            assertThat(quantity).isEqualTo(7L)
            assertThat(productCollectionToken).isNull()
        }
    }

    @Test
    fun `sizes of an out-of-stock published prepack cannot be added individually when open sizing is disabled`() {
        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("M"), InventoryQuantity.Quantity(0L))
        serviceEventFixture.createProductPrepackSettings(
            productToken = product.token,
            enableOpenSizingForUnpublishedPrePacks = false,
        )
        val option = productOptions.getOption("S")

        assertThatThrownBy {
            addSingleOptionToCart(option, quantity = 7L)
        }.isBadRequest("Product option ${option.name} (${option.token}) is not currently available for purchase")
    }

    @Test
    fun `continue-selling prepack with an out-of-stock size can still be added to cart`() {
        testSetupHelper.updateProduct(product.token) { it.copy(allowSalesWhenOutOfStock = true) }
        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("M"), InventoryQuantity.Quantity(0L))

        retailerUser.addPrePackToCart(prePack.token)

        check1221PrePackCartQuantities(prePack, quantity = 1L)
    }

    @Test
    fun `get lean cart`() {
        retailerUser.addPrePackToCart(prePack.token)
        val cart = retailerUser.getLeanCart().cart!!
        val cartFromOrderDataResponse = retailerUser.getOrderCartData(retailerUser.cartToken).cart

        assertThat(cart)
            .usingRecursiveComparison()
            .ignoringCollectionOrder()
            .ignoringFields("hashCode", "items")
            .isEqualTo(cartFromOrderDataResponse)
        assertThat(cart.items)
            .usingRecursiveComparison()
            .ignoringCollectionOrder()
            .ignoringFields("hashCode")
            .isEqualTo(cartFromOrderDataResponse!!.items)

        // GetLeanCart does not combine prepack items.
        with(cart) {
            assertThat(items).hasSize(4)
            assertThat(items).allSatisfy { item ->
                assertThat(item.productCollectionToken).isEqualTo(prePack.token.id)
                assertThat(item.productToken).isEqualTo(product.token.id)
            }
            assertThat(items.map { it.quantity }).containsExactlyInAnyOrder(1, 2, 2, 1)
        }
    }

    @ParameterizedTest
    @MethodSource("retailerGeoTestCases")
    fun `verify geo-specific pricing in cart`(retailerCountry: Country, expectedTotal: FaireMoney) {
        conversionRateRetriever.configureRate(EUR, USD, 0.5)

        val prePack = prePackTestUtils.makePrepackWithGeoSpecificPricing(brand.token)
        val retailerUser = retailerUserTesterFactory.create(country = retailerCountry)

        val cartResponse = retailerUser.addPrePackToCart(prePack.token)
        with(cartResponse.brandCarts.single()) {
            // Each item in the collection is added individually as a separate cart item.
            assertThat(cartItems).hasSize(1)
            assertThat(total).isEqualToFaireMoney(expectedTotal)

            assertThat(cartItems.map { it.value.productOptionToken }).containsExactlyInAnyOrder(prePack.token.id)
        }
    }

    @Test
    fun `can't add a prepack with multiple currencies (invalid) to cart`() {
        val retailerUserTester = retailerUserTesterFactory.create(country = Country.ITA, currency = CurrencyUnit.EUR)
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOptionSmall = testSetupHelper.createProductOption(
            name = "small",
            productToken = product.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(21_00L, CurrencyUnit.USD),
                    retailPrice = moneyOf(21_00L * 2, CurrencyUnit.USD),
                ),
            ),
            variationFieldsByLocale = mapOf(
                LocaleKey.ENGLISH to VariationFields(
                    styleName = "small",
                    styleGroupName = "size",
                ),
            ),
        )

        val productOptionMedium = testSetupHelper.createProductOption(
            name = "medium",
            productToken = product.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(22_00L, CurrencyUnit.USD),
                    retailPrice = moneyOf(22_00L * 2, CurrencyUnit.USD),
                ),
                ProductOption.Price(
                    geoConstraint = GeoConstraints.EU_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(40_00L, CurrencyUnit.EUR),
                    retailPrice = moneyOf(40_00L * 2, CurrencyUnit.EUR),
                ),
            ),
            variationFieldsByLocale = mapOf(
                LocaleKey.ENGLISH to VariationFields(
                    styleName = "medium",
                    styleGroupName = "size",
                ),
            ),
        )

        val prepack = prePackTestUtils.makePrePackFrom2OptionProduct(product, productOptionSmall, productOptionMedium)
        assertThatThrownBy { retailerUserTester.addPrePackToCart(prepack.token) }.isIllegalArgumentException()

        val cartToken = retailerUserTester.cartToken
        with(retailerUserTester.getCart(cartToken)) {
            assertThat(brandCarts).isEmpty()
        }
    }

    // Check cart state for 1–2–2–1 prepacks
    private fun check1221PrePackCartQuantities(
        collection: ProductCollectionEvent,
        quantity: Long,
        expectedCartItemCount: Int = 1,
        isAlternatePack: Boolean = false,
    ) {
        val items = retailerUser.getCart().getAllCartItems()
        assertThat(items).hasSize(expectedCartItemCount)

        with(items.single { it.productCollectionToken == collection.token.id }) {
            assertThat(quantity).isEqualTo(quantity)
            assertThat(price).isEqualTo(moneyOf(240_00L, USD))
            assertThat(retailPrice).isEqualTo(moneyOf(480_00L, USD))
            assertThat(prepackUnitWholesalePrice).isEqualTo(moneyOf(40_00L, USD))
            assertThat(prepackUnitRetailPrice).isEqualTo(moneyOf(80_00L, USD))
            assertThat(productToken).isEqualTo(product.token.id)

            assertThat(name).isEqualTo(product.name)
            assertThat(styleName).isNull()
            assertThat(styleGroupName).isEqualTo("Prepack 1–2–2–1")
            assertThat(minOrderQuantity).isEqualTo(1)
        }

        // Most tests have a 1–2–2–1; S–XL prepack. Some have a 1–2–2–1; XS–L prepack as well
        if (isAlternatePack) {
            checkUngroupedOptionCartQuantities(
                productOptions,
                collection,
                quantityXS = quantity * 1L,
                quantityS = quantity * 2L,
                quantityM = quantity * 2L,
                quantityL = quantity * 1L,
                quantityXL = null,
            )
        } else {
            checkUngroupedOptionCartQuantities(
                productOptions,
                collection,
                quantityXS = null,
                quantityS = quantity * 1L,
                quantityM = quantity * 2L,
                quantityL = quantity * 2L,
                quantityXL = quantity * 1L,
            )
        }
    }

    private fun checkUngroupedOptionCartQuantities(
        prePackProductOptions: List<ProductOptionEvent>,
        collection: ProductCollectionEvent,
        quantityXS: Long?,
        quantityS: Long?,
        quantityM: Long,
        quantityL: Long?,
        quantityXL: Long?,
    ) {
        transactor.callReplicaReadOnly { session ->
            val dbCart = CartQueries.findByToken(session, retailerUser.cartToken)
            val dbCartItems = dbCart.getItems(includeDeleted = true)

            if (quantityXS != null) {
                assertThat(
                    dbCartItems.single { cartItem ->
                        cartItem.productOption.token == prePackProductOptions.getOption("XS").token &&
                            cartItem.productCollectionToken == collection.token
                    }.quantity,
                ).isEqualTo(quantityXS)
            }
            if (quantityS != null) {
                assertThat(
                    dbCartItems.single { cartItem ->
                        cartItem.productOption.token == prePackProductOptions.getOption("S").token &&
                            cartItem.productCollectionToken == collection.token
                    }.quantity,
                ).isEqualTo(quantityS)
            }
            assertThat(
                dbCartItems.single { cartItem ->
                    cartItem.productOption.token == prePackProductOptions.getOption("M").token &&
                        cartItem.productCollectionToken == collection.token
                }.quantity,
            )
                .isEqualTo(quantityM)
            if (quantityL != null) {
                assertThat(
                    dbCartItems.single { cartItem ->
                        cartItem.productOption.token == prePackProductOptions.getOption("L").token &&
                            cartItem.productCollectionToken == collection.token
                    }.quantity,
                ).isEqualTo(quantityL)
            }
            if (quantityXL != null) {
                assertThat(
                    dbCartItems.single { cartItem ->
                        cartItem.productOption.token == prePackProductOptions.getOption("XL").token &&
                            cartItem.productCollectionToken == collection.token
                    }.quantity,
                ).isEqualTo(quantityXL)
            }
        }
    }

    private fun List<ProductOptionEvent>.getOption(size: String): ProductOptionEvent {
        return single { productOption ->
            productOption.variationFieldsByLocale.getValue(ENGLISH) == VariationFields(styleName = "", styleGroupName = size)
        }
    }

    private fun List<ProductOptionEvent>.getOption(size: String, color: String): ProductOptionEvent {
        return single { productOption ->
            productOption.variationFieldsByLocale.getValue(ENGLISH) == VariationFields(styleName = color, styleGroupName = size)
        }
    }

    private fun List<ProductOptionEvent>.getOption(size: String, color: String, inkColor: String): ProductOptionEvent {
        return single { productOption ->
            productOption.variationFieldsByLocale.getValue(ENGLISH) ==
                VariationFields(styleName = "$color, $inkColor", styleGroupName = size)
        }
    }

    private fun addSingleOptionToCart(option: ProductOptionEvent, quantity: Long): UpdateCartResponseV2 =
        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        brandToken = brand.token.id,
                        productToken = product.token.id,
                        productOptionToken = option.token.id,
                        quantity = quantity,
                    ),
                ),
            ),
        )

    private fun add1221PrePackOptionsToCart(
        product: ProductEvent,
        productOptions: List<ProductOptionEvent>,
        collection: ProductCollectionEvent,
        quantity1: Long,
        quantity2: Long,
        quantity3: Long,
        quantity4: Long,
    ): UpdateCartResponseV2 {
        return retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        brandToken = product.brandToken.id,
                        productToken = product.token.id,
                        productOptionToken = productOptions.getOption("S").token.id,
                        productCollectionToken = collection.token.id,
                        quantity = quantity1,
                    ),
                    UpdateCartRequestV2.CartItemForUpdate(
                        brandToken = product.brandToken.id,
                        productToken = product.token.id,
                        productOptionToken = productOptions.getOption("M").token.id,
                        productCollectionToken = collection.token.id,
                        quantity = quantity2,
                    ),
                    UpdateCartRequestV2.CartItemForUpdate(
                        brandToken = product.brandToken.id,
                        productToken = product.token.id,
                        productOptionToken = productOptions.getOption("L").token.id,
                        productCollectionToken = collection.token.id,
                        quantity = quantity3,
                    ),
                    UpdateCartRequestV2.CartItemForUpdate(
                        brandToken = product.brandToken.id,
                        productToken = product.token.id,
                        productOptionToken = productOptions.getOption("XL").token.id,
                        productCollectionToken = collection.token.id,
                        quantity = quantity4,
                    ),
                ),
            ),
        )
    }

    companion object {
        @JvmStatic
        fun retailerGeoTestCases(): List<Arguments> {
            return listOf(
                Arguments.of(Country.FRA, moneyOf(36_00, EUR)),
                Arguments.of(Country.GBR, moneyOf(30_00, GBP)),
                Arguments.of(Country.USA, moneyOf(24_00, USD)),
            )
        }
    }
}
