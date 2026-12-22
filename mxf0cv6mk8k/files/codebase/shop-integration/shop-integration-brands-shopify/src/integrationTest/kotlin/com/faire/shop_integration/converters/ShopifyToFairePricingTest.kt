package com.faire.shop_integration.converters
import com.faire.common.toCurrencyUnit
import com.faire.common.toFaireCurrencyUnit
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationMap.Entry
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductOption
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.faire.brand.catalog.FaireProductImagePusher.ImagePushResult
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.shopify.TestShopifyQueryHelper
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRESYNC)
internal class ShopifyToFairePricingTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifyToFaireProductConverter: ShopifyToFaireProductConverter

    @Inject
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        shopifyClient.addLocation("location 1")
        shopifyIntegrationTester.runPullTasks()
    }

    @Test
    fun `no product variant currency should default to shop currency`() {
        shopifyClient.shopCurrency = "USD"
        val now = clock.currentInstant().toString()

        val variantPrice = 42.42
        val variant = ShopifyProductVariant(
            createdAt = now,
            updatedAt = now,
            id = 0L,
            title = "Red Variant",
            option1 = "Red",
            sku = "RED",
            price = variantPrice.toString(),
        )

        val product = ShopifyProduct(
            createdAt = now,
            updatedAt = now,
            id = 0,
            title = "Shopify Product",
            status = ShopifyProduct.Status.active,
            options = listOf(
                ShopifyProductOption(
                    id = 9001,
                    name = "Color",
                    position = 1,
                    values = listOf("Red", "Green"),
                ),
            ),
            variants = listOf(variant),
        )
        shopifyClient.addProduct(product, enrich = false)

        clock.advance(2, TimeUnit.HOURS)
        shopifyIntegrationTester.runPullTasks()

        brandsPosTester.inBrandLinkScope {
            val conversionResult = transactor.callPrimary { session ->
                val dbPosProduct = TestShopifyQueryHelper.getSingleProduct(session)
                assertThat(dbPosProduct.name).isEqualTo(product.title)

                with(dbPosProduct.options.single()) {
                    assertThat(sku).isEqualTo(variant.sku)
                    assertThat(prices.single().price_minor).isEqualTo(42_42L)
                    assertThat(prices.single().currency_code).isEqualTo("USD")
                    assertThat(price_amount).isEqualTo(42_42L)
                    assertThat(price_currency).isEqualTo("USD")
                }

                val dbBrandLink = BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!)

                shopifyToFaireProductConverter.toFaireCreateInternalProduct(
                    session = session,
                    dbPosProduct = dbPosProduct,
                    dbPosProductOptionIds = dbPosProduct.options.map { it.id },
                    productCreationLifecycleState = ProductCreationLifecycleState.DRAFT,
                    idempotencePrefix = "IDEM",
                    imagePushResult = ImagePushResult(mapOf()),
                    dbPriceConversionSetting = dbBrandLink.price_conversion_settings,
                    caseSize = null,
                    minOrderQuantity = null,
                )
            }
            val convertedProduct = (conversionResult as ShopifyToFaireProductConverter.ConversionResult.Success).product

            with(convertedProduct) {
                assertThat(idempotenceToken).isEqualTo("IDEM_${product.id}")
                assertThat(name).isEqualTo(product.title)
                assertThat(taxonomyTypeToken).isNull()
                assertThat(lifecycleState).isEqualTo(Product.LifecycleState.DRAFT)
                assertThat(variationMap).isEqualTo(
                    ProductVariationMap(listOf(Entry(name = "Color", values = listOf("Red")))),
                )
            }

            with(convertedProduct.options.single()) {
                assertThat(idempotenceToken).isEqualTo("IDEM_${variant.id}")
                assertThat(sku).isEqualTo(variant.sku)

                val price = prices.single()
                // retail = (MULTIPLY, 100)
                assertThat(price.retailPrice!!.currency).isEqualTo("USD")
                // variant1Price * 100 * 1 = 4242
                assertThat(price.retailPrice!!.amountCents).isEqualTo(4242L)

                // wholesale = (MULTIPLY, 100)
                assertThat(price.wholesalePrice!!.currency).isEqualTo("USD")
                // variant1Price * 100 * 1 = 4242
                assertThat(price.retailPrice!!.amountCents).isEqualTo(4242L)
            }
        }
    }

    @Test
    fun `uses pos_product_option_prices table for shopify variant pricing`() {
        val now = clock.currentInstant().toString()

        val variantPrice = 42.42
        val variantWithCADAndUSD = createVariantWithPrices(
            i = 1,
            price = variantPrice.toString(),
            presentmentPrices = listOf(
                makePresentmentPrice(100.0, "USD"),
                makePresentmentPrice(150.0, "CAD"),
            ),
        )

        val productWithCADAndUSD = ShopifyProduct(
            createdAt = now,
            updatedAt = now,
            id = 0,
            title = "Shopify Product",
            status = ShopifyProduct.Status.active,
            images = listOf(),
            options = listOf(
                ShopifyProductOption(
                    id = 9001,
                    name = "Color",
                    position = 1,
                    values = listOf(variantWithCADAndUSD.option1!!),
                ),
            ),
            variants = listOf(variantWithCADAndUSD),
        )
        shopifyClient.addProduct(productWithCADAndUSD, enrich = false)

        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        brandsPosTester.inBrandLinkScope {
            val conversionResult = transactor.callPrimary { session ->
                val dbPosProduct = TestShopifyQueryHelper.getSingleProduct(session)
                assertThat(dbPosProduct.name).isEqualTo(productWithCADAndUSD.title)

                with(dbPosProduct.options.single()) {
                    assertThat(external_id).isEqualTo(variantWithCADAndUSD.id.toString())
                    assertThat(name).isEqualTo(variantWithCADAndUSD.title)

                    val dbBrandLink = BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!)

                    shopifyToFaireProductConverter.toFaireCreateInternalProduct(
                        session = session,
                        dbPosProduct = dbPosProduct,
                        dbPosProductOptionIds = dbPosProduct.options.map { it.id },
                        productCreationLifecycleState = ProductCreationLifecycleState.DRAFT,
                        idempotencePrefix = "IDEM",
                        imagePushResult = ImagePushResult(mapOf()),
                        dbPriceConversionSetting = dbBrandLink.price_conversion_settings,
                        caseSize = 2,
                        minOrderQuantity = null,
                        taxonomyTypeToken = "tt_existing".toToken(),
                    )
                }
            }
            val conversionProduct = (conversionResult as ShopifyToFaireProductConverter.ConversionResult.Success).product

            val conversionOptionPrices = conversionProduct.options.single().prices
            assertThat(conversionOptionPrices).hasSize(2)
            with(conversionOptionPrices.single { it.retailPrice?.currency == "USD" }) {
                // retail = (MULTIPLY, 100)
                assertThat(retailPrice!!.currency).isEqualTo("USD")
                // usd price * 100 = 10000
                assertThat(retailPrice!!.amountCents).isEqualTo(100_00L)

                // wholesale = (MULTIPLY, 50)
                assertThat(wholesalePrice!!.currency).isEqualTo("USD")
                // usd price * 50 = 5000
                assertThat(wholesalePrice!!.amountCents).isEqualTo(50_00L)
            }

            with(conversionOptionPrices.single { it.retailPrice?.currency == "CAD" }) {
                // retail = (MULTIPLY, 100)
                assertThat(retailPrice!!.currency).isEqualTo("CAD")
                // cad price * 100 = 15000
                assertThat(retailPrice!!.amountCents).isEqualTo(150_00L)

                // wholesale = (MULTIPLY, 50)
                assertThat(wholesalePrice!!.currency).isEqualTo("CAD")
                // cad price * 50 = 7500
                assertThat(wholesalePrice!!.amountCents).isEqualTo(75_00L)
            }
        }
    }

    @Test
    fun `do not convert prices if they are $0`() {
        shopifyClient.shopCurrency = "CAD"
        val now = clock.currentInstant().toString()

        val variantWithSomeZeroPrices = createVariantWithPrices(
            i = 1,
            price = "0",
            presentmentPrices = listOf(
                makePresentmentPrice(0.0, "CAD"),
                makePresentmentPrice(0.0, "USD"),
                makePresentmentPrice(100.0, "EUR"),
            ),
        )

        val productWithCAD = ShopifyProduct(
            createdAt = now,
            updatedAt = now,
            id = 0,
            title = "Shopify Product",
            status = ShopifyProduct.Status.active,
            images = listOf(),
            options = listOf(
                ShopifyProductOption(
                    id = 9001,
                    name = "Color",
                    position = 1,
                    values = listOf(variantWithSomeZeroPrices.option1!!),
                ),
            ),
            variants = listOf(variantWithSomeZeroPrices),
        )
        shopifyClient.addProduct(productWithCAD, enrich = false)

        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        brandsPosTester.inBrandLinkScope {
            val conversionResult = transactor.callPrimary { session ->
                val dbPosProduct = TestShopifyQueryHelper.getSingleProduct(session)

                with(dbPosProduct) {
                    assertThat(name).isEqualTo(productWithCAD.title)
                    val dbOption = options.single()
                    assertThat(dbOption.external_id).isEqualTo(variantWithSomeZeroPrices.id.toString())
                    assertThat(dbOption.prices.firstOrNull { it.currency_code == "CAD" }!!.price_minor).isEqualTo(0)
                    assertThat(dbOption.prices.firstOrNull { it.currency_code == "USD" }!!.price_minor).isEqualTo(0)
                    assertThat(dbOption.prices.firstOrNull { it.currency_code == "EUR" }!!.price_minor).isEqualTo(100_00L)
                    assertThat(dbOption.price_amount).isEqualTo(0)
                    assertThat(dbOption.price_currency).isEqualTo("CAD")
                }

                val dbBrandLink = BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!)

                shopifyToFaireProductConverter.toFaireCreateInternalProduct(
                    session = session,
                    dbPosProduct = dbPosProduct,
                    dbPosProductOptionIds = dbPosProduct.options.map { it.id },
                    productCreationLifecycleState = ProductCreationLifecycleState.DRAFT,
                    idempotencePrefix = "IDEM",
                    imagePushResult = ImagePushResult(mapOf()),
                    dbPriceConversionSetting = dbBrandLink.price_conversion_settings,
                    caseSize = 2,
                    minOrderQuantity = null,
                    taxonomyTypeToken = "tt_existing".toToken(),
                )
            }
            val conversionProduct = (conversionResult as ShopifyToFaireProductConverter.ConversionResult.Success).product

            with(conversionProduct.options.single().prices.single()) {
                assertThat(wholesalePrice!!.amountCents).isEqualTo(50_00L)
                assertThat(wholesalePrice!!.currency).isEqualTo("EUR")
                assertThat(retailPrice!!.amountCents).isEqualTo(100_00L)
                assertThat(retailPrice!!.currency).isEqualTo("EUR")
            }
        }
    }

    @Test
    fun `only imports supported currencies`() {
        val supportedCurrencies = setOf(
            CurrencyUnit.USD,
            CurrencyUnit.EUR,
            CurrencyUnit.CAD,
            CurrencyUnit.GBP,
            CurrencyUnit.AUD,
        )
        val variousUnsupportedCurrencies = setOf(CurrencyUnit.AFN, CurrencyUnit.UYU, CurrencyUnit.JPY)

        val now = clock.currentInstant().toString()

        val variantPrice = 42.42
        val supportedPresentmentPrices = supportedCurrencies.map { currency ->
            makePresentmentPrice(
                amount = 1.00,
                currencyCode = currency.toString(),
            )
        }
        val unsupportedPresentmentPrices = variousUnsupportedCurrencies.map { currency ->
            makePresentmentPrice(
                amount = 1.00,
                currencyCode = currency.toString(),
            )
        }

        val variantPresentmentPrices = supportedPresentmentPrices + unsupportedPresentmentPrices
        val variantWithSupportedAndUnsupportedPrices = createVariantWithPrices(
            i = 1,
            price = variantPrice.toString(),
            presentmentPrices = variantPresentmentPrices,
        )

        val productWithSupportedAndUnsupportedPrices = ShopifyProduct(
            createdAt = now,
            updatedAt = now,
            id = 0,
            title = "Shopify Product",
            status = ShopifyProduct.Status.active,
            images = listOf(),
            options = listOf(
                ShopifyProductOption(
                    id = 9001,
                    name = "Color",
                    position = 1,
                    values = listOf(variantWithSupportedAndUnsupportedPrices.option1!!),
                ),
            ),
            variants = listOf(variantWithSupportedAndUnsupportedPrices),
        )
        shopifyClient.addProduct(productWithSupportedAndUnsupportedPrices, enrich = false)

        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        brandsPosTester.inBrandLinkScope {
            val conversionResult = transactor.callPrimary { session ->
                val dbPosProduct = TestShopifyQueryHelper.getSingleProduct(session)

                val dbBrandLink = BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!)

                shopifyToFaireProductConverter.toFaireCreateInternalProduct(
                    session = session,
                    dbPosProduct = dbPosProduct,
                    dbPosProductOptionIds = dbPosProduct.options.map { it.id },
                    productCreationLifecycleState = ProductCreationLifecycleState.DRAFT,
                    idempotencePrefix = "IDEM",
                    imagePushResult = ImagePushResult(mapOf()),
                    dbPriceConversionSetting = dbBrandLink.price_conversion_settings,
                    caseSize = 2,
                    minOrderQuantity = null,
                    taxonomyTypeToken = "tt_existing".toToken(),
                )
            }
            val conversionProduct = (conversionResult as ShopifyToFaireProductConverter.ConversionResult.Success).product

            with(conversionProduct.options.single()) {
                assertThat(prices.map { it.retailPrice!!.currency!!.toCurrencyUnit()!!.toFaireCurrencyUnit() })
                    .containsExactlyInAnyOrderElementsOf(supportedCurrencies)
                assertThat(prices.map { it.wholesalePrice!!.currency!!.toCurrencyUnit()!!.toFaireCurrencyUnit() })
                    .containsExactlyInAnyOrderElementsOf(supportedCurrencies)
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `product with no supported presentment prices falls back to variant price`() {
        val now = clock.currentInstant().toString()

        val variantPrice = 42.42
        val variantWithNoSupportedPrices = createVariantWithPrices(
            i = 1,
            price = variantPrice.toString(),
            presentmentPrices = listOf(
                makePresentmentPrice(100.0, "JPY"),
                makePresentmentPrice(150.0, "AMD"),
                makePresentmentPrice(200.0, "STD"),
            ),
        )

        val productWithNoSupportedPrices = ShopifyProduct(
            createdAt = now,
            updatedAt = now,
            id = 0,
            title = "Shopify Product",
            status = ShopifyProduct.Status.active,
            images = listOf(),
            options = listOf(
                ShopifyProductOption(
                    id = 9001,
                    name = "Color",
                    position = 1,
                    values = listOf(variantWithNoSupportedPrices.option1!!),
                ),
            ),
            variants = listOf(variantWithNoSupportedPrices),
        )
        shopifyClient.addProduct(productWithNoSupportedPrices, enrich = false)

        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        brandsPosTester.inBrandLinkScope {
            val conversionResult = transactor.callPrimary { session ->
                val dbPosProduct = TestShopifyQueryHelper.getSingleProduct(session)

                with(dbPosProduct) {
                    assertThat(name).isEqualTo(productWithNoSupportedPrices.title)
                    assertThat(options).hasSize(1)

                    val dbOption = options.single { it.external_id == "1" }
                    assertThat(dbOption.external_id).isEqualTo(variantWithNoSupportedPrices.id.toString())
                    assertThat(dbOption.name).isEqualTo(variantWithNoSupportedPrices.title)
                }
                val dbBrandLink = BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!)

                shopifyToFaireProductConverter.toFaireCreateInternalProduct(
                    session = session,
                    dbPosProduct = dbPosProduct,
                    dbPosProductOptionIds = dbPosProduct.options.map { it.id },
                    productCreationLifecycleState = ProductCreationLifecycleState.DRAFT,
                    idempotencePrefix = "IDEM",
                    imagePushResult = ImagePushResult(mapOf()),
                    dbPriceConversionSetting = dbBrandLink.price_conversion_settings,
                    caseSize = 2,
                    minOrderQuantity = null,
                    taxonomyTypeToken = "tt_existing".toToken(),
                )
            }

            val conversionProduct = (conversionResult as ShopifyToFaireProductConverter.ConversionResult.Success).product
            assertThat(conversionProduct.options).hasSize(1)
            with(conversionProduct.options.single { it.sku == variantWithNoSupportedPrices.sku }.prices.single()) {
                assertThat(retailPrice!!.currency).isEqualTo("USD")
                assertThat(wholesalePrice!!.currency).isEqualTo("USD")
                // retail = (MULTIPLY, 200)
                // 42.42 * 1 = 4242
                assertThat(retailPrice!!.amountCents).isEqualTo(4242)
                // retail = (MULTIPLY, 50)
                // 42.42 * 0.5 = 12.12
                assertThat(wholesalePrice!!.amountCents).isEqualTo(2121)
            }
        }
    }

    private fun createVariantWithPrices(
        i: Long,
        price: String? = null,
        presentmentPrices: List<ShopifyProductVariant.PresentmentPrice> = listOf(),
    ): ShopifyProductVariant {
        return ShopifyProductVariant(
            createdAt = clock.currentInstant().toString(),
            updatedAt = clock.currentInstant().toString(),
            id = i,
            title = "Variant_$i",
            weight = 1.0,
            weightUnit = "g",
            option1 = "Option_$i",
            sku = "SKU_$i",
            inventoryItemId = (12345 + i),
            presentmentPrices = presentmentPrices,
            price = price,
        )
    }

    private fun makePresentmentPrice(
        amount: Double,
        currencyCode: String,
    ): ShopifyProductVariant.PresentmentPrice {
        return ShopifyProductVariant.PresentmentPrice(
            price = ShopifyProductVariant.PresentmentPrice.Price(currencyCode, amount.toString()),
        )
    }
}
