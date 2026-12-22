package com.faire.shop_integration.converters
import com.faire.address.Country
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.shopify.ShopifyInventoryItem
import com.faire.proto.shopify.UpdateShopifyInventoryItemRequest
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.catalog.FaireProductImagePusher.ImagePushResult
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductContentSyncService.MatchedPosProductOptionToProductOptionToken
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.shopify.ShopifyPosEntityUpdater
import com.faire.shop_integration.syncpos.shopify.TestShopifyQueryHelper
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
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
internal class ShopifyToFaireCountryOfOriginTest {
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
    private lateinit var shopifyPosEntityUpdater: ShopifyPosEntityUpdater

    @Inject
    private lateinit var shopifyToFaireProductConverter: ShopifyToFaireProductConverter

    @Inject
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        shopifyClient.addLocation("location 1")
        shopifyIntegrationTester.runPullTasks()
    }

    @Test
    fun `convert product with country of origin to faire product`() {
        val product = TestShopifyProducts.buildValidShopifyProduct(productId = 1L, numberOfVariants = 1)
        val variant = product.variants.single()

        shopifyClient.addProduct(product, enrich = false)

        setVariantCountryOfOrigin(variant.inventoryItemId!!, "CA")

        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        brandsPosTester.inBrandLinkScope {
            val conversionResult = transactor.callPrimary { session ->
                val dbPosProduct = TestShopifyQueryHelper.getSingleProduct(session)

                // Verify country was correctly stored in DbPosProductOption
                assertThat(dbPosProduct.options.single().countryOfOrigin).isEqualTo(Country.CAN)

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

            // Verify country of origin was correctly mapped to madeInCountry
            assertThat(convertedProduct.madeInCountry).isEqualTo(ISO3166Alpha3.CAN)
        }
    }

    @Test
    fun `convert product without country of origin should have null madeInCountry`() {
        val product = TestShopifyProducts.buildValidShopifyProduct(productId = 1L, numberOfVariants = 1)

        shopifyClient.addProduct(product, enrich = false)

        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        brandsPosTester.inBrandLinkScope {
            val conversionResult = transactor.callPrimary { session ->
                val dbPosProduct = TestShopifyQueryHelper.getSingleProduct(session)

                // Verify country was not set in DbPosProductOption
                assertThat(dbPosProduct.options.single().countryOfOrigin).isNull()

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

            // Verify madeInCountry is null when no country of origin is provided
            assertThat(convertedProduct.madeInCountry).isNull()
        }
    }

    @Test
    fun `convert product with partial country of origin should have null madeInCountry`() {
        val product = TestShopifyProducts.buildValidShopifyProduct(productId = 1L, numberOfVariants = 4)

        shopifyClient.addProduct(product, enrich = false)

        // Set country of origin for first and third variants, leave second and fourth null
        setVariantCountryOfOrigin(product.variants[0].inventoryItemId!!, "CA")
        setVariantCountryOfOrigin(product.variants[2].inventoryItemId!!, "CA")

        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        brandsPosTester.inBrandLinkScope {
            val conversionResult = transactor.callPrimary { session ->
                val dbPosProduct = TestShopifyQueryHelper.getSingleProduct(session)

                // Verify some options have country set and some don't
                assertThat(dbPosProduct.options).hasSize(4)
                val countries = dbPosProduct.options.map { it.countryOfOrigin }
                assertThat(countries).containsExactlyInAnyOrder(Country.CAN, Country.CAN, null, null)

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

            // Verify madeInCountry is null when some options don't have country of origin
            assertThat(convertedProduct.madeInCountry).isNull()
        }
    }

    @Test
    fun `convert product with different countries of origin should have null madeInCountry`() {
        val product = TestShopifyProducts.buildValidShopifyProduct(productId = 1L, numberOfVariants = 2)

        shopifyClient.addProduct(product, enrich = false)

        // Set different countries for each variant
        setVariantCountryOfOrigin(product.variants[0].inventoryItemId!!, "CA")
        setVariantCountryOfOrigin(product.variants[1].inventoryItemId!!, "US")

        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        brandsPosTester.inBrandLinkScope {
            val conversionResult = transactor.callPrimary { session ->
                val dbPosProduct = TestShopifyQueryHelper.getSingleProduct(session)

                // Verify options have different countries
                assertThat(dbPosProduct.options).hasSize(2)
                val countries = dbPosProduct.options.map { it.countryOfOrigin }
                assertThat(countries).containsExactlyInAnyOrder(Country.CAN, Country.USA)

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

            // Verify madeInCountry is null when options have different countries
            assertThat(convertedProduct.madeInCountry).isNull()
        }
    }

    @Test
    fun `when there is no active brand link for the given pos product, contry of origin should be converted to null madeInCountry`() {
        val product = TestShopifyProducts.buildValidShopifyProduct(productId = 1L, numberOfVariants = 1)

        shopifyClient.addProduct(product, enrich = false)

        setVariantCountryOfOrigin(product.variants.single().inventoryItemId!!, "CA")

        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        // Unlink brand and pos links
        val brandLinkToken = brandsPosTester.brandLinkToken!!
        brandsPosTester.unlinkShopifySalesChannel()

        brandsPosTester.inBrandLinkScope {
            val conversionResult = transactor.callPrimary { session ->
                val dbPosProduct = TestShopifyQueryHelper.getSingleProduct(session)
                val dbBrandLink = BrandLinkQueries.findByToken(session, brandLinkToken)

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

            assertThat(convertedProduct.madeInCountry).isNull()
        }
    }

    @Test
    fun ` toFaireBrandProductUpdateForContentSync correctly processes countryOfOrigin changes into madeInCountry`() {
        val product = TestShopifyProducts.buildValidShopifyProduct(productId = 1L, numberOfVariants = 1)
        val variant = product.variants.single()

        // Add product without country of origin initially
        shopifyClient.addProduct(product, enrich = false)
        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        // Create the Faire product initially
        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()

        // Verify madeInCountry is null initially
        assertThat(faireProduct.madeInCountry).isNull()

        // Now update the inventory item with country of origin
        shopifyClient.updateInventoryItem(
            UpdateShopifyInventoryItemRequest(
                inventoryItem = ShopifyInventoryItem(
                    id = variant.inventoryItemId!!,
                    countryCodeOfOrigin = "CA",
                ),
            ),
        )

        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        // Test content sync update after country of origin was added
        brandsPosTester.inBrandLinkScope {
            val productUpdate = transactor.callPrimary { session ->
                val dbPosProduct = TestShopifyQueryHelper.getSingleProduct(session)

                // Verify country was updated in DbPosProductOption
                assertThat(dbPosProduct.options.single().countryOfOrigin).isEqualTo(Country.CAN)

                val faireProductOptionToken = faireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()

                // Test product update for content sync
                shopifyToFaireProductConverter.toFaireBrandProductUpdateForContentSync(
                    session = session,
                    dbPosProduct = dbPosProduct,
                    faireProductToken = faireProduct.token!!.toToken(),
                    faireBrandToken = brandsPosTester.brandToken,
                    matchedPosProductOptionsData = listOf(
                        MatchedPosProductOptionToProductOptionToken(
                            dbPosProductOption = dbPosProduct.options.single(),
                            faireProductOptionToken = faireProductOptionToken,
                        ),
                    ),
                    existingFaireMeasurementsByOptionToken = mapOf(),
                )
            }

            // Verify that the content sync update correctly sets madeInCountry
            assertThat(productUpdate.madeInCountry).isEqualTo(ISO3166Alpha3.CAN.name)
        }
    }

    @Test
    fun `REST edit without inventory item does not clear madeInCountry set by GraphQL sync`() {
        val product = TestShopifyProducts.buildValidShopifyProduct(productId = 1L, numberOfVariants = 1)
        val variant = product.variants.single()

        shopifyClient.addProduct(product, enrich = false)
        setVariantCountryOfOrigin(variant.inventoryItemId!!, "CA")

        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = TestShopifyQueryHelper.getSingleProduct(session)
            assertThat(dbPosProduct.options.single().countryOfOrigin).isEqualTo(Country.CAN)
        }

        transactor.callPrimary { session ->
            val dbPosProduct = TestShopifyQueryHelper.getSingleProduct(session)
            shopifyPosEntityUpdater.updateProductOption(
                session = session,
                posLinkToken = brandsPosTester.posLinkToken!!,
                dbOption = dbPosProduct.options.single(),
                shopifyProduct = product,
                shopifyVariant = variant.copy(updatedAt = clock.currentInstant().toString()),
                shopifyInventoryItem = null,
                shopCurrency = "USD",
                useCompareAtPriceIfMeetsCriteria = false,
            )
        }

        brandsPosTester.inBrandLinkScope {
            val conversionResult = transactor.callPrimary { session ->
                val dbPosProduct = TestShopifyQueryHelper.getSingleProduct(session)

                assertThat(dbPosProduct.options.single().countryOfOrigin).isEqualTo(Country.CAN)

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
            assertThat(convertedProduct.madeInCountry).isEqualTo(ISO3166Alpha3.CAN)
        }
    }

    private fun setVariantCountryOfOrigin(inventoryItemId: Long, countryCode: String) {
        shopifyClient.updateInventoryItem(
            UpdateShopifyInventoryItemRequest(
                inventoryItem = ShopifyInventoryItem(
                    id = inventoryItemId,
                    countryCodeOfOrigin = countryCode,
                ),
            ),
        )
    }
}
