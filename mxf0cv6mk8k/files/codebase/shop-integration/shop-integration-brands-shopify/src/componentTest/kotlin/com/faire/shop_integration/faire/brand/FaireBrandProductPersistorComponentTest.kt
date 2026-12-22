package com.faire.shop_integration.faire.brand

import com.faire.api.isIllegalArgumentException
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.retailers.internal_service.InternalProduct
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.concurrent.TimeUnit

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class FaireBrandProductPersistorComponentTest {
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
    fun `idempotent create a product`() {
        val createTime = clock.currentInstant()
        val product = createProduct(createTime)

        clock.advance(1, TimeUnit.MINUTES)
        val save1Time = clock.currentInstant()

        val (productId1, optionIds1) = linkScoping.inTokenScopedContext(brandLinkToken, false) {
            transactor.callPrimary { session ->
                val dbProduct = saveProduct(session, product)
                assertProductPersisted(
                    session = session,
                    dbProduct = dbProduct,
                    product = product,
                    faireCreatedTime = createTime,
                    faireUpdatedTime = createTime,
                    createdTime = save1Time,
                    updatedTime = save1Time,
                )

                Pair(dbProduct.id, dbProduct.options.map { it.id })
            }
        }

        clock.advance(1, TimeUnit.MINUTES)

        val (productId2, optionIds2) = linkScoping.inTokenScopedContext(brandLinkToken, false) {
            transactor.callPrimary { session ->
                val dbProduct = saveProduct(session, product)
                assertProductPersisted(
                    session = session,
                    dbProduct = dbProduct,
                    product = product,
                    faireCreatedTime = createTime,
                    faireUpdatedTime = createTime,
                    createdTime = save1Time,
                    updatedTime = save1Time,
                )

                Pair(dbProduct.id, dbProduct.options.map { it.id })
            }
        }

        assertThat(productId1).isEqualTo(productId2)
        assertThat(optionIds1).containsAll(optionIds2)
    }

    @Test
    fun `update a product`() {
        val createTime = clock.currentInstant()
        val product = createProduct(createTime)

        clock.advance(1, TimeUnit.MINUTES)
        val save1Time = clock.currentInstant()

        linkScoping.inTokenScopedContext(brandLinkToken, false) {
            transactor.callPrimary { session ->
                val dbProduct = saveProduct(session, product)
                assertProductPersisted(
                    session = session,
                    dbProduct = dbProduct,
                    product = product,
                    faireCreatedTime = createTime,
                    faireUpdatedTime = createTime,
                    createdTime = save1Time,
                    updatedTime = save1Time,
                )
            }
        }

        clock.advance(1, TimeUnit.MINUTES)
        val updateTime = clock.currentInstant()
        val product2 = product.updateAllFields(updateTime)

        clock.advance(1, TimeUnit.MINUTES)
        val save2Time = clock.currentInstant()

        linkScoping.inTokenScopedContext(brandLinkToken, false) {
            transactor.callPrimary { session ->
                saveProduct(session, product2)
            }
            // need to assert in separate transaction because hibernate may do the update inline or delay it to the end of
            // the transaction block
            transactor.callPrimary { session ->
                val dbProduct = FaireBrandProductQueries.findByToken(session, product.token!!.toToken())
                assertProductPersisted(
                    session = session,
                    dbProduct = dbProduct,
                    product = product2,
                    faireCreatedTime = createTime,
                    faireUpdatedTime = updateTime,
                    createdTime = save1Time,
                    updatedTime = save2Time,
                )
            }
        }
    }

    @Test
    fun `update a product and truncate long name`() {
        val product = createProduct(clock.currentInstant())

        linkScoping.inTokenScopedContext(brandLinkToken, false) {
            transactor.callPrimary { session ->
                val productPersisted = saveProduct(
                    session,
                    product.copy(
                        options = product.options.map { it.copy(name = "a".repeat(300)) },
                    ),
                )
                val dbProduct = productPersisted
                assertThat(dbProduct.options.map { it.name }).allMatch {
                    it == "a".repeat(DbFaireBrandProductOption.MAX_NAME_LENGTH)
                }
            }

            transactor.callPrimary { session ->
                val productUpdated = saveProduct(
                    session,
                    product.copy(
                        options = product.options.map { it.copy(name = "b".repeat(300)) },
                    ),
                )
                val updatedDbProduct = productUpdated
                assertThat(updatedDbProduct.options.map { it.name }).allMatch {
                    it == "b".repeat(DbFaireBrandProductOption.MAX_NAME_LENGTH)
                }
            }
        }
    }

    @Test
    fun `delete and create some options`() {
        val createTime = clock.currentInstant()
        val originalProduct = createProduct(createTime)

        clock.advance(1, TimeUnit.MINUTES)
        val save1Time = clock.currentInstant()

        linkScoping.inTokenScopedContext(brandLinkToken, false) {
            transactor.callPrimary { session ->
                val dbProduct = saveProduct(session, originalProduct)
                assertProductPersisted(
                    session = session,
                    dbProduct = dbProduct,
                    product = originalProduct,
                    faireCreatedTime = createTime,
                    faireUpdatedTime = createTime,
                    createdTime = save1Time,
                    updatedTime = save1Time,
                )
            }
        }

        clock.advance(1, TimeUnit.MINUTES)
        val updateTime = clock.currentInstant()
        val updatedProduct = originalProduct.copy(
            updatedAt = updateTime.toEpochMilli(),
            options = listOf(
                originalProduct.options.single { it.name == "red" },
                originalProduct.options.single { it.name == "blue" }.copy(
                    updatedAt = updateTime.toEpochMilli(),
                    lifecycleState = Product.LifecycleState.SOFT_DELETED,
                ),
                InternalProductOption(
                    token = "po_3token",
                    name = "green",
                    sku = "green-sku",
                    lifecycleState = Product.LifecycleState.UNPUBLISHED,
                    createdAt = updateTime.toEpochMilli(),
                    updatedAt = updateTime.toEpochMilli(),
                ),
            ),
        )

        clock.advance(1, TimeUnit.MINUTES)

        linkScoping.inTokenScopedContext(brandLinkToken, false) {
            transactor.callPrimary { session ->
                val dbProduct = saveProduct(session, updatedProduct)
                assertThat(dbProduct.options).hasSize(3)

                val redOption = updatedProduct.options.single { it.name == "red" }
                with(dbProduct.options.single { it.token == redOption.token!!.toToken<PRODUCT_OPTION>() }) {
                    assertThat(name).isEqualTo(redOption.name)
                    assertThat(display_image_url).isEqualTo(redOption.images.firstOrNull()?.url)
                    assertThat(sku).isEqualTo(redOption.sku)
                    assertThat(lifecycle_state2).isEqualTo(redOption.lifecycleState)
                    assertThat(faire_created_at).isEqualTo(createTime)
                    assertThat(faire_updated_at).isEqualTo(createTime)
                }

                val blueOption = updatedProduct.options.single { it.name == "blue" }
                with(dbProduct.options.single { it.token == blueOption.token!!.toToken<PRODUCT_OPTION>() }) {
                    assertThat(name).isEqualTo(blueOption.name)
                    assertThat(display_image_url).isEqualTo(blueOption.images.firstOrNull()?.url)
                    assertThat(sku).isEqualTo(blueOption.sku)
                    assertThat(lifecycle_state2).isEqualTo(blueOption.lifecycleState)
                    assertThat(faire_created_at).isEqualTo(createTime)
                    assertThat(faire_updated_at).isEqualTo(updateTime)
                }

                val greenOption = updatedProduct.options.single { it.name == "green" }
                with(dbProduct.options.single { it.token == greenOption.token!!.toToken<PRODUCT_OPTION>() }) {
                    assertThat(name).isEqualTo(greenOption.name)
                    assertThat(display_image_url).isEqualTo(greenOption.images.firstOrNull()?.url)
                    assertThat(sku).isEqualTo(greenOption.sku)
                    assertThat(lifecycle_state2).isEqualTo(greenOption.lifecycleState)
                    assertThat(faire_created_at).isEqualTo(updateTime)
                    assertThat(faire_updated_at).isEqualTo(updateTime)
                }
            }
        }
    }

    @Test
    fun `saveProduct creates a new product from Product proto`() {
        val createTime = clock.currentInstant()
        val productProto = createProductProto(createTime)

        clock.advance(1, TimeUnit.MINUTES)
        val saveTime = clock.currentInstant()

        linkScoping.inTokenScopedContext(brandLinkToken, false) {
            transactor.callPrimary { session ->
                faireBrandProductPersistor.saveProduct(session, productProto)
            }
        }

        // Verify the product was created correctly
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = FaireBrandProductQueries.findByToken(session, productProto.token!!.toToken())
            assertThat(dbProduct).isNotNull()
            assertThat(dbProduct.token).isEqualTo(productProto.token!!.toToken<PRODUCT>())
            assertThat(dbProduct.name).isEqualTo(productProto.name)
            assertThat(dbProduct.description).isEqualTo(productProto.description)
            assertThat(dbProduct.unitMultiplier).isEqualTo(productProto.unitMultiplier)
            assertThat(dbProduct.display_image_url).isEqualTo(productProto.images.firstOrNull()?.url)
            assertThat(dbProduct.lifecycle_state2).isEqualTo(productProto.lifecycleState)
            assertThat(dbProduct.faire_created_at).isEqualTo(createTime)
            assertThat(dbProduct.faire_updated_at).isEqualTo(createTime)
            assertThat(dbProduct.createdAt).isEqualTo(saveTime.toDateTime())
            assertThat(dbProduct.updatedAt).isEqualTo(saveTime.toDateTime())

            // Verify options were created
            assertThat(dbProduct.options).hasSize(2)
            val dbRedOption = dbProduct.options.single { it.name == "Red Small" }
            assertThat(dbRedOption.token).isEqualTo("po_red_small".toToken<PRODUCT_OPTION>())
            assertThat(dbRedOption.sku).isEqualTo("RED-SMALL-SKU")
            assertThat(dbRedOption.lifecycle_state2).isEqualTo(Product.LifecycleState.PUBLISHED)
            assertThat(dbRedOption.faire_created_at).isEqualTo(createTime)
            assertThat(dbRedOption.faire_updated_at).isEqualTo(createTime)

            val dbBlueOption = dbProduct.options.single { it.name == "Blue Large" }
            assertThat(dbBlueOption.token).isEqualTo("po_blue_large".toToken<PRODUCT_OPTION>())
            assertThat(dbBlueOption.sku).isEqualTo("BLUE-LARGE-SKU")
            assertThat(dbBlueOption.lifecycle_state2).isEqualTo(Product.LifecycleState.UNPUBLISHED)
            assertThat(dbBlueOption.faire_created_at).isEqualTo(createTime)
            assertThat(dbBlueOption.faire_updated_at).isEqualTo(createTime)
        }
    }

    @Test
    fun `saveProduct updates an existing product from Product proto`() {
        val createTime = clock.currentInstant()
        val productProto = createProductProto(createTime)

        clock.advance(1, TimeUnit.MINUTES)
        val firstSaveTime = clock.currentInstant()

        // First save to create the product
        linkScoping.inTokenScopedContext(brandLinkToken, false) {
            transactor.callPrimary { session ->
                faireBrandProductPersistor.saveProduct(session, productProto)
            }
        }

        clock.advance(1, TimeUnit.MINUTES)
        val updateTime = clock.currentInstant()

        // Update the product
        val updatedProductProto = productProto.copy(
            name = "Updated Product Name",
            description = "Updated Description",
            updatedAt = updateTime.toEpochMilli(),
            unitMultiplier = 10L,
            lifecycleState = Product.LifecycleState.UNPUBLISHED,
            options = productProto.options.map { option ->
                option.copy(
                    name = "${option.name} Updated",
                    updatedAt = updateTime.toEpochMilli(),
                    brandCode = "${option.brandCode}-UPDATED",
                )
            },
        )

        clock.advance(1, TimeUnit.MINUTES)
        val secondSaveTime = clock.currentInstant()

        // Save the updated product
        linkScoping.inTokenScopedContext(brandLinkToken, false) {
            transactor.callPrimary { session ->
                faireBrandProductPersistor.saveProduct(session, updatedProductProto)
            }
        }

        // Verify the product was updated correctly
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = FaireBrandProductQueries.findByToken(session, productProto.token!!.toToken())
            assertThat(dbProduct).isNotNull()
            assertThat(dbProduct.name).isEqualTo("Updated Product Name")
            assertThat(dbProduct.description).isEqualTo("Updated Description")
            assertThat(dbProduct.unitMultiplier).isEqualTo(10L)
            assertThat(dbProduct.lifecycle_state2).isEqualTo(Product.LifecycleState.UNPUBLISHED)
            assertThat(dbProduct.faire_created_at).isEqualTo(createTime)
            assertThat(dbProduct.faire_updated_at).isEqualTo(updateTime)
            assertThat(dbProduct.createdAt).isEqualTo(firstSaveTime.toDateTime())
            assertThat(dbProduct.updatedAt).isEqualTo(secondSaveTime.toDateTime())

            // Verify options were updated
            assertThat(dbProduct.options).hasSize(2)
            dbProduct.options.forEach { option ->
                assertThat(option.name).endsWith("Updated")
                assertThat(option.sku).endsWith("-UPDATED")
                assertThat(option.faire_created_at).isEqualTo(createTime)
                assertThat(option.faire_updated_at).isEqualTo(updateTime)
            }
        }
    }

    @Test
    fun `saveProduct handles product with variations correctly`() {
        val createTime = clock.currentInstant()
        val productProto = createProductProto(createTime)
            .copy(
                variationMap = ProductVariationMap(
                    entries = listOf(
                        ProductVariationMap.Entry(
                            name = "Color",
                            values = listOf("Red", "Blue", "Green"),
                        ),
                        ProductVariationMap.Entry(
                            name = "Size",
                            values = listOf("Small", "Medium", "Large"),
                        ),
                    ),
                ),
                options = listOf(
                    ProductOption(
                        token = "po_red_small",
                        name = "Red Small",
                        brandCode = "RED-S",
                        lifecycleState = Product.LifecycleState.PUBLISHED,
                        variations = listOf(
                            ProductVariation(name = "Color", value_ = "Red"),
                            ProductVariation(name = "Size", value_ = "Small"),
                        ),
                        prices = listOf(
                            ProductOption.Price(
                                wholesalePrice = FaireMoney(amountCents = 1000, currency = "USD"),
                                retailPrice = FaireMoney(amountCents = 2000, currency = "USD"),
                            ),
                        ),
                        createdAt = createTime.toEpochMilli(),
                        updatedAt = createTime.toEpochMilli(),
                    ),
                ),
            )

        linkScoping.inTokenScopedContext(brandLinkToken, false) {
            transactor.callPrimary { session ->
                faireBrandProductPersistor.saveProduct(session, productProto)
            }
        }

        // Verify the product and variations were saved
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = FaireBrandProductQueries.findByToken(session, productProto.token!!.toToken())
            assertThat(dbProduct).isNotNull()

            assertThat(dbProduct.options).hasSize(1)
            val option = dbProduct.options.first()
            assertThat(option.name).isEqualTo("Red Small")
            assertThat(option.sku).isEqualTo("RED-S")

            assertThat(option.variations).hasSize(2)
            val colorVariation = option.variations.single { it.name == "Color" }
            assertThat(colorVariation.value).isEqualTo("Red")
            assertThat(colorVariation.productVariationOrder).isEqualTo(0)

            val sizeVariation = option.variations.single { it.name == "Size" }
            assertThat(sizeVariation.value).isEqualTo("Small")
            assertThat(sizeVariation.productVariationOrder).isEqualTo(1)
        }
    }

    @Test
    fun `saveProduct throws exception when product token is null`() {
        val productProto = Product(
            token = null,
            brandToken = brandsPosTester.brandToken.id,
            name = "Product without token",
        )

        linkScoping.inTokenScopedContext(brandLinkToken, false) {
            transactor.callPrimary { session ->
                assertThatThrownBy { faireBrandProductPersistor.saveProduct(session, productProto) }
                    .isIllegalArgumentException("Product token is required")
            }
        }
    }

    @Test
    fun `saveProduct throws exception when brand token is null`() {
        val productProto = Product(
            token = "p_test",
            brandToken = null,
            name = "Product without brand token",
        )

        linkScoping.inTokenScopedContext(brandLinkToken, false) {
            transactor.callPrimary { session ->
                assertThatThrownBy { faireBrandProductPersistor.saveProduct(session, productProto) }
                    .isIllegalArgumentException("Brand token is required")
            }
        }
    }

    private fun createProduct(createTime: Instant): InternalProduct {
        val image = Image(url = "https://www.faire.com/images/1.png")
        return InternalProduct(
            token = "p_token",
            name = "Faire Product",
            description = "Faire Product Description",
            unitMultiplier = 4L,
            images = listOf(image),
            lifecycleState = Product.LifecycleState.PUBLISHED,
            variationMap = ProductVariationMap(
                entries = listOf(
                    ProductVariationMap.Entry(
                        name = "Color",
                        values = listOf("Red", "Blue"),
                    ),
                ),
            ),
            options = listOf(
                InternalProductOption(
                    token = "po_1token",
                    name = "red",
                    images = listOf(image),
                    sku = "red-sku",
                    variations = listOf(
                        InternalProductOption.Variation(name = "Color", value_ = "Red"),
                    ),
                    lifecycleState = Product.LifecycleState.PUBLISHED,
                    createdAt = createTime.toEpochMilli(),
                    updatedAt = createTime.toEpochMilli(),
                ),
                InternalProductOption(
                    token = "po_2token",
                    name = "blue",
                    images = listOf(),
                    sku = "blue-sku",
                    variations = listOf(
                        InternalProductOption.Variation(name = "Color", value_ = "Blue"),
                    ),
                    lifecycleState = Product.LifecycleState.UNPUBLISHED,
                    createdAt = createTime.toEpochMilli(),
                    updatedAt = createTime.toEpochMilli(),
                ),
            ),
            createdAt = createTime.toEpochMilli(),
            updatedAt = createTime.toEpochMilli(),
        )
    }

    private fun assertProductPersisted(
        session: WriteSession,
        dbProduct: DbFaireBrandProduct,
        product: InternalProduct,
        faireCreatedTime: Instant,
        faireUpdatedTime: Instant,
        createdTime: Instant,
        updatedTime: Instant,
    ) {
        with(dbProduct) {
            assertThat(token).isEqualTo(product.token!!.toToken<PRODUCT>())
            assertThat(name).isEqualTo(product.name)
            assertThat(description).isEqualTo(product.description)
            assertThat(unitMultiplier).isEqualTo(product.unitMultiplier)
            assertThat(display_image_url).isEqualTo(product.images.firstOrNull()?.url)
            assertThat(lifecycle_state2).isEqualTo(product.lifecycleState)
            assertThat(faire_created_at).isEqualTo(faireCreatedTime)
            assertThat(faire_updated_at).isEqualTo(faireUpdatedTime)
            assertThat(createdAt).isEqualTo(createdTime.toDateTime())
            assertThat(updatedAt).isEqualTo(updatedTime.toDateTime())
        }

        assertThat(dbProduct.options).hasSize(2)

        val option0 = product.options[0]
        with(dbProduct.options.single { it.token == option0.token!!.toToken<PRODUCT_OPTION>() }) {
            assertThat(name).isEqualTo(option0.name)
            assertThat(display_image_url).isEqualTo(option0.images.firstOrNull()?.url)
            assertThat(sku).isEqualTo(option0.sku)
            assertThat(lifecycle_state2).isEqualTo(option0.lifecycleState)
            assertThat(faire_created_at).isEqualTo(faireCreatedTime)
            assertThat(faire_updated_at).isEqualTo(faireUpdatedTime)
            assertThat(createdAt).isEqualTo(createdTime.toDateTime())
            assertThat(updatedAt).isEqualTo(updatedTime.toDateTime())
        }

        val option1 = product.options[1]
        with(dbProduct.options.single { it.token == option1.token!!.toToken<PRODUCT_OPTION>() }) {
            assertThat(name).isEqualTo(option1.name)
            assertThat(display_image_url).isEqualTo(option1.images.firstOrNull()?.url)
            assertThat(sku).isEqualTo(option1.sku)
            assertThat(lifecycle_state2).isEqualTo(option1.lifecycleState)
            assertThat(faire_created_at).isEqualTo(faireCreatedTime)
            assertThat(faire_updated_at).isEqualTo(faireUpdatedTime)
            assertThat(createdAt).isEqualTo(createdTime.toDateTime())
            assertThat(updatedAt).isEqualTo(updatedTime.toDateTime())
        }
    }

    private fun saveProduct(session: WriteSession, product: InternalProduct): DbFaireBrandProduct {
        return faireBrandProductPersistor.save(session, product, brandsPosTester.brandToken)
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

private fun InternalProduct.updateAllFields(updateTime: Instant): InternalProduct {
    return this.copy(
        updatedAt = updateTime.toEpochMilli(),
        name = "$name-U",
        description = "$description-U",
        unitMultiplier = unitMultiplier!! + 1,
        images = images.map { it.updateAllFields() },
        lifecycleState = lifecycleState!!.togglePublished(),
        variationMap = variationMap!!.copy(
            entries = variationMap!!.entries + ProductVariationMap.Entry(
                name = "Material",
                values = listOf("New Material"),
            ),
        ),
        options = options.map { it.updateAllFields(updateTime) },
    )
}

private fun Product.LifecycleState.togglePublished(): Product.LifecycleState {
    return when (this) {
        Product.LifecycleState.PUBLISHED -> Product.LifecycleState.UNPUBLISHED
        Product.LifecycleState.UNPUBLISHED -> Product.LifecycleState.PUBLISHED
        else -> throw IllegalStateException()
    }
}

private fun InternalProductOption.updateAllFields(updateTime: Instant): InternalProductOption {
    return this.copy(
        updatedAt = updateTime.toEpochMilli(),
        name = "$name-U",
        images = images.map { it.updateAllFields() },
        sku = "$sku-U",
        lifecycleState = lifecycleState!!.togglePublished(),
        variations = variations + InternalProductOption.Variation(name = "Material", value_ = "New Material"),
    )
}

private fun Image.updateAllFields(): Image {
    return copy(url = "$url-U")
}
