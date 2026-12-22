package com.faire.shop_integration.converters
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationMap.Entry
import com.faire.proto.measurements.MassUnit
import com.faire.proto.shopify.ShopifyImage
import com.faire.proto.shopify.ShopifyInventoryItem
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductOption
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.proto.shopify.UpdateShopifyInventoryItemRequest
import com.faire.retailers.internal_service.InternalProductOption.Variation
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.PriceConversionSetting
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.converters.ShopifyToFaireProductConverter.Companion.SHOPIFY_DEFAULT_OPTION_NAME
import com.faire.shop_integration.converters.ShopifyToFaireProductConverter.Companion.SHOPIFY_DEFAULT_OPTION_VALUE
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
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRESYNC)
internal class ShopifyToFaireProductConversionTest {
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
    fun `convert multi-option posProduct to faire product for creation`() {
        val now = clock.currentInstant().toString()

        val imageId1 = 42L
        val imageId2 = 420L
        val imageIdMissingFromImageTokensMap = 4200L // conversion should ignore if id does not exist in imageTokensMap
        val imageToken1 = "i_image1"
        val imageToken2 = "i_image2"

        // create the map of shopify id -> faire image token as if the images were uploaded
        val imagePushResult = ImagePushResult(
            imageExternalIdToToken = mapOf(
                imageId1.toString() to imageToken1.toToken(),
                imageId2.toString() to imageToken2.toToken(),
                // no entry for imageIdMissingFromImageTokensMap
            ),
        )

        val variant1Price = 42.42
        val redVariant = ShopifyProductVariant(
            createdAt = now,
            updatedAt = now,
            id = 1L,
            title = "Red Variant",
            weight = 1.0,
            weightUnit = "g",
            option1 = "Red",
            sku = "RED",
            imageId = imageId1,
            inventoryItemId = 12345L,
            presentmentPrices = listOf(makePresentmentPrice(variant1Price, "USD")),
        )

        val greenVariant = ShopifyProductVariant(
            createdAt = now,
            updatedAt = now,
            id = 2L,
            title = "Green Variant",
            weight = 2.0,
            weightUnit = "kg",
            option1 = "Green",
            sku = "GRN",
            imageId = imageId2,
            presentmentPrices = listOf(makePresentmentPrice(420.0, "INR")),
        )

        val blueVariant = ShopifyProductVariant(
            createdAt = now,
            updatedAt = now,
            id = 3L,
            title = "Blue Variant",
            weight = 3.0,
            weightUnit = "oz",
            option1 = "Blue",
            sku = "BLU",
        )

        val purpleVariant = ShopifyProductVariant(
            createdAt = now,
            updatedAt = now,
            id = 4L,
            title = "Purple Variant",
            weight = 3.0,
            weightUnit = "lb",
            option1 = "Purple",
            sku = "PUR",
        )

        val yellowVariant = ShopifyProductVariant(
            createdAt = now,
            updatedAt = now,
            id = 5L,
            title = "Yellow Variant",
            weight = 0.0,
            weightUnit = "lb",
            option1 = "Yellow",
            sku = "YEL",
        )

        val brownVariant = ShopifyProductVariant(
            createdAt = now,
            updatedAt = now,
            id = 6L,
            title = "Brown Variant",
            option1 = "Brown",
            sku = "BRO",
        )

        val product = ShopifyProduct(
            createdAt = now,
            updatedAt = now,
            id = 0,
            title = "Shopify Product",
            productType = "Paper",
            status = ShopifyProduct.Status.active,
            images = listOf(
                ShopifyImage(
                    id = imageId1,
                    src = "http://haha.com/image1.png",
                ),
                ShopifyImage(
                    id = imageId2,
                    src = "http://haha.com/image2.png",
                ),
                ShopifyImage(
                    id = imageIdMissingFromImageTokensMap,
                    src = "http://haha.com/image4200.png",
                ),
            ),
            options = listOf(
                ShopifyProductOption(
                    id = 9001,
                    name = "Color",
                    position = 1,
                    values = listOf("Red", "Green", "Blue", "Purple", "Yellow", "Brown"),
                ),
            ),
            variants = listOf(redVariant, greenVariant, blueVariant, purpleVariant, yellowVariant, brownVariant),
            bodyHtml = """
         <h1>Heading 1</h1>
         <p> some paragraph. blaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaah <p>
         <table>
           <tr>
             <td> cell 1 </td>
             <td> cell 2 </td>
           </tr>
         </table>
            """.trimIndent(),
        )
        shopifyClient.addProduct(product, enrich = false)

        shopifyClient.updateInventoryItem(
            UpdateShopifyInventoryItemRequest(
                ShopifyInventoryItem(
                    id = redVariant.inventoryItemId,
                    requiresShipping = false,
                    harmonizedSystemCode = "123456",
                ),
            ),
        )

        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        val updatedBrandSettings = brandsPosTester.getBrandSettings().copy(
            retail_price_conversion_setting = PriceConversionSetting(
                percentage = 200L,
            ),
            wholesale_price_conversion_setting = PriceConversionSetting(
                percentage = 100L,
            ),
        )
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = updatedBrandSettings,
            ),
        )

        brandsPosTester.inBrandLinkScope {
            val conversionResult = transactor.callPrimary { session ->
                val dbPosProduct = TestShopifyQueryHelper.getSingleProduct(session)

                with(dbPosProduct) {
                    assertThat(name).isEqualTo(product.title)
                    assertThat(options).hasSize(6)

                    val dbRedOption = options.single { it.external_id == "1" }
                    assertThat(dbRedOption.external_id).isEqualTo(redVariant.id.toString())
                    assertThat(dbRedOption.name).isEqualTo(redVariant.title)
                    assertThat(dbRedOption.sku).isEqualTo(redVariant.sku)
                    assertThat(dbRedOption.mass).isEqualTo(redVariant.weight)
                    assertThat(dbRedOption.mass_unit).isEqualTo(MassUnit.GRAMS)
                    assertThat(dbRedOption.harmonized_system_code).isEqualTo("123456")
                    val dbVariationOfRedOption = dbRedOption.variations.single()
                    assertThat(dbVariationOfRedOption.name).isEqualTo(product.options[0].name)
                    assertThat(dbVariationOfRedOption.value).isEqualTo(redVariant.option1)

                    val dbGreenOption = options.single { it.external_id == "2" }
                    assertThat(dbGreenOption.external_id).isEqualTo(greenVariant.id.toString())
                    assertThat(dbGreenOption.name).isEqualTo(greenVariant.title)
                    assertThat(dbGreenOption.sku).isEqualTo(greenVariant.sku)
                    assertThat(dbGreenOption.mass).isEqualTo(greenVariant.weight)
                    assertThat(dbGreenOption.mass_unit).isEqualTo(MassUnit.KILOGRAMS)
                    val dbVariationOfGreenOption = dbGreenOption.variations.single()
                    assertThat(dbVariationOfGreenOption.name).isEqualTo(product.options[0].name)
                    assertThat(dbVariationOfGreenOption.value).isEqualTo(greenVariant.option1)

                    val dbBlueOption = options.single { it.external_id == "3" }
                    assertThat(dbBlueOption.external_id).isEqualTo(blueVariant.id.toString())
                    assertThat(dbBlueOption.name).isEqualTo(blueVariant.title)
                    assertThat(dbBlueOption.sku).isEqualTo(blueVariant.sku)
                    assertThat(dbBlueOption.mass).isEqualTo(blueVariant.weight)
                    assertThat(dbBlueOption.mass_unit).isEqualTo(MassUnit.OUNCES)
                    val dbVariationOfBlueOption = dbBlueOption.variations.single()
                    assertThat(dbVariationOfBlueOption.name).isEqualTo(product.options[0].name)
                    assertThat(dbVariationOfBlueOption.value).isEqualTo(blueVariant.option1)

                    val dbPurpleOption = options.single { it.external_id == "4" }
                    assertThat(dbPurpleOption.external_id).isEqualTo(purpleVariant.id.toString())
                    assertThat(dbPurpleOption.name).isEqualTo(purpleVariant.title)
                    assertThat(dbPurpleOption.sku).isEqualTo(purpleVariant.sku)
                    assertThat(dbPurpleOption.mass).isEqualTo(purpleVariant.weight)
                    assertThat(dbPurpleOption.mass_unit).isEqualTo(MassUnit.POUNDS)
                    val dbVariationOfPurpleOption = dbPurpleOption.variations.single()
                    assertThat(dbVariationOfPurpleOption.name).isEqualTo(product.options[0].name)
                    assertThat(dbVariationOfPurpleOption.value).isEqualTo(purpleVariant.option1)

                    val dbYellowOption = options.single { it.external_id == "5" }
                    assertThat(dbYellowOption.external_id).isEqualTo(yellowVariant.id.toString())
                    assertThat(dbYellowOption.name).isEqualTo(yellowVariant.title)
                    assertThat(dbYellowOption.sku).isEqualTo(yellowVariant.sku)
                    assertThat(dbYellowOption.mass).isEqualTo(yellowVariant.weight)
                    assertThat(dbYellowOption.mass_unit).isEqualTo(MassUnit.POUNDS)

                    val dbBrownOption = options.single { it.external_id == "6" }
                    assertThat(dbBrownOption.external_id).isEqualTo(brownVariant.id.toString())
                    assertThat(dbBrownOption.name).isEqualTo(brownVariant.title)
                    assertThat(dbBrownOption.sku).isEqualTo(brownVariant.sku)
                    assertThat(dbBrownOption.mass).isNull()
                    assertThat(dbBrownOption.mass_unit).isNull()
                }

                val dbBrandLink = BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!)

                shopifyToFaireProductConverter.toFaireCreateInternalProduct(
                    session = session,
                    dbPosProduct = dbPosProduct,
                    dbPosProductOptionIds = dbPosProduct.options.map { it.id },
                    productCreationLifecycleState = ProductCreationLifecycleState.DRAFT,
                    idempotencePrefix = "IDEM",
                    imagePushResult = imagePushResult,
                    dbPriceConversionSetting = dbBrandLink.price_conversion_settings,
                    caseSize = 2,
                    minOrderQuantity = null,
                    taxonomyTypeToken = "tt_existing".toToken(),
                )
            }

            val convertedProduct = (conversionResult as ShopifyToFaireProductConverter.ConversionResult.Success).product
            with(convertedProduct) {
                assertThat(idempotenceToken).isEqualTo("IDEM_${product.id}")
                assertThat(name).isEqualTo(product.title)
                assertThat(lifecycleState).isEqualTo(Product.LifecycleState.DRAFT)
                assertThat(variationMap).isEqualTo(
                    ProductVariationMap(
                        listOf(
                            Entry(
                                name = "Color",
                                values = listOf("Red", "Green", "Blue", "Purple", "Yellow", "Brown"),
                            ),
                        ),
                    ),
                )
                assertThat(imageTokens).containsExactly(imageToken1, imageToken2)
                assertThat(unitMultiplier).isEqualTo(2)
                assertThat(minOrderQuantity).isEqualTo(2)
                assertThat(options).hasSize(6)
                assertThat(taxonomyTypeToken).isEqualTo("tt_existing")
                assertThat(externalTaxonomyType).isEqualTo("Paper")

                assertThat(description).isEqualTo(
                    "Heading 1\n\n some paragraph. blaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaah \n\n\n\n " +
                        "cell 1  cell 2 ",
                )
            }

            val redOption = convertedProduct.options.single { it.sku == "RED" }
            with(redOption) {
                assertThat(idempotenceToken).isEqualTo("IDEM_${redVariant.id}")
                assertThat(variations).containsExactly(Variation("Color", "Red"))
                assertThat(imageTokens).containsExactly(imageToken1)
                assertThat(sku).isEqualTo(redVariant.sku)
                assertThat(tariffCode).isEqualTo("123456")
                assertThat(weight).isEqualTo(1.0)
                assertThat(massUnit).isEqualTo(MassUnit.GRAMS)
            }

            with(redOption.prices.single()) {
                // retail = (MULTIPLY, 200)
                assertThat(retailPrice!!.currency).isEqualTo("USD")
                // 42.42 * 100 * 2 = 8484
                assertThat(retailPrice!!.amountCents).isEqualTo(8484L)
                // wholesale = (MULTIPLY, 100)
                assertThat(wholesalePrice!!.currency).isEqualTo("USD")
                // 42.42 * 100 * 1 = 4242
                assertThat(wholesalePrice!!.amountCents).isEqualTo(4242L)
            }

            with(convertedProduct.options.single { it.sku == "GRN" }) {
                assertThat(idempotenceToken).isEqualTo("IDEM_${greenVariant.id}")
                assertThat(variations).containsExactly(Variation("Color", "Green"))
                assertThat(imageTokens).containsExactly(imageToken2)
                assertThat(sku).isEqualTo(greenVariant.sku)
                assertThat(tariffCode).isNull()
                assertThat(weight).isEqualTo(2.0)
                assertThat(massUnit).isEqualTo(MassUnit.KILOGRAMS)

                // No USD prices
                assertThat(prices).isEmpty()
            }

            with(convertedProduct.options.single { it.sku == "BLU" }) {
                assertThat(weight).isEqualTo(3.0)
                assertThat(massUnit).isEqualTo(MassUnit.OUNCES)
            }

            with(convertedProduct.options.single { it.sku == "PUR" }) {
                assertThat(weight).isEqualTo(3.0)
                assertThat(massUnit).isEqualTo(MassUnit.POUNDS)
            }

            // Don't convert weight if it is zero
            with(convertedProduct.options.single { it.sku == "YEL" }) {
                assertThat(weight).isNull()
                assertThat(massUnit).isNull()
            }

            // Don't convert weight if it is null
            with(convertedProduct.options.single { it.sku == "BRO" }) {
                assertThat(weight).isNull()
                assertThat(massUnit).isNull()
            }
        }
    }

    @Test
    fun `convert with case sensitive duplicate variation names`() {
        val now = clock.currentInstant().toString()

        val variant1 = ShopifyProductVariant(
            createdAt = now,
            updatedAt = now,
            id = 1L,
            title = "Red - green Variant",
            option1 = "Red",
            option2 = "green",
            sku = "Red-green",
        )

        val variant2 = ShopifyProductVariant(
            createdAt = now,
            updatedAt = now,
            id = 2L,
            title = "Bright Red - green Variant",
            option1 = "Bright Red",
            option2 = "green",
            sku = "BrightRed-green",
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
                    values = listOf("Red", "Bright Red"),
                ),
                ShopifyProductOption(
                    id = 9002,
                    name = "color",
                    position = 2,
                    values = listOf("green", "light green"),
                ),
            ),
            variants = listOf(variant1, variant2),
        )
        shopifyClient.addProduct(product, enrich = false)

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
                    caseSize = null,
                    minOrderQuantity = null,
                )
            }

            val convertedProduct = (conversionResult as ShopifyToFaireProductConverter.ConversionResult.Success).product
            with(convertedProduct) {
                assertThat(variationMap).isEqualTo(
                    ProductVariationMap(
                        listOf(
                            Entry(name = "Color-1", values = listOf("Red", "Bright Red")),
                            Entry(name = "color-2", values = listOf("green")),
                        ),
                    ),
                )
                assertThat(options).hasSize(2)
                assertThat(taxonomyTypeToken).isNull()
                assertThat(unitMultiplier).isNull()
                assertThat(minOrderQuantity).isNull()
            }

            assertThat(convertedProduct.options.single { it.sku == "Red-green" }.variations).containsExactly(
                Variation("Color-1", "Red"),
                Variation("color-2", "green"),
            )
            assertThat(convertedProduct.options.single { it.sku == "BrightRed-green" }.variations).containsExactly(
                Variation("Color-1", "Bright Red"),
                Variation("color-2", "green"),
            )
        }
    }

    @Test
    fun `convert shopify product with default variant to Faire no-option product`() {
        val now = clock.currentInstant().toString()

        val variant = ShopifyProductVariant(
            createdAt = now,
            updatedAt = now,
            id = 1L,
            title = "some random text",
            option1 = SHOPIFY_DEFAULT_OPTION_VALUE,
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
                    name = SHOPIFY_DEFAULT_OPTION_NAME,
                    position = 1,
                    values = listOf(SHOPIFY_DEFAULT_OPTION_VALUE),
                ),
            ),
            variants = listOf(variant),
        )
        shopifyClient.addProduct(product, enrich = false)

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
                    caseSize = null,
                    minOrderQuantity = null,
                )
            }

            with((conversionResult as ShopifyToFaireProductConverter.ConversionResult.Success).product) {
                assertThat(variationMap).isEqualTo(ProductVariationMap())
                assertThat(options.single().variations).isEmpty()
                assertThat(taxonomyTypeToken).isNull()
            }
        }
    }

    @Test
    fun `rearranged shopify options convert to the correct variationMap`() {
        val now = clock.currentInstant().toString()

        val variant1 = ShopifyProductVariant(
            createdAt = now,
            updatedAt = now,
            id = 1L,
            title = "Red Variant",
            option1 = "Red",
            option2 = "Small",
            sku = "RED",
        )

        val variant2 = ShopifyProductVariant(
            createdAt = now,
            updatedAt = now,
            id = 2L,
            title = "Green Variant",
            option1 = "Green",
            option2 = "Small",
            sku = "GRN",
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
                    values = listOf("Red", "Green"),
                    position = 1,
                ),
                ShopifyProductOption(
                    id = 9002,
                    name = "Size",
                    values = listOf("Small"),
                    position = 2,
                ),
            ),
            variants = listOf(variant1, variant2),
        )
        val addedProduct = shopifyClient.addProduct(product, enrich = false)

        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        brandsPosTester.inBrandLinkScope {
            val conversionResult = transactor.callPrimary { session ->
                TestShopifyQueryHelper.assertVariantOptionStructureMatches(session, addedProduct)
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
                    caseSize = null,
                    minOrderQuantity = null,
                )
            }

            val convertedProduct = (conversionResult as ShopifyToFaireProductConverter.ConversionResult.Success).product
            with(convertedProduct) {
                assertThat(idempotenceToken).isEqualTo("IDEM_${product.id}")
                assertThat(name).isEqualTo(product.title)
                assertThat(lifecycleState).isEqualTo(Product.LifecycleState.DRAFT)
                assertThat(variationMap).isEqualTo(
                    ProductVariationMap(
                        listOf(
                            Entry(name = "Color", values = listOf("Red", "Green")),
                            Entry(name = "Size", values = listOf("Small")),
                        ),
                    ),
                )
                assertThat(options).hasSize(2)
                assertThat(taxonomyTypeToken).isNull()
            }

            with(convertedProduct.options.single { it.sku == "RED" }) {
                assertThat(idempotenceToken).isEqualTo("IDEM_${variant1.id}")
                assertThat(variations).containsExactly(Variation("Color", "Red"), Variation("Size", "Small"))
                assertThat(sku).isEqualTo(variant1.sku)
            }

            with(convertedProduct.options.single { it.sku == "GRN" }) {
                assertThat(idempotenceToken).isEqualTo("IDEM_${variant2.id}")
                assertThat(variations).containsExactly(Variation("Color", "Green"), Variation("Size", "Small"))
                assertThat(sku).isEqualTo(variant2.sku)
            }
        }

        val productWithSwappedOptions = addedProduct.copy(
            options = listOf(addedProduct.options[1].copy(position = 1), addedProduct.options[0].copy(position = 2)),
            variants = addedProduct.variants.map { variant ->
                variant.copy(option1 = variant.option2, option2 = variant.option1)
            },
        )

        val updatedProduct = shopifyClient.updateProduct(productWithSwappedOptions, enrich = false)
        clock.advance(2, TimeUnit.HOURS)
        shopifyIntegrationTester.runPullTasks()

        brandsPosTester.inBrandLinkScope {
            val conversionResultWithSwappedOptions = transactor.callPrimary { session ->
                TestShopifyQueryHelper.assertVariantOptionStructureMatches(session, updatedProduct)
                val dbPosProduct = TestShopifyQueryHelper.getSingleProduct(session)
                val dbBrandLink = BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!)

                shopifyToFaireProductConverter.toFaireCreateInternalProduct(
                    session = session,
                    dbPosProduct = dbPosProduct,
                    dbPosProductOptionIds = dbPosProduct.options.map { it.id },
                    productCreationLifecycleState = ProductCreationLifecycleState.DRAFT,
                    idempotencePrefix = "IDEM2",
                    imagePushResult = ImagePushResult(mapOf()),
                    dbPriceConversionSetting = dbBrandLink.price_conversion_settings,
                    caseSize = null,
                    minOrderQuantity = null,
                )
            }

            val swappedProduct =
                (conversionResultWithSwappedOptions as ShopifyToFaireProductConverter.ConversionResult.Success).product
            with(swappedProduct) {
                assertThat(idempotenceToken).isEqualTo("IDEM2_${product.id}")
                assertThat(name).isEqualTo(product.title)
                assertThat(taxonomyTypeToken).isNull()
                assertThat(lifecycleState).isEqualTo(Product.LifecycleState.DRAFT)
                assertThat(variationMap).isEqualTo(
                    ProductVariationMap(
                        listOf(
                            Entry(name = "Size", values = listOf("Small")),
                            Entry(name = "Color", values = listOf("Red", "Green")),
                        ),
                    ),
                )
                assertThat(options).hasSize(2)
            }

            with(swappedProduct.options.single { it.sku == "RED" }) {
                assertThat(idempotenceToken).isEqualTo("IDEM2_${variant1.id}")
                assertThat(variations).containsExactly(Variation("Size", "Small"), Variation("Color", "Red"))
                assertThat(sku).isEqualTo(variant1.sku)
            }

            with(swappedProduct.options.single { it.sku == "GRN" }) {
                assertThat(idempotenceToken).isEqualTo("IDEM2_${variant2.id}")
                assertThat(variations).containsExactly(Variation("Size", "Small"), Variation("Color", "Green"))
                assertThat(sku).isEqualTo(variant2.sku)
            }
        }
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
