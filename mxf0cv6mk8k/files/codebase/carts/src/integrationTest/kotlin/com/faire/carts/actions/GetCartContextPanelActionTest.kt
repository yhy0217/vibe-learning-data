package com.faire.carts.actions

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItems
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.BrandUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.VariationFields
import com.faire.common.toToken
import com.faire.core.context_panel.ProductTile
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.LocaleKey.Companion.PORTUGUESE
import com.faire.localization.StringTranslator
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.MESSENGER_CONTEXT_PANEL)
internal class GetCartContextPanelActionTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var stringTranslator: StringTranslator

    private lateinit var brand: BrandEvent
    private lateinit var productDefaultOption: ProductEvent
    private lateinit var defaultOption: ProductOptionEvent
    private lateinit var productSingleOption: ProductEvent
    private lateinit var redOption: ProductOptionEvent
    private lateinit var productMultipleOptions: ProductEvent
    private lateinit var redCottonSmallOption: ProductOptionEvent
    private lateinit var imageUrl: String

    @BeforeEach
    fun setUp() {
        brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val productImage = testSetupHelper.createImage()
        productDefaultOption = testSetupHelper.publishProduct(
            name = "Default Option",
            translatedNames = mapOf(
                ENGLISH to "en:Default Option",
                PORTUGUESE to "pt:Default Option",
                FRENCH to "fr:Default Option",
            ),
            unitMultiplier = 10L,
            brandToken = brand.token,
            imageToken = productImage.token!!.toToken(),
        )
        val optionImage = testSetupHelper.createImage()
        defaultOption = testSetupHelper.createProductOption(
            productToken = productDefaultOption.token,
            bestImage = optionImage,
        )
        productSingleOption = testSetupHelper.publishProduct(
            name = "Single Option",
            translatedNames = mapOf(
                ENGLISH to "en:Single Option",
                PORTUGUESE to "pt:Single Option",
                FRENCH to "fr:Single Option",
            ),
            unitMultiplier = 1L,
            brandToken = brand.token,
            imageToken = productImage.token!!.toToken(),
        )
        redOption = testSetupHelper.createProductOption(
            productToken = productSingleOption.token,
            bestImage = optionImage,
            variationFieldsByLocale = mapOf(
                ENGLISH to VariationFields("red", ""),
                PORTUGUESE to VariationFields("pt:red", ""),
                FRENCH to VariationFields("fr:red", ""),
            ),
        )
        productMultipleOptions = testSetupHelper.publishProduct(
            name = "Multiple Options",
            translatedNames = mapOf(
                ENGLISH to "en:Multiple Options",
                PORTUGUESE to "pt:Multiple Options",
                FRENCH to "fr:Multiple Options",
            ),
            unitMultiplier = 2L,
            brandToken = brand.token,
            imageToken = productImage.token!!.toToken(),
        )
        redCottonSmallOption = testSetupHelper.createProductOption(
            productToken = productMultipleOptions.token,
            bestImage = optionImage,
            variationFieldsByLocale = mapOf(
                ENGLISH to VariationFields("red, cotton", "small"),
                PORTUGUESE to VariationFields("pt:red, pt:cotton", "pt:small"),
                FRENCH to VariationFields("fr:red, fr:cotton", "fr:small"),
            ),
        )

        imageUrl = optionImage.url!!
    }

    @Test
    @RunJobs
    fun `getCartContextPanel returns English data`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brandUser = brandUserTesterFactory.create(brandToken = brand.token)

        val noProductsCartSection = retailerUser.getCartContextPanel(brand.token, retailerUser.retailerToken).cartSection
        assertThat(noProductsCartSection).isNotNull()
        assertThat(noProductsCartSection?.products).isEmpty()
        val brandNoProductsCartSection = brandUser.getCartContextPanel(brand.token, retailerUser.retailerToken).cartSection
        assertThat(brandNoProductsCartSection).isNotNull()
        assertThat(brandNoProductsCartSection?.products).isEmpty()

        retailerUser.addToCart(productDefaultOption, defaultOption, 30L)
        retailerUser.addToCart(productSingleOption, redOption, 10L)
        val allCartItems = retailerUser.addToCart(productMultipleOptions, redCottonSmallOption, 20L).getAllCartItems()

        val defaultOptionCartItemToken = allCartItems.single { it.productOptionToken == defaultOption.token.id }.token!!
        val singleOptionCartItemToken = allCartItems.single { it.productOptionToken == redOption.token.id }.token!!
        val multipleOptionsCartItemToken =
            allCartItems.single { it.productOptionToken == redCottonSmallOption.token.id }.token!!

        val cartSection = retailerUser.getCartContextPanel(brand.token, retailerUser.retailerToken).cartSection
        val brandCartSection = brandUser.getCartContextPanel(brand.token, retailerUser.retailerToken).cartSection

        assertThat(cartSection).isNotNull()
        assertThat(brandCartSection).isNotNull()

        assertThat(cartSection!!.buttonText).isEqualTo("View cart")
        assertThat(cartSection.buttonUrl).isEqualTo("https://www.faire.com/cart?brand=${brand.token}")
        assertThat(brandCartSection!!.buttonText).isNull()
        assertThat(brandCartSection.buttonUrl).isNull()

        val products = cartSection.products
        // Retailers have ctaLink populated but brands do not
        assertThat(products.map { it.copy(ctaLink = null) })
            .hasSize(3)
            .isEqualTo(brandCartSection.products)

        val expectedProductDefaultOption = ProductTile(
            token = productDefaultOption.token.id,
            title = "en:Default Option",
            firstDescriptionLines = listOf(),
            secondDescriptionLines = listOf("Qty: 30 units (3 cases)"),
            imageUrl = imageUrl,
            ctaLink = "https://www.faire.com/product/${productDefaultOption.token.id}",
            quantity = "Qty: 30 units (3 cases)",
            itemTotal = "$300",
            includesTester = false,
        )
        val expectedProductSingleOption = ProductTile(
            token = productSingleOption.token.id,
            title = "en:Single Option",
            firstDescriptionLines = listOf("red"),
            secondDescriptionLines = listOf("Qty: 10 units"),
            imageUrl = imageUrl,
            ctaLink = "https://www.faire.com/product/${productSingleOption.token.id}",
            quantity = "Qty: 10 units",
            itemTotal = "$100",
            includesTester = false,
        )
        val expectedProductMultipleOptions = ProductTile(
            token = productMultipleOptions.token.id,
            title = "en:Multiple Options",
            firstDescriptionLines = listOf("red / cotton / small"),
            secondDescriptionLines = listOf("Qty: 20 units (10 cases)"),
            imageUrl = imageUrl,
            ctaLink = "https://www.faire.com/product/${productMultipleOptions.token.id}",
            quantity = "Qty: 20 units (10 cases)",
            itemTotal = "$200",
            includesTester = false,
        )
        assertThat(products).containsExactlyInAnyOrder(
            expectedProductDefaultOption,
            expectedProductSingleOption,
            expectedProductMultipleOptions,
        )

        retailerUser.removeFromCart(singleOptionCartItemToken.toToken())
        val itemRemovedCartSection = retailerUser.getCartContextPanel(brand.token, retailerUser.retailerToken).cartSection
        val brandItemRemovedCartSection = brandUser.getCartContextPanel(brand.token, retailerUser.retailerToken).cartSection

        assertThat(itemRemovedCartSection).isNotNull()
        assertThat(brandItemRemovedCartSection).isNotNull()
        val productsAfterRemoval = itemRemovedCartSection!!.products
        // Retailers have ctaLink populated but brands do not
        assertThat(productsAfterRemoval.map { it.copy(ctaLink = null) })
            .hasSize(2)
            .isEqualTo(brandItemRemovedCartSection!!.products)
        assertThat(productsAfterRemoval).containsExactlyInAnyOrder(
            expectedProductDefaultOption,
            expectedProductMultipleOptions,
        )

        retailerUser.removeFromCart(defaultOptionCartItemToken.toToken())
        retailerUser.removeFromCart(multipleOptionsCartItemToken.toToken())

        val emptyCartSection = retailerUser.getCartContextPanel(brand.token, retailerUser.retailerToken).cartSection
        assertThat(emptyCartSection).isNotNull()
        assertThat(emptyCartSection?.products).isEmpty()
        val brandEmptyCartSection = brandUser.getCartContextPanel(brand.token, retailerUser.retailerToken).cartSection
        assertThat(brandEmptyCartSection).isNotNull()
        assertThat(brandEmptyCartSection?.products).isEmpty()
    }

    @Test
    @RunJobs
    fun `getCartContextPanel returns localized data`() {
        val retailerUser = retailerUserTesterFactory.create(localeKey = PORTUGUESE)
        val brandUser = brandUserTesterFactory.create(localeKey = FRENCH, brandToken = brand.token)

        retailerUser.addToCart(productDefaultOption, defaultOption, 30L)
        retailerUser.addToCart(productSingleOption, redOption, 10L)
        retailerUser.addToCart(productMultipleOptions, redCottonSmallOption, 20L)

        val cartSection = retailerUser.getCartContextPanel(brand.token, retailerUser.retailerToken).cartSection

        assertThat(cartSection).isNotNull()
        assertThat(cartSection!!.buttonText).isEqualTo(stringTranslator.get(PORTUGUESE, "context_panel.cart.button_text"))
        val products = cartSection.products
        assertThat(products).hasSize(3)

        val actualProductDefaultOption = products.single { it.token == productDefaultOption.token.id }
        with(actualProductDefaultOption) {
            assertThat(title).isEqualTo("pt:Default Option")
            assertThat(firstDescriptionLines).isEmpty()
        }
        val actualProductSingleOption = products.single { it.token == productSingleOption.token.id }
        with(actualProductSingleOption) {
            assertThat(title).isEqualTo("pt:Single Option")
            assertThat(firstDescriptionLines).containsOnly("pt:red")
        }
        val actualProductMultipleOptions = products.single { it.token == productMultipleOptions.token.id }
        with(actualProductMultipleOptions) {
            assertThat(title).isEqualTo("pt:Multiple Options")
            assertThat(firstDescriptionLines).containsOnly("pt:red / pt:cotton / pt:small")
        }

        val brandCartSection = brandUser.getCartContextPanel(brand.token, retailerUser.retailerToken).cartSection
        assertThat(brandCartSection).isNotNull()
        val brandProducts = brandCartSection!!.products
        assertThat(brandProducts).hasSize(3)

        val actualBrandProductDefaultOption = brandProducts.single { it.token == productDefaultOption.token.id }
        with(actualBrandProductDefaultOption) {
            assertThat(title).isEqualTo("fr:Default Option")
            assertThat(firstDescriptionLines).isEmpty()
        }
        val actualBrandProductSingleOption = brandProducts.single { it.token == productSingleOption.token.id }
        with(actualBrandProductSingleOption) {
            assertThat(title).isEqualTo("fr:Single Option")
            assertThat(firstDescriptionLines).containsOnly("fr:red")
        }
        val actualBrandProductMultipleOptions = brandProducts.single { it.token == productMultipleOptions.token.id }
        with(actualBrandProductMultipleOptions) {
            assertThat(title).isEqualTo("fr:Multiple Options")
            assertThat(firstDescriptionLines).containsOnly("fr:red / fr:cotton / fr:small")
        }
    }

    @Test
    @RunJobs
    fun `getCartContextPanel returns default data if there is no localized entry`() {
        val retailerUser = retailerUserTesterFactory.create(localeKey = FRENCH)
        val brandUser = brandUserTesterFactory.create(localeKey = FRENCH, brandToken = brand.token)

        val portugueseProduct = testSetupHelper.publishProduct(
            name = "Portuguese Product",
            translatedNames = mapOf(
                PORTUGUESE to "pt:Portuguese Product",
            ),
            unitMultiplier = 1L,
            brandToken = brand.token,
        )
        val portugueseOption = testSetupHelper.createProductOption(
            productToken = portugueseProduct.token,
            variationFieldsByLocale = mapOf(
                PORTUGUESE to VariationFields("pt:red", ""),
            ),
        )

        val notLocalizedProduct = testSetupHelper.publishProduct(
            name = "Not Localized Product",
            translatedNames = mapOf(),
            unitMultiplier = 1L,
            brandToken = brand.token,
        )
        val notLocalizedOption = testSetupHelper.createProductOption(
            productToken = notLocalizedProduct.token,
            variationFieldsByLocale = mapOf(),
        )

        retailerUser.addToCart(portugueseProduct, portugueseOption, 30L)
        retailerUser.addToCart(notLocalizedProduct, notLocalizedOption, 10L)

        val cartSection = retailerUser.getCartContextPanel(brand.token, retailerUser.retailerToken).cartSection

        assertThat(cartSection).isNotNull()
        val products = cartSection!!.products
        assertThat(products).hasSize(2)

        val actualPortugueseProduct = products.single { it.token == portugueseProduct.token.id }
        with(actualPortugueseProduct) {
            assertThat(title).isEqualTo("Portuguese Product")
            assertThat(firstDescriptionLines).containsOnly("pt:red")
        }
        val actualNotLocalizedProduct = products.single { it.token == notLocalizedProduct.token.id }
        with(actualNotLocalizedProduct) {
            assertThat(title).isEqualTo("Not Localized Product")
            assertThat(firstDescriptionLines).isEmpty()
        }

        val brandCartSection = brandUser.getCartContextPanel(brand.token, retailerUser.retailerToken).cartSection
        assertThat(brandCartSection).isNotNull()
        val brandProducts = brandCartSection!!.products
        // Retailers have ctaLink populated but brands do not
        assertThat(brandProducts).isEqualTo(products.map { it.copy(ctaLink = null) })
    }

    @Test
    @RunJobs
    fun `getCartContextPanel empties after checkout`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brandUser = brandUserTesterFactory.create(brandToken = brand.token)

        retailerUser.addToCart(productDefaultOption, defaultOption, 30L)
        val cartSection = retailerUser.getCartContextPanel(brand.token, retailerUser.retailerToken).cartSection
        val brandCartSection = brandUser.getCartContextPanel(brand.token, retailerUser.retailerToken).cartSection

        assertThat(cartSection!!.products).isNotEmpty()
        assertThat(brandCartSection!!.products).isNotEmpty()

        clock.advance(1L, TimeUnit.MINUTES)
        retailerUser.checkoutCart(listOf(brand.token))
        val cartSectionAfterCheckout = retailerUser.getCartContextPanel(brand.token, retailerUser.retailerToken).cartSection
        val brandCartSectionAfterCheckout = brandUser.getCartContextPanel(brand.token, retailerUser.retailerToken).cartSection

        assertThat(cartSectionAfterCheckout!!.products).isEmpty()
        assertThat(brandCartSectionAfterCheckout!!.products).isEmpty()

        clock.advance(1L, TimeUnit.MINUTES)
        retailerUser.addToCart(productSingleOption, redOption, 10L)
        retailerUser.addToCart(productMultipleOptions, redCottonSmallOption, 20L)
        val newCartSection = retailerUser.getCartContextPanel(brand.token, retailerUser.retailerToken).cartSection
        val brandNewCartSection = brandUser.getCartContextPanel(brand.token, retailerUser.retailerToken).cartSection

        assertThat(newCartSection!!.products).isNotEmpty()
        assertThat(brandNewCartSection!!.products).isNotEmpty()
    }

    @Test
    @RunJobs
    fun `getCartContextPanel still display items if cart was saved for later`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brandUser = brandUserTesterFactory.create(brandToken = brand.token)

        retailerUser.addToCart(productDefaultOption, defaultOption, 30L)
        val cartSection = retailerUser.getCartContextPanel(brand.token, retailerUser.retailerToken).cartSection
        val brandCartSection = brandUser.getCartContextPanel(brand.token, retailerUser.retailerToken).cartSection

        assertThat(cartSection!!.products).hasSize(1)
        assertThat(brandCartSection!!.products).hasSize(1)

        clock.advance(1L, TimeUnit.MINUTES)
        retailerUser.updateCart(
            UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand.token.id,
                        savedForLater = true,
                    ),
                ),
            ),
        )
        val cartSectionSavedForLater = retailerUser.getCartContextPanel(brand.token, retailerUser.retailerToken).cartSection
        val brandCartSectionSavedForLater = brandUser.getCartContextPanel(brand.token, retailerUser.retailerToken).cartSection

        assertThat(cartSectionSavedForLater!!.products).hasSize(1)
        assertThat(brandCartSectionSavedForLater!!.products).hasSize(1)

        clock.advance(1L, TimeUnit.MINUTES)
        retailerUser.addToCart(productSingleOption, redOption, 10L)
        val newCartSection = retailerUser.getCartContextPanel(brand.token, retailerUser.retailerToken).cartSection
        val brandNewCartSection = brandUser.getCartContextPanel(brand.token, retailerUser.retailerToken).cartSection

        assertThat(newCartSection!!.products).hasSize(2)
        assertThat(brandNewCartSection!!.products).hasSize(2)
    }
}
