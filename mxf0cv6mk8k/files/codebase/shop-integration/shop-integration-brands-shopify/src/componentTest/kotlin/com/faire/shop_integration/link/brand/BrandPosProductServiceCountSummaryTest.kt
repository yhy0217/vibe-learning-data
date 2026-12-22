package com.faire.shop_integration.link.brand

import com.faire.catalogs.products.deleteProduct
import com.faire.common.SecureRandomString
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_GRAPHQL_BRAND_GET_PRODUCT_MAX_SUPPORTED_VARIANTS
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.PUBLISHED
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_IDS
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_TAGS
import com.faire.shop_integration.BrandMatchRequest
import com.faire.shop_integration.GetPosProductCountSummaryResponse
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.sync.product.FaireBrandProductPullerJob
import com.faire.shop_integration.faire.brand.sync.product.FaireBrandProductPullerJobHandler
import com.faire.shop_integration.shopify_sales_channel.ShopifyDbPosProductValidator.Companion.MAX_SUPPORTED_PRODUCT_VARIANTS
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.product.ShopifyPosProductValidationResultsQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeProductsGraphQLClient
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

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class BrandPosProductServiceCountSummaryTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var faireBrandProductPullerJobHandler: FaireBrandProductPullerJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var productsGraphQLClient: FakeProductsGraphQLClient

    @Inject
    private lateinit var linkScoping: BrandLinkScoping

    @Inject
    private lateinit var brandPosProductService: BrandPosProductService

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var shopifyClient: FakeShopifyClient

    @BeforeEach
    fun setup() {
        // With startService = false, Misk's service lifecycle (and thus TestMigratorService) never
        // runs, so the schema must be migrated explicitly before any query touches these tables.
        databaseResetter.resetDatabase()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        shopifyClient = brandsPosTester.getShopifyClient()
    }

    @Test
    fun `returns a pos product count summary`() {
        val shopifyProduct1 = shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 1, tags = "tag1"),
            enrich = true,
        )
        val shopifyProduct2 = shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 2, tags = "tag1"),
            enrich = true,
        )
        shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 3, tags = "tag1", productImageMissing = true),
            enrich = true,
        )
        shopifyIntegrationTester.runPullTasks()
        with(getCountSummary(brandsPosTester)) {
            assertThat(missingRequiredInfoProductCount).isEqualTo(1)
            assertThat(posProductOptionLinkedCount).isEqualTo(0)
            assertThat(posProductOptionUnlinkedCount).isEqualTo(2)
            assertThat(posProductLinkedCount).isEqualTo(0)
            assertThat(posProductAvailableCount).isEqualTo(3)
        }

        // Brand starts import
        brandsPosTester.createBrandCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_IDS,
                productCreationLifecycleState = PUBLISHED,
                productIds = listOf(shopifyProduct1.id.toString(), shopifyProduct2.id.toString()),
            ),
        )

        // Only selected products are imported and published on Faire
        with(getCountSummary(brandsPosTester)) {
            assertThat(missingRequiredInfoProductCount).isEqualTo(1)
            assertThat(posProductOptionLinkedCount).isEqualTo(2)
            assertThat(posProductOptionUnlinkedCount).isEqualTo(0)
            assertThat(posProductLinkedCount).isEqualTo(2)
            assertThat(posProductAvailableCount).isEqualTo(3)
        }

        val shopifyProduct4 = shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 4, tags = "tag1"),
            enrich = true,
        )
        clock.advance(1, TimeUnit.HOURS)
        shopifyIntegrationTester.runPullTasks()

        with(getCountSummary(brandsPosTester)) {
            assertThat(missingRequiredInfoProductCount).isEqualTo(1)
            assertThat(posProductOptionLinkedCount).isEqualTo(2)
            assertThat(posProductOptionUnlinkedCount).isEqualTo(1)
            assertThat(posProductLinkedCount).isEqualTo(2)
            assertThat(posProductAvailableCount).isEqualTo(4)
        }

        brandsPosTester.createBrandCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_IDS,
                productCreationLifecycleState = PUBLISHED,
                productIds = listOf(shopifyProduct4.id.toString()),
            ),
        )
        with(getCountSummary(brandsPosTester)) {
            assertThat(missingRequiredInfoProductCount).isEqualTo(1)
            assertThat(posProductOptionLinkedCount).isEqualTo(3)
            assertThat(posProductOptionUnlinkedCount).isEqualTo(0)
            assertThat(posProductLinkedCount).isEqualTo(3)
            assertThat(posProductAvailableCount).isEqualTo(4)
        }
    }

    @Test
    fun `products only published on Faire is not included in summary`() {
        // Valid pos product 1
        shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 1, tags = "tag1"),
            enrich = true,
        )
        // Valid pos product 2
        shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 2, tags = "tag1"),
            enrich = true,
        )
        createPublishedFaireProduct(name = "Jalebi Fafda - 42")

        shopifyIntegrationTester.runPullTasks()
        faireBrandProductPullerJobHandler.handle(FaireBrandProductPullerJob(brandsPosTester.brandToken))

        with(getCountSummary(brandsPosTester)) {
            assertThat(missingRequiredInfoProductCount).isEqualTo(0)
            assertThat(posProductOptionLinkedCount).isEqualTo(0)
            assertThat(posProductOptionUnlinkedCount).isEqualTo(2)
            assertThat(posProductLinkedCount).isEqualTo(0)
            assertThat(posProductAvailableCount).isEqualTo(2)
        }

        brandsPosTester.createBrandCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productCreationLifecycleState = PUBLISHED,
                productTags = listOf("tag1"),
            ),
        )

        with(getCountSummary(brandsPosTester)) {
            assertThat(missingRequiredInfoProductCount).isEqualTo(0)
            assertThat(posProductOptionLinkedCount).isEqualTo(2)
            assertThat(posProductOptionUnlinkedCount).isEqualTo(0)
            assertThat(posProductLinkedCount).isEqualTo(2)
            assertThat(posProductAvailableCount).isEqualTo(2)
        }
    }

    @Test
    fun `products published by other shopify store are not reflected in count summary`() {
        val brandsPosTester2 = shopifySalesChannelBrandLinkTesterBuilder.get()
            .shopifyStoreId("fake-shopify-store-22")
            .buildBrandTester()

        val shopifyClient2 = brandsPosTester2.getShopifyClient()

        brandsPosTester.inBrandLinkScope {
            // Valid product 1
            shopifyClient.addProduct(
                TestShopifyProducts.buildShopifyProductWithConditions(id = 1, tags = "tag1"),
                enrich = true,
            )
            // Valid product 2
            shopifyClient.addProduct(
                TestShopifyProducts.buildShopifyProductWithConditions(id = 2, tags = "tag1"),
                enrich = true,
            )
            // Invalid product
            shopifyClient.addProduct(
                TestShopifyProducts.buildShopifyProductWithConditions(id = 3, tags = "tag1", productImageMissing = true),
                enrich = true,
            )
            shopifyIntegrationTester.runPullTasks()
        }

        // Valid product 3 published by another Shopify store
        clock.advance(1, TimeUnit.HOURS)
        brandsPosTester2.inBrandLinkScope {
            shopifyClient2.addProduct(
                TestShopifyProducts.buildShopifyProductWithConditions(id = 4, tags = "tag1"),
                enrich = true,
            )
            shopifyIntegrationTester.runPullTasks()
        }

        with(getCountSummary(brandsPosTester)) {
            assertThat(missingRequiredInfoProductCount).isEqualTo(1)
            assertThat(posProductOptionLinkedCount).isEqualTo(0)
            assertThat(posProductOptionUnlinkedCount).isEqualTo(2)
            assertThat(posProductLinkedCount).isEqualTo(0)
            assertThat(posProductAvailableCount).isEqualTo(3)
        }
        with(getCountSummary(brandsPosTester2)) {
            assertThat(missingRequiredInfoProductCount).isEqualTo(0)
            assertThat(posProductOptionLinkedCount).isEqualTo(0)
            assertThat(posProductOptionUnlinkedCount).isEqualTo(1)
            assertThat(posProductLinkedCount).isEqualTo(0)
            assertThat(posProductAvailableCount).isEqualTo(1)
        }
    }

    @Test
    fun `returns a pos product count summary in multiple scenarios (fix invalid product, import, manual match, and delete`() {
        // Create one product at Faire
        val existingFaireProduct = createPublishedFaireProduct()
        faireBrandProductPullerJobHandler.handle(FaireBrandProductPullerJob(brandsPosTester.brandToken))

        with(getCountSummary(brandsPosTester)) {
            assertThat(missingRequiredInfoProductCount).isEqualTo(0)
            assertThat(posProductOptionLinkedCount).isEqualTo(0)
            assertThat(posProductOptionUnlinkedCount).isEqualTo(0)
            assertThat(posProductLinkedCount).isEqualTo(0)
            assertThat(posProductAvailableCount).isEqualTo(0)
        }

        // Create products on Shopify
        clock.advance(1, TimeUnit.HOURS)
        val shopifyProductId0 = shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = 0, numberOfVariants = 1, tags = "tag1"),
        )
        shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 1, numberOfVariants = 2, tags = "tag2"))
        val invalidProduct = shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = 2, numberOfVariants = 4, tags = "tag3").copy(images = listOf()),
        )
        shopifyIntegrationTester.runPullTasks()

        with(getCountSummary(brandsPosTester)) {
            assertThat(missingRequiredInfoProductCount).isEqualTo(1)
            assertThat(posProductOptionLinkedCount).isEqualTo(0)
            assertThat(posProductOptionUnlinkedCount).isEqualTo(3)
            assertThat(posProductLinkedCount).isEqualTo(0)
            assertThat(posProductAvailableCount).isEqualTo(3)
        }

        // Fix invalid product
        clock.advance(1, TimeUnit.HOURS)
        shopifyClient.updateProduct(invalidProduct.copy(images = TestShopifyProducts.buildShopifyImages(invalidProduct.id!!)))
        shopifyIntegrationTester.runPullTasks()

        with(getCountSummary(brandsPosTester)) {
            assertThat(missingRequiredInfoProductCount).isEqualTo(0)
            assertThat(posProductOptionLinkedCount).isEqualTo(0)
            assertThat(posProductOptionUnlinkedCount).isEqualTo(7)
            assertThat(posProductLinkedCount).isEqualTo(0)
            assertThat(posProductAvailableCount).isEqualTo(3)
        }

        // Import on Faire
        clock.advance(1, TimeUnit.HOURS)
        brandsPosTester.createBrandCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productCreationLifecycleState = PUBLISHED,
                productTags = listOf("tag1"),
            ),
        )

        with(getCountSummary(brandsPosTester)) {
            assertThat(missingRequiredInfoProductCount).isEqualTo(0)
            assertThat(posProductOptionLinkedCount).isEqualTo(1)
            assertThat(posProductOptionUnlinkedCount).isEqualTo(6)
            assertThat(posProductLinkedCount).isEqualTo(1)
            assertThat(posProductAvailableCount).isEqualTo(3)
        }

        clock.advance(1, TimeUnit.HOURS)
        brandsPosTester.createBrandCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productCreationLifecycleState = PUBLISHED,
                productTags = listOf("tag3"),
            ),
        )

        with(getCountSummary(brandsPosTester)) {
            assertThat(missingRequiredInfoProductCount).isEqualTo(0)
            assertThat(posProductOptionLinkedCount).isEqualTo(5)
            assertThat(posProductOptionUnlinkedCount).isEqualTo(2)
            assertThat(posProductLinkedCount).isEqualTo(2)
            assertThat(posProductAvailableCount).isEqualTo(3)
        }

        // Delete from Faire
        clock.advance(1, TimeUnit.HOURS)
        val faireProducts = brandFaireInternalClient.getAllProductsInState(Product.LifecycleState.PUBLISHED, brandsPosTester.brandToken)
        val faireProductMatchedWithShopifyProductId0 = faireProducts.single { it.name == shopifyProductId0.title }
        serviceEventFixture.deleteProduct(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProductMatchedWithShopifyProductId0.token!!.toToken<PRODUCT>(),
        )
        faireBrandProductPullerJobHandler.handle(FaireBrandProductPullerJob(brandsPosTester.brandToken))

        with(getCountSummary(brandsPosTester)) {
            assertThat(missingRequiredInfoProductCount).isEqualTo(0)
            assertThat(posProductOptionLinkedCount).isEqualTo(4)
            assertThat(posProductOptionUnlinkedCount).isEqualTo(3)
            assertThat(posProductLinkedCount).isEqualTo(1)
            assertThat(posProductAvailableCount).isEqualTo(3)
        }

        // Manual match existing Faire product with Shopify Product
        clock.advance(1, TimeUnit.HOURS)
        brandsPosTester.matchSingle(
            productOptionToken = existingFaireProduct.options.single().token!!.toToken(),
            externalOptionId = shopifyProductId0.variants.single().id.toString(),
            matchStatus = BrandMatchRequest.BrandMatch.ManualMatchStatus.MATCHED,

            releaseConflictingMatches = true,
        )

        with(getCountSummary(brandsPosTester)) {
            assertThat(missingRequiredInfoProductCount).isEqualTo(0)
            assertThat(posProductOptionLinkedCount).isEqualTo(5)
            assertThat(posProductOptionUnlinkedCount).isEqualTo(2)
            assertThat(posProductLinkedCount).isEqualTo(2)
        }

        // Delete a Shopify product
        productsGraphQLClient.deleteProduct(brandsPosTester.posMerchantId, productId = 2)
        shopifyIntegrationTester.runPullTasks()
        with(getCountSummary(brandsPosTester)) {
            assertThat(missingRequiredInfoProductCount).isEqualTo(0)
            assertThat(posProductOptionLinkedCount).isEqualTo(1)
            assertThat(posProductOptionUnlinkedCount).isEqualTo(2)
            assertThat(posProductLinkedCount).isEqualTo(1)
        }
    }

    @Test
    fun `Do not count twice if the same Shopify Product option is linked to two different Faire product option`() {
        val faireProduct1 = createPublishedFaireProduct(name = "Faire Product 1")
        val faireProduct2 = createPublishedFaireProduct(name = "Faire Product 2")
        faireBrandProductPullerJobHandler.handle(FaireBrandProductPullerJob(brandsPosTester.brandToken))

        val shopifyProduct = shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 1, numberOfVariants = 1))
        shopifyIntegrationTester.runPullTasks()

        brandsPosTester.matchSingle(
            productOptionToken = faireProduct1.options.single().token!!.toToken(),
            externalOptionId = shopifyProduct.variants.single().id.toString(),
            matchStatus = BrandMatchRequest.BrandMatch.ManualMatchStatus.MATCHED,

            releaseConflictingMatches = true,
        )
        with(getCountSummary(brandsPosTester)) {
            assertThat(missingRequiredInfoProductCount).isEqualTo(0)
            assertThat(posProductOptionLinkedCount).isEqualTo(1)
            assertThat(posProductOptionUnlinkedCount).isEqualTo(0)
            assertThat(posProductLinkedCount).isEqualTo(1)
            assertThat(posProductAvailableCount).isEqualTo(1)
        }

        brandsPosTester.matchSingle(
            productOptionToken = faireProduct2.options.single().token!!.toToken(),
            externalOptionId = shopifyProduct.variants.single().id.toString(),
            matchStatus = BrandMatchRequest.BrandMatch.ManualMatchStatus.MATCHED,

            releaseConflictingMatches = true,
        )
        with(getCountSummary(brandsPosTester)) {
            assertThat(missingRequiredInfoProductCount).isEqualTo(0)
            assertThat(posProductOptionLinkedCount).isEqualTo(1)
            assertThat(posProductOptionUnlinkedCount).isEqualTo(0)
            assertThat(posProductLinkedCount).isEqualTo(1)
            assertThat(posProductAvailableCount).isEqualTo(1)
        }
    }

    @Test
    fun `posProductOptionUnlinkedCount only counts valid products even if an invalid product is manually matched`() {
        val faireProduct = createPublishedFaireProduct(name = "Faire Product")
        faireBrandProductPullerJobHandler.handle(FaireBrandProductPullerJob(brandsPosTester.brandToken))

        shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 1, numberOfVariants = 1))
        val invalidProduct = TestShopifyProducts.buildValidShopifyProduct(productId = 2, numberOfVariants = 1)
            .copy(images = listOf())
        shopifyClient.addProduct(invalidProduct)
        shopifyIntegrationTester.runPullTasks()

        with(getCountSummary(brandsPosTester)) {
            assertThat(missingRequiredInfoProductCount).isEqualTo(1)
            assertThat(posProductOptionLinkedCount).isEqualTo(0)
            assertThat(posProductOptionUnlinkedCount).isEqualTo(1) // The valid shopify product is not linked
            assertThat(posProductLinkedCount).isEqualTo(0)
            assertThat(posProductAvailableCount).isEqualTo(2)
        }

        brandsPosTester.matchSingle(
            productOptionToken = faireProduct.options.single().token!!.toToken(),
            externalOptionId = invalidProduct.variants.single().id.toString(),
            matchStatus = BrandMatchRequest.BrandMatch.ManualMatchStatus.MATCHED,

            releaseConflictingMatches = true,
        )
        with(getCountSummary(brandsPosTester)) {
            assertThat(missingRequiredInfoProductCount).isEqualTo(1) // The invalid is still missing information
            assertThat(posProductOptionLinkedCount).isEqualTo(1) // The invalid is linked
            assertThat(posProductOptionUnlinkedCount).isEqualTo(1) // The valid shopify product is not linked
            assertThat(posProductLinkedCount).isEqualTo(1) // The invalid is linked
            assertThat(posProductAvailableCount).isEqualTo(2)
        }
    }

    @Test
    fun `do not consider draft and archived products as missing required info product`() {
        // Create products on Shopify
        val invalidProduct = TestShopifyProducts.buildValidShopifyProduct(productId = 2)
            .copy(images = listOf())
        shopifyClient.addProduct(invalidProduct)
        shopifyIntegrationTester.runPullTasks()

        with(getCountSummary(brandsPosTester)) {
            assertThat(missingRequiredInfoProductCount).isEqualTo(1)
            assertThat(posProductOptionLinkedCount).isEqualTo(0)
            assertThat(posProductOptionUnlinkedCount).isEqualTo(0)
            assertThat(posProductLinkedCount).isEqualTo(0)
        }

        // Change to draft
        clock.advance(1, TimeUnit.HOURS)
        transactor.callPrimary { session ->
            val dbPosProduct = PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = invalidProduct.id!!.toString(),
            )
            dbPosProduct.status = "draft"
            session.save(dbPosProduct)
        }

        with(getCountSummary(brandsPosTester)) {
            assertThat(missingRequiredInfoProductCount).isEqualTo(0)
            assertThat(posProductOptionLinkedCount).isEqualTo(0)
            assertThat(posProductOptionUnlinkedCount).isEqualTo(0)
            assertThat(posProductLinkedCount).isEqualTo(0)
        }

        // Import on Faire
        clock.advance(1, TimeUnit.HOURS)
        transactor.callPrimary { session ->
            val dbPosProduct = PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = invalidProduct.id!!.toString(),
            )
            dbPosProduct.status = "archived"
            session.save(dbPosProduct)
        }

        with(getCountSummary(brandsPosTester)) {
            assertThat(missingRequiredInfoProductCount).isEqualTo(0)
            assertThat(posProductOptionLinkedCount).isEqualTo(0)
            assertThat(posProductOptionUnlinkedCount).isEqualTo(0)
            assertThat(posProductLinkedCount).isEqualTo(0)
        }
    }

    @Test
    fun `consider products with more than three variants as missing required info`() {
        val shopifyProduct = TestShopifyProducts.buildShopifyProductWithNumOptions( // invalid product
            productId = 1,
            numberOfOptions = MAX_SUPPORTED_PRODUCT_VARIANTS + 1,
        )
        shopifyClient.addProduct(shopifyProduct)

        shopifyIntegrationTester.runPullTasks()

        transactor.callReplicaReadOnly { session ->
            val dbPosProduct = PosProductQueries.singleByExternalId(
                session,
                brandsPosTester.posLinkId!!,
                shopifyProduct.id.toString(),
            )
            val dbValidationResult = ShopifyPosProductValidationResultsQueries.findByPosProductId(session, dbPosProduct.id)!!
            assertThat(dbValidationResult.productHasMoreThanThreeVariants).isTrue()
        }

        with(getCountSummary(brandsPosTester)) {
            assertThat(missingRequiredInfoProductCount).isEqualTo(1)
            assertThat(posProductOptionLinkedCount).isEqualTo(0)
            assertThat(posProductOptionUnlinkedCount).isEqualTo(0)
            assertThat(posProductLinkedCount).isEqualTo(0)
            assertThat(posProductAvailableCount).isEqualTo(1)
        }
    }

    @Test
    fun `consider products with more than max supported options as missing required info`() {
        val maxSupportedVariants = 10L

        settingsMutator.writeSingleValue(
            SHOPIFY_GRAPHQL_BRAND_GET_PRODUCT_MAX_SUPPORTED_VARIANTS,
            maxSupportedVariants.toInt(),
        )

        val product = shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(
                productId = 1,
                numberOfVariants = maxSupportedVariants + 1,
            ),
        )

        brandsPosTester.runShopifyProductPullTasks()

        transactor.callReplicaReadOnly { session ->
            val dbPosProduct = PosProductQueries.singleByExternalId(session, brandsPosTester.posLinkId!!, product.id.toString())
            val dbValidationResult = ShopifyPosProductValidationResultsQueries.findByPosProductId(session, dbPosProduct.id)!!
            assertThat(dbValidationResult.productHasMoreThanMaxSupportedOptions).isTrue()
        }

        with(getCountSummary(brandsPosTester)) {
            assertThat(missingRequiredInfoProductCount).isEqualTo(1)
            assertThat(posProductOptionLinkedCount).isEqualTo(0)
            assertThat(posProductOptionUnlinkedCount).isEqualTo(0)
            assertThat(posProductLinkedCount).isEqualTo(0)
            assertThat(posProductAvailableCount).isEqualTo(1)
        }
    }

    // This scenario happens more frequently with product auto-sync enabled because we import invalid products as
    // drafts to Faire.
    @Test
    fun `when a product is linked but has validation errors, it does not count twice on the total count`() {
        val shopifyProduct = shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 1))
        brandsPosTester.runShopifyProductPullTasks()

        val faireProduct = createPublishedFaireProduct(name = "Faire Product 1")
        brandsPosTester.runFaireBrandPullTasks()

        brandsPosTester.matchSingle(
            productOptionToken = faireProduct.options.single().token!!.toToken(),
            externalOptionId = shopifyProduct.variants.single().id.toString(),
            matchStatus = BrandMatchRequest.BrandMatch.ManualMatchStatus.MATCHED,

            releaseConflictingMatches = true,
        )

        assertThat(getCountSummary(brandsPosTester).posProductAvailableCount).isEqualTo(1)

        shopifyClient.updateProduct(shopifyProduct.copy(images = listOf()))
        brandsPosTester.runShopifyProductPullTasks()

        assertThat(getCountSummary(brandsPosTester).posProductAvailableCount).isEqualTo(1)
    }

    private fun getCountSummary(tester: BrandsPosTester): GetPosProductCountSummaryResponse {
        return linkScoping.inFaireBrandScope(tester.brandToken, false) {
            brandPosProductService.getCountSummary()
        }
    }

    private fun createPublishedFaireProduct(name: String? = null): Product {
        val builder = productBuilderProvider.get()
        if (name != null) {
            builder.setName(name)
        }
        return builder
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .setUnitMultiplier(1L)
            .setImages(listOf())
            .addProductOption(
                productVariants = listOf(),
                brandCode = "ABC-123 ${SecureRandomString.random(6)}",
            ) { lifecycleState = Product.LifecycleState.PUBLISHED }
            .build(brandsPosTester.brandToken)
    }
}
