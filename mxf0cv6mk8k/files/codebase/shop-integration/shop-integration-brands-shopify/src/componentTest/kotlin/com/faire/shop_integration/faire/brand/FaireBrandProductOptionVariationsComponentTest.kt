package com.faire.shop_integration.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.concurrent.TimeUnit

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class FaireBrandProductOptionVariationsComponentTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var faireBrandProductPersistor: FaireBrandProductPersistor

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var linkScoping: BrandLinkScoping

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandLinkToken: Token<RETAILER_POS_BRAND_LINK>

    @BeforeEach
    fun setup() {
        databaseResetter.resetDatabase()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandLinkToken = brandsPosTester.brandLinkToken!!
    }

    @Test
    fun `creates product option variations`() {
        val createTime = clock.currentInstant()
        val productProto = createProductProto(createTime)

        clock.advance(1, TimeUnit.MINUTES)

        linkScoping.inTokenScopedContext(brandLinkToken, false) {
            transactor.callPrimary { session ->
                faireBrandProductPersistor.saveProduct(session, productProto)
            }
        }

        // Verify the product option variations were created correctly
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = FaireBrandProductQueries.findByToken(session, productProto.token!!.toToken())
            assertThat(dbProduct).isNotNull()
            assertThat(dbProduct.options).hasSize(2)

            // Check red small option variations
            val redSmallOption = dbProduct.options.single { it.name == "Red Small" }
            assertThat(redSmallOption.variations).hasSize(2)

            val colorVariation = redSmallOption.variations.single { it.name == "Color" }
            assertThat(colorVariation.value).isEqualTo("Red")
            assertThat(colorVariation.productVariationOrder).isEqualTo(0)

            val sizeVariation = redSmallOption.variations.single { it.name == "Size" }
            assertThat(sizeVariation.value).isEqualTo("Small")
            assertThat(sizeVariation.productVariationOrder).isEqualTo(1)

            // Check blue large option variations
            val blueLargeOption = dbProduct.options.single { it.name == "Blue Large" }
            assertThat(blueLargeOption.variations).hasSize(2)

            val blueColorVariation = blueLargeOption.variations.single { it.name == "Color" }
            assertThat(blueColorVariation.value).isEqualTo("Blue")
            assertThat(blueColorVariation.productVariationOrder).isEqualTo(0)

            val largeSizeVariation = blueLargeOption.variations.single { it.name == "Size" }
            assertThat(largeSizeVariation.value).isEqualTo("Large")
            assertThat(largeSizeVariation.productVariationOrder).isEqualTo(1)
        }
    }

    @Test
    fun `updates product option variations`() {
        val createTime = clock.currentInstant()
        val productProto = createProductProto(createTime)

        clock.advance(1, TimeUnit.MINUTES)

        // First save to create the product with initial variations
        linkScoping.inTokenScopedContext(brandLinkToken, false) {
            transactor.callPrimary { session ->
                faireBrandProductPersistor.saveProduct(session, productProto)
            }
        }

        clock.advance(1, TimeUnit.MINUTES)
        val updateTime = clock.currentInstant()

        // Update the product with modified variations
        val updatedProductProto = productProto.copy(
            updatedAt = updateTime.toEpochMilli(),
            variationMap = ProductVariationMap(
                entries = listOf(
                    ProductVariationMap.Entry(
                        name = "Color",
                        values = listOf("Red", "Blue", "Green"), // Added Green
                    ),
                    ProductVariationMap.Entry(
                        name = "Size",
                        values = listOf("Small", "Medium", "Large"), // Added Medium
                    ),
                    ProductVariationMap.Entry(
                        name = "Material", // New variation type
                        values = listOf("Cotton", "Polyester"),
                    ),
                ),
            ),
            options = listOf(
                // Update existing red small option with new material variation
                productProto.options[0].copy(
                    updatedAt = updateTime.toEpochMilli(),
                    variations = listOf(
                        ProductVariation(name = "Color", value_ = "Red"),
                        ProductVariation(name = "Size", value_ = "Small"),
                        ProductVariation(name = "Material", value_ = "Cotton"), // New variation
                    ),
                ),
                // Update blue option to medium size and add material
                productProto.options[1].copy(
                    name = "Blue Medium",
                    updatedAt = updateTime.toEpochMilli(),
                    variations = listOf(
                        ProductVariation(name = "Color", value_ = "Blue"),
                        ProductVariation(name = "Size", value_ = "Medium"), // Changed from Large to Medium
                        ProductVariation(name = "Material", value_ = "Polyester"), // New variation
                    ),
                ),
            ),
        )

        clock.advance(1, TimeUnit.MINUTES)

        linkScoping.inTokenScopedContext(brandLinkToken, false) {
            transactor.callPrimary { session ->
                faireBrandProductPersistor.saveProduct(session, updatedProductProto)
            }
        }

        // Verify the product option variations were updated correctly
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = FaireBrandProductQueries.findByToken(session, productProto.token!!.toToken())
            assertThat(dbProduct).isNotNull()
            assertThat(dbProduct.options).hasSize(2)

            // Check red small option variations (should have 3 variations now)
            val redSmallOption = dbProduct.options.single { it.name == "Red Small" }
            assertThat(redSmallOption.variations).hasSize(3)

            val colorVariation = redSmallOption.variations.single { it.name == "Color" }
            assertThat(colorVariation.value).isEqualTo("Red")
            assertThat(colorVariation.productVariationOrder).isEqualTo(0)

            val sizeVariation = redSmallOption.variations.single { it.name == "Size" }
            assertThat(sizeVariation.value).isEqualTo("Small")
            assertThat(sizeVariation.productVariationOrder).isEqualTo(1)

            val materialVariation = redSmallOption.variations.single { it.name == "Material" }
            assertThat(materialVariation.value).isEqualTo("Cotton")
            assertThat(materialVariation.productVariationOrder).isEqualTo(2)

            // Check blue medium option variations (should have 3 variations now)
            val blueMediumOption = dbProduct.options.single { it.name == "Blue Medium" }
            assertThat(blueMediumOption.variations).hasSize(3)

            val blueColorVariation = blueMediumOption.variations.single { it.name == "Color" }
            assertThat(blueColorVariation.value).isEqualTo("Blue")
            assertThat(blueColorVariation.productVariationOrder).isEqualTo(0)

            val mediumSizeVariation = blueMediumOption.variations.single { it.name == "Size" }
            assertThat(mediumSizeVariation.value).isEqualTo("Medium") // Updated from Large
            assertThat(mediumSizeVariation.productVariationOrder).isEqualTo(1)

            val polyesterMaterialVariation = blueMediumOption.variations.single { it.name == "Material" }
            assertThat(polyesterMaterialVariation.value).isEqualTo("Polyester")
            assertThat(polyesterMaterialVariation.productVariationOrder).isEqualTo(2)
        }
    }

    @Test
    fun `deletes product option variations`() {
        val createTime = clock.currentInstant()
        val productProto = createProductProto(createTime)

        clock.advance(1, TimeUnit.MINUTES)

        // First save to create the product with initial variations
        linkScoping.inTokenScopedContext(brandLinkToken, false) {
            transactor.callPrimary { session ->
                faireBrandProductPersistor.saveProduct(session, productProto)
            }
        }

        clock.advance(1, TimeUnit.MINUTES)
        val updateTime = clock.currentInstant()

        // Update the product to remove some variations
        val updatedProductProto = productProto.copy(
            updatedAt = updateTime.toEpochMilli(),
            variationMap = ProductVariationMap(
                entries = listOf(
                    ProductVariationMap.Entry(
                        name = "Color",
                        values = listOf("Red", "Blue"), // Keep Color
                    ),
                    // Remove Size variations entirely
                ),
            ),
            options = listOf(
                // Update red option to only have color variation
                productProto.options[0].copy(
                    name = "Red Only",
                    updatedAt = updateTime.toEpochMilli(),
                    variations = listOf(
                        ProductVariation(name = "Color", value_ = "Red"),
                        // Remove Size variation
                    ),
                ),
                // Update blue option to only have color variation
                productProto.options[1].copy(
                    name = "Blue Only",
                    updatedAt = updateTime.toEpochMilli(),
                    variations = listOf(
                        ProductVariation(name = "Color", value_ = "Blue"),
                        // Remove Size variation
                    ),
                ),
            ),
        )

        clock.advance(1, TimeUnit.MINUTES)

        linkScoping.inTokenScopedContext(brandLinkToken, false) {
            transactor.callPrimary { session ->
                faireBrandProductPersistor.saveProduct(session, updatedProductProto)
            }
        }

        // Verify the product option variations were deleted correctly
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = FaireBrandProductQueries.findByToken(session, productProto.token!!.toToken())
            assertThat(dbProduct).isNotNull()
            assertThat(dbProduct.options).hasSize(2)

            // Check red option variations (should only have color now)
            val redOnlyOption = dbProduct.options.single { it.name == "Red Only" }
            assertThat(redOnlyOption.variations).hasSize(1)

            val colorVariation = redOnlyOption.variations.single { it.name == "Color" }
            assertThat(colorVariation.value).isEqualTo("Red")
            assertThat(colorVariation.productVariationOrder).isEqualTo(0)

            // Check blue option variations (should only have color now)
            val blueOnlyOption = dbProduct.options.single { it.name == "Blue Only" }
            assertThat(blueOnlyOption.variations).hasSize(1)

            val blueColorVariation = blueOnlyOption.variations.single { it.name == "Color" }
            assertThat(blueColorVariation.value).isEqualTo("Blue")
            assertThat(blueColorVariation.productVariationOrder).isEqualTo(0)
        }
    }

    @Test
    fun `correctly reorders product option variations`() {
        val createTime = clock.currentInstant()
        val productProto = createProductProto(createTime)

        clock.advance(1, TimeUnit.MINUTES)

        // First save to create the product with initial variations (Color, Size)
        linkScoping.inTokenScopedContext(brandLinkToken, false) {
            transactor.callPrimary { session ->
                faireBrandProductPersistor.saveProduct(session, productProto)
            }
        }

        // Verify initial order
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = FaireBrandProductQueries.findByToken(session, productProto.token!!.toToken())
            assertThat(dbProduct).isNotNull()
            assertThat(dbProduct.options).hasSize(2)

            // Check that Color is first (order 0) and Size is second (order 1)
            dbProduct.options.forEach { option ->
                val colorVariation = option.variations.single { it.name == "Color" }
                assertThat(colorVariation.productVariationOrder).isEqualTo(0)

                val sizeVariation = option.variations.single { it.name == "Size" }
                assertThat(sizeVariation.productVariationOrder).isEqualTo(1)
            }
        }

        clock.advance(1, TimeUnit.MINUTES)
        val updateTime = clock.currentInstant()

        // Update the product with reordered variations (Size, Color)
        val reorderedProductProto = productProto.copy(
            updatedAt = updateTime.toEpochMilli(),
            variationMap = ProductVariationMap(
                entries = listOf(
                    ProductVariationMap.Entry(
                        name = "Size",
                        values = listOf("Small", "Large"), // Size is now first
                    ),
                    ProductVariationMap.Entry(
                        name = "Color",
                        values = listOf("Red", "Blue"), // Color is now second
                    ),
                ),
            ),
            options = listOf(
                productProto.options[0].copy(
                    updatedAt = updateTime.toEpochMilli(),
                    variations = listOf(
                        ProductVariation(name = "Size", value_ = "Small"), // Size first
                        ProductVariation(name = "Color", value_ = "Red"), // Color second
                    ),
                ),
                productProto.options[1].copy(
                    updatedAt = updateTime.toEpochMilli(),
                    variations = listOf(
                        ProductVariation(name = "Size", value_ = "Large"), // Size first
                        ProductVariation(name = "Color", value_ = "Blue"), // Color second
                    ),
                ),
            ),
        )

        clock.advance(1, TimeUnit.MINUTES)

        linkScoping.inTokenScopedContext(brandLinkToken, false) {
            transactor.callPrimary { session ->
                faireBrandProductPersistor.saveProduct(session, reorderedProductProto)
            }
        }

        // Verify the variations were reordered correctly
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = FaireBrandProductQueries.findByToken(session, productProto.token!!.toToken())
            assertThat(dbProduct).isNotNull()
            assertThat(dbProduct.options).hasSize(2)

            // Check red small option variations
            val redSmallOption = dbProduct.options.single { it.name == "Red Small" }
            assertThat(redSmallOption.variations).hasSize(2)

            // Size should now be first (order 0)
            val sizeVariation = redSmallOption.variations.single { it.name == "Size" }
            assertThat(sizeVariation.value).isEqualTo("Small")
            assertThat(sizeVariation.productVariationOrder).isEqualTo(0)

            // Color should now be second (order 1)
            val colorVariation = redSmallOption.variations.single { it.name == "Color" }
            assertThat(colorVariation.value).isEqualTo("Red")
            assertThat(colorVariation.productVariationOrder).isEqualTo(1)

            // Check blue large option variations
            val blueLargeOption = dbProduct.options.single { it.name == "Blue Large" }
            assertThat(blueLargeOption.variations).hasSize(2)

            // Size should now be first (order 0)
            val largeSizeVariation = blueLargeOption.variations.single { it.name == "Size" }
            assertThat(largeSizeVariation.value).isEqualTo("Large")
            assertThat(largeSizeVariation.productVariationOrder).isEqualTo(0)

            // Color should now be second (order 1)
            val blueColorVariation = blueLargeOption.variations.single { it.name == "Color" }
            assertThat(blueColorVariation.value).isEqualTo("Blue")
            assertThat(blueColorVariation.productVariationOrder).isEqualTo(1)
        }
    }

    @Test
    fun `update variation value with accent change does not throw constraint violation`() {
        val createTime = clock.currentInstant()

        // Create a product with an accented variation value ("Café con Leche")
        val productProto = createProductProto(createTime).copy(
            variationMap = ProductVariationMap(
                entries = listOf(
                    ProductVariationMap.Entry(
                        name = "Flavor",
                        values = listOf("Caf\u00E9 con Leche"),
                    ),
                ),
            ),
            options = listOf(
                ProductOption(
                    token = "po_red_small",
                    name = "Caf\u00E9 con Leche Option",
                    brandCode = "CAFE-SKU",
                    lifecycleState = Product.LifecycleState.PUBLISHED,
                    variations = listOf(
                        ProductVariation(name = "Flavor", value_ = "Caf\u00E9 con Leche"),
                    ),
                    prices = listOf(
                        ProductOption.Price(
                            wholesalePrice = FaireMoney(amountCents = 1500, currency = "USD"),
                            retailPrice = FaireMoney(amountCents = 3000, currency = "USD"),
                        ),
                    ),
                    createdAt = createTime.toEpochMilli(),
                    updatedAt = createTime.toEpochMilli(),
                ),
            ),
        )

        // First save: create product with accented variation value
        linkScoping.inTokenScopedContext(brandLinkToken, false) {
            transactor.callPrimary { session ->
                faireBrandProductPersistor.saveProduct(session, productProto)
            }
        }

        // Update with accent removed: "Café con Leche" -> "Cafe con Leche"
        // Under utf8mb4_general_ci these are considered equal for unique constraints,
        // but String.equals() treats them as different(as they are), causing DELETE + INSERT
        // which can fail if INSERT is flushed before DELETE.
        val updatedProductProto = productProto.copy(
            variationMap = ProductVariationMap(
                entries = listOf(
                    ProductVariationMap.Entry(
                        name = "Flavor",
                        values = listOf("Cafe con Leche"),
                    ),
                ),
            ),
            options = listOf(
                productProto.options[0].copy(
                    name = "Cafe con Leche Option",
                    variations = listOf(
                        ProductVariation(name = "Flavor", value_ = "Cafe con Leche"),
                    ),
                ),
            ),
        )

        // This should not throw ConstraintViolationException
        linkScoping.inTokenScopedContext(brandLinkToken, false) {
            transactor.callPrimary { session ->
                faireBrandProductPersistor.saveProduct(session, updatedProductProto)
            }
        }

        // Verify the variation value was updated
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = FaireBrandProductQueries.findByToken(session, productProto.token!!.toToken())
            assertThat(dbProduct.options).hasSize(1)
            val option = dbProduct.options.single()
            assertThat(option.variations).hasSize(1)
            assertThat(option.variations.single().value).isEqualTo("Cafe con Leche")
        }
    }

    @Test
    fun `persists variations when variationMap names differ from option variation names`() {
        val createTime = clock.currentInstant()
        // Simulate the localization mismatch: variationMap has English names,
        // but option variations have German (raw) names
        val productProto = Product(
            token = Token.generate<PRODUCT>().id,
            brandToken = brandsPosTester.brandToken.id,
            name = "Localized Product",
            description = "Product with localized variation map",
            unitMultiplier = 6L,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            variationMap = ProductVariationMap(
                entries = listOf(
                    ProductVariationMap.Entry(
                        name = "Color",
                        values = listOf("Red", "Blue"),
                    ),
                    ProductVariationMap.Entry(
                        name = "Size",
                        values = listOf("Small", "Large"),
                    ),
                ),
            ),
            options = listOf(
                ProductOption(
                    token = "po_rot_klein",
                    name = "Rot Klein",
                    brandCode = "ROT-KLEIN-SKU",
                    lifecycleState = Product.LifecycleState.PUBLISHED,
                    variations = listOf(
                        ProductVariation(name = "Farbe", value_ = "Rot"),
                        ProductVariation(name = "Größe", value_ = "Klein"),
                    ),
                    prices = listOf(
                        ProductOption.Price(
                            wholesalePrice = FaireMoney(amountCents = 1500, currency = "USD"),
                            retailPrice = FaireMoney(amountCents = 3000, currency = "USD"),
                        ),
                    ),
                    createdAt = createTime.toEpochMilli(),
                    updatedAt = createTime.toEpochMilli(),
                ),
                ProductOption(
                    token = "po_blau_gross",
                    name = "Blau Groß",
                    brandCode = "BLAU-GROSS-SKU",
                    lifecycleState = Product.LifecycleState.PUBLISHED,
                    variations = listOf(
                        ProductVariation(name = "Farbe", value_ = "Blau"),
                        ProductVariation(name = "Größe", value_ = "Groß"),
                    ),
                    prices = listOf(
                        ProductOption.Price(
                            wholesalePrice = FaireMoney(amountCents = 2000, currency = "USD"),
                            retailPrice = FaireMoney(amountCents = 4000, currency = "USD"),
                        ),
                    ),
                    createdAt = createTime.toEpochMilli(),
                    updatedAt = createTime.toEpochMilli(),
                ),
            ),
            createdAt = createTime.toEpochMilli(),
            updatedAt = createTime.toEpochMilli(),
        )

        clock.advance(1, TimeUnit.MINUTES)

        linkScoping.inTokenScopedContext(brandLinkToken, false) {
            transactor.callPrimary { session ->
                faireBrandProductPersistor.saveProduct(session, productProto)
            }
        }

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = FaireBrandProductQueries.findByToken(session, productProto.token!!.toToken())
            assertThat(dbProduct).isNotNull()
            assertThat(dbProduct.options).hasSize(2)

            val rotKleinOption = dbProduct.options.single { it.name == "Rot Klein" }
            assertThat(rotKleinOption.variations).hasSize(2)

            val farbeVariation = rotKleinOption.variations.single { it.name == "Farbe" }
            assertThat(farbeVariation.value).isEqualTo("Rot")

            val groesseVariation = rotKleinOption.variations.single { it.name == "Größe" }
            assertThat(groesseVariation.value).isEqualTo("Klein")

            val blauGrossOption = dbProduct.options.single { it.name == "Blau Groß" }
            assertThat(blauGrossOption.variations).hasSize(2)

            val blauVariation = blauGrossOption.variations.single { it.name == "Farbe" }
            assertThat(blauVariation.value).isEqualTo("Blau")

            val grossVariation = blauGrossOption.variations.single { it.name == "Größe" }
            assertThat(grossVariation.value).isEqualTo("Groß")
        }
    }

    private fun createProductProto(createTime: Instant): Product {
        return Product(
            token = Token.generate<PRODUCT>().id,
            brandToken = brandsPosTester.brandToken.id,
            name = "Test Product Proto",
            description = "Product created from proto",
            unitMultiplier = 6L,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            variationMap = ProductVariationMap(
                entries = listOf(
                    ProductVariationMap.Entry(
                        name = "Color",
                        values = listOf("Red", "Blue"),
                    ),
                    ProductVariationMap.Entry(
                        name = "Size",
                        values = listOf("Small", "Large"),
                    ),
                ),
            ),
            images = listOf(
                Image(url = "https://example.com/image1.jpg"),
                Image(url = "https://example.com/image2.jpg"),
            ),
            options = listOf(
                ProductOption(
                    token = "po_red_small",
                    name = "Red Small",
                    brandCode = "RED-SMALL-SKU",
                    lifecycleState = Product.LifecycleState.PUBLISHED,
                    variations = listOf(
                        ProductVariation(name = "Color", value_ = "Red"),
                        ProductVariation(name = "Size", value_ = "Small"),
                    ),
                    prices = listOf(
                        ProductOption.Price(
                            wholesalePrice = FaireMoney(amountCents = 1500, currency = "USD"),
                            retailPrice = FaireMoney(amountCents = 3000, currency = "USD"),
                        ),
                    ),
                    images = listOf(Image(url = "https://example.com/red-small.jpg")),
                    tariffCode = "1234567890",
                    createdAt = createTime.toEpochMilli(),
                    updatedAt = createTime.toEpochMilli(),
                ),
                ProductOption(
                    token = "po_blue_large",
                    name = "Blue Large",
                    brandCode = "BLUE-LARGE-SKU",
                    lifecycleState = Product.LifecycleState.UNPUBLISHED,
                    variations = listOf(
                        ProductVariation(name = "Color", value_ = "Blue"),
                        ProductVariation(name = "Size", value_ = "Large"),
                    ),
                    prices = listOf(
                        ProductOption.Price(
                            wholesalePrice = FaireMoney(amountCents = 2000, currency = "USD"),
                            retailPrice = FaireMoney(amountCents = 4000, currency = "USD"),
                        ),
                    ),
                    createdAt = createTime.toEpochMilli(),
                    updatedAt = createTime.toEpochMilli(),
                ),
            ),
            createdAt = createTime.toEpochMilli(),
            updatedAt = createTime.toEpochMilli(),
        )
    }
}
