package com.faire.shop_integration.faire.brand.catalog
import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.email.EmailTemplate
import com.faire.email.client.FakeInternalOutgoingEmailServiceApi
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.PUBLISHED
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.ALL_PRODUCTS
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_TAGS
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_VARIANT_IDS
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeProductsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.MerchantScopedShopifyClientFactory
import com.faire.test.shop_integration.clients.shopify.TestShopifyProductFactory
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.gson.Gson
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class BrandCatalogImportFilteringTest {

    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var productsGraphQLClient: FakeProductsGraphQLClient

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var internalOutgoingEmailServiceApi: FakeInternalOutgoingEmailServiceApi

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var merchantScopedShopifyClientFactory: MerchantScopedShopifyClientFactory

    private lateinit var brandsPosTester: BrandsPosTester

    private lateinit var brandLinkId: Id<DbBrandLink>

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        brandFaireInternalClient.addExistenceOfTaxonomyTypeToMap("tt_existing")
        brandLinkId = brandsPosTester.getBrandLinkId()

        // disable product creation and status sync because once the new feature is released brands won't be able to
        // trigger catalog imports manually.
        settingsMutator.writeSingleValue(
            ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )
    }

    private fun createBrandCatalogImport(
        brandCatalogImport: BrandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
            productSelectionType = PRODUCT_TAGS,
            productCreationLifecycleState = DRAFT,
            productTags = listOf("haha", "hihi"),
        ),
    ): Token<FAIRE_SYNC_CATALOG_IMPORT> {
        return brandsPosTester.createBrandCatalogImport(brandCatalogImport).token!!.toToken()
    }

    @Test
    fun `save the right duplicated count when importing by all products`() {
        val shopifyProduct1 = shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = 1, numberOfVariants = 3),
            enrich = false,
        )
        shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = 2, numberOfVariants = 2),
            enrich = false,
        )
        shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 3, productImageMissing = true),
            enrich = false,
        )

        brandsPosTester.runShopifyProductPullTasks()
        // Delete the first variant from Product 1
        shopifyClient.updateProduct(
            shopifyProduct1.copy(
                variants = shopifyProduct1.variants.drop(1),
            ),
            enrich = false,
        )

        brandsPosTester.createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = DRAFT,
            ),
        ).token!!.toToken<FAIRE_SYNC_CATALOG_IMPORT>()

        val duplicatedImportToken = brandsPosTester.createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = DRAFT,
            ),
        ).token!!.toToken<FAIRE_SYNC_CATALOG_IMPORT>()

        transactor.callReplicaReadOnly { session ->
            val dbBrandCatalogImport = BrandCatalogImportQueries.findByToken(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                token = duplicatedImportToken,
            )

            with(dbBrandCatalogImport) {
                assertThat(state).isEqualTo(BrandCatalogImportState.SUCCEEDED)
                assertThat(failure).isNull()
                assertThat(this).hasProductCounts(
                    total = 3,
                    validated = 2,
                    deduplicated = 0,
                    duplicated = 2,
                    duplicatedVariants = 4,
                    imported = 0,
                    importedVariants = 0,
                    failed = 0,
                    failedVariants = 0,
                )
            }
        }
    }

    @Test
    fun `save the right duplicated count when importing by product variant Ids`() {
        val shopifyProduct1 = shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = 1, numberOfVariants = 3),
            enrich = false,
        )
        val shopifyProduct2 = shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = 2, numberOfVariants = 2),
            enrich = false,
        )
        val invalidShopifyProduct = shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 3, productImageMissing = true),
            enrich = false,
        )

        brandsPosTester.createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_VARIANT_IDS,
                productCreationLifecycleState = DRAFT,
                productVariantIds = listOf(
                    shopifyProduct1.variants.first().id.toString(),
                    shopifyProduct2.variants.first().id.toString(),
                    shopifyProduct2.variants.last().id.toString(),
                    invalidShopifyProduct.variants.single().id.toString(),
                ),
            ),
        ).token!!.toToken<FAIRE_SYNC_CATALOG_IMPORT>()

        val duplicatedImportToken = brandsPosTester.createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_VARIANT_IDS,
                productCreationLifecycleState = DRAFT,
                productVariantIds = listOf(
                    shopifyProduct1.variants[1].id.toString(),
                    shopifyProduct1.variants[2].id.toString(),
                    shopifyProduct2.variants.first().id.toString(),
                    shopifyProduct2.variants.last().id.toString(),
                    invalidShopifyProduct.id.toString(),
                ),
            ),
        ).token!!.toToken<FAIRE_SYNC_CATALOG_IMPORT>()

        transactor.callReplicaReadOnly { session ->
            val dbBrandCatalogImport = BrandCatalogImportQueries.findByToken(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                token = duplicatedImportToken,
            )

            with(dbBrandCatalogImport) {
                assertThat(state).isEqualTo(BrandCatalogImportState.SUCCEEDED)
                assertThat(failure).isNull()
                assertThat(this).hasProductCounts(
                    total = 3,
                    validated = 2,
                    deduplicated = 0,
                    duplicated = 2,
                    duplicatedVariants = 4,
                    imported = 0,
                    importedVariants = 0,
                    failed = 0,
                    failedVariants = 0,
                )
            }
        }
    }

    @Test
    fun `successfully filter out deleted product and options when importing by product variant Ids`() {
        val shopifyProduct1 = shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = 1, numberOfVariants = 2),
            enrich = false,
        )
        val shopifyProduct2 = shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = 2, numberOfVariants = 2),
            enrich = false,
        )

        brandsPosTester.runShopifyProductPullTasks()
        // Delete the first variant from Product 1
        shopifyClient.updateProduct(
            shopifyProduct1.copy(
                variants = shopifyProduct1.variants.drop(1),
            ),
            enrich = false,
        )
        productsGraphQLClient.deleteProduct(brandsPosTester.posMerchantId, shopifyProduct2.id!!)

        val importToken = brandsPosTester.createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_VARIANT_IDS,
                productCreationLifecycleState = DRAFT,
                productVariantIds = listOf(
                    shopifyProduct1.variants.first().id.toString(),
                    shopifyProduct1.variants.last().id.toString(),
                    shopifyProduct2.variants.first().id.toString(),
                ),
            ),
        ).token!!.toToken<FAIRE_SYNC_CATALOG_IMPORT>()

        transactor.callReplicaReadOnly { session ->
            val dbBrandCatalogImport = BrandCatalogImportQueries.findByToken(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                token = importToken,
            )

            with(dbBrandCatalogImport) {
                assertThat(state).isEqualTo(BrandCatalogImportState.SUCCEEDED)
                assertThat(failure).isNull()
                assertThat(this).hasProductCounts(
                    total = 1, // only product 2, since 1 is deleted
                    validated = 1,
                    deduplicated = 1,
                    duplicated = 0,
                    duplicatedVariants = 0,
                    imported = 1,
                    importedVariants = 1,
                    failed = 0,
                    failedVariants = 0,
                )
            }
        }

        val createdProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(createdProducts).hasSize(1)
        val faireProduct = createdProducts.single()
        assertThat(faireProduct.name).isEqualTo(shopifyProduct1.title)
        assertThat(faireProduct.options).hasSize(1)
        assertThat(faireProduct.options.single().sku).isEqualTo(shopifyProduct1.variants.last().sku)
    }

    @Test
    fun `process multiple catalog imports in a sequence for a brand`() {
        val shopifyProduct1 = shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 1, tags = "tag1"))
        createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productCreationLifecycleState = DRAFT,
                productTags = listOf("tag1"),
            ),
        )
        val createdProductsAfterFirstImport = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(createdProductsAfterFirstImport.map { it.name }).containsExactlyInAnyOrder(shopifyProduct1.title)

        clock.advance(1, TimeUnit.HOURS)
        val shopifyProduct2 = shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(2, tags = "tag1"))
        createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productCreationLifecycleState = DRAFT,
                productTags = listOf("tag1"),
            ),
        )
        val createdProductsAfterSecondImport = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(createdProductsAfterSecondImport.map { it.name }).containsExactlyInAnyOrder(
            shopifyProduct1.title,
            shopifyProduct2.title,
        )

        clock.advance(1, TimeUnit.HOURS)
        val shopifyProduct3 = shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(3, tags = "tag1"))
        createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productCreationLifecycleState = DRAFT,
                productTags = listOf("tag1"),
            ),
        )
        val createdProductsAfterThirdImport = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(createdProductsAfterThirdImport.map { it.name }).containsExactlyInAnyOrder(
            shopifyProduct1.title,
            shopifyProduct2.title,
            shopifyProduct3.title,
        )
    }

    @Test
    fun `import products from same Shopify account to different brand accounts`() {
        val shopifyClient = merchantScopedShopifyClientFactory.create("sales-channel")
        val shopifySalesChannelBrandTester1 = shopifySalesChannelBrandLinkTesterBuilder.get()
            .shopifyStoreId("sales-channel")
            .buildBrandTester()

        shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 1, tags = "tag1"),
            enrich = false,
        )
        shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 2, tags = "tag1"),
            enrich = false,
        )

        val importToken1 = shopifySalesChannelBrandTester1.createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productCreationLifecycleState = PUBLISHED,
                productTags = listOf("tag1"),
            ),
        ).token!!.toToken<FAIRE_SYNC_CATALOG_IMPORT>()

        transactor.callPrimaryReadOnly { session ->
            val dbImport = BrandCatalogImportQueries.findByToken(
                session = session,
                brandLinkId = shopifySalesChannelBrandTester1.getBrandLinkId(),
                token = importToken1,
            )
            with(dbImport) {
                assertThat(state).isEqualTo(BrandCatalogImportState.SUCCEEDED)
                assertThat(failure).isNull()
                assertThat(this).hasProductCounts(
                    total = 2,
                    validated = 2,
                    deduplicated = 2,
                    duplicated = 0,
                    duplicatedVariants = 0,
                    imported = 2,
                    importedVariants = 2,
                    failed = 0,
                    failedVariants = 0,
                )
            }
        }

        // disconnect brand1 and connect to brand2
        shopifySalesChannelBrandTester1.unlinkShopifySalesChannel()
        val shopifySalesChannelBrandTester2 = shopifySalesChannelBrandLinkTesterBuilder.get()
            .shopifyStoreId("sales-channel")
            .buildBrandTester()
        val importToken2 = shopifySalesChannelBrandTester2.createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productCreationLifecycleState = PUBLISHED,
                productTags = listOf("tag1"),
            ),
        ).token!!.toToken<FAIRE_SYNC_CATALOG_IMPORT>()

        transactor.callPrimaryReadOnly { session ->
            val dbImport = BrandCatalogImportQueries.findByToken(
                session = session,
                brandLinkId = shopifySalesChannelBrandTester2.getBrandLinkId(),
                token = importToken2,
            )
            with(dbImport) {
                assertThat(state).isEqualTo(BrandCatalogImportState.SUCCEEDED)
                assertThat(failure).isNull()
                assertThat(this).hasProductCounts(
                    total = 2,
                    validated = 2,
                    deduplicated = 2,
                    duplicated = 0,
                    duplicatedVariants = 0,
                    imported = 2,
                    importedVariants = 2,
                    failed = 0,
                    failedVariants = 0,
                )
            }
        }
        assertThat(shopifySalesChannelBrandTester1.brandToken).isNotEqualTo(shopifySalesChannelBrandTester2.brandToken)
        assertThat(importToken1).isNotEqualTo(importToken2)
    }

    @Test
    fun `email sent during failed import when tags are not specified`() {
        productsGraphQLClient.failOnGetProductsPage = 1
        val importToken = createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = DRAFT,
                productTags = listOf(),
            ),
        )
        productsGraphQLClient.failOnGetProductsPage = null

        val userToken = transactor.callReplicaReadOnly { session ->
            // Should populate correct states and product counts
            with(BrandCatalogImportQueries.findByToken(session, brandLinkId, importToken)) {
                assertThat(state).isEqualTo(BrandCatalogImportState.FAILED)
                assertThat(this).hasZeroProductCounts()
            }

            BrandCatalogImportQueries.findByToken(session, brandLinkId, importToken).user_token
        }

        val email = internalOutgoingEmailServiceApi.outgoingEmails.single()
        with(email) {
            assertThat(template).isEqualTo(EmailTemplate.BRAND_CATALOG_IMPORT_FAILURE_NOTIFICATION.name)
            assertThat(toUserToken).isEqualTo(userToken.id)
        }

        val errorMessages = TestErrorAppender.takeEntries()
        assertThat(errorMessages).hasSize(2)
        assertThat(errorMessages.map { it.message }).allMatch { it.contains("SERVICE_UNAVAILABLE_ERROR") }
    }

    @Test
    fun `graphql import image sequencing`() {
        val shopifyProductToCreate = TestShopifyProducts.buildValidShopifyProduct(productId = 1).copy(
            images = listOf(
                TestShopifyProductFactory.generateIndexedImage(1L),
                TestShopifyProductFactory.generateIndexedImage(2L),
                TestShopifyProductFactory.generateIndexedImage(3L),
            ),
        )
        shopifyClient.addProduct(shopifyProductToCreate)
        shopifyIntegrationTester.runPullTasks()
        val brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
            productSelectionType = ALL_PRODUCTS,
            productCreationLifecycleState = DRAFT,
        )
        brandsPosTester.createBrandCatalogImport(brandCatalogImport)

        val createdProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        assertThat(createdProduct.images)
            .extracting<Long> { it.sequence }
            .containsExactly(1L, 2L, 3L)
    }
}
