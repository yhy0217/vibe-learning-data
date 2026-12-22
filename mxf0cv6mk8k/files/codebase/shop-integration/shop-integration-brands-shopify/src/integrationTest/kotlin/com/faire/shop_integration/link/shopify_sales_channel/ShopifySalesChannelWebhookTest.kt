package com.faire.shop_integration.link.shopify_sales_channel

import com.faire.catalogs.client.events.DiscontinueProductOptionsEvent
import com.faire.catalogs.products.deleteProduct
import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.proto.data.PosIntegrationSource
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.shopify.ShopifyImage
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductListing
import com.faire.proto.shopify.ShopifyProductListingWebhookBody
import com.faire.proto.shopify.ShopifyProductOption
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.proto.shopify.ShopifyProductVariant.PresentmentPrice
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.PUBLISHED
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_TAGS
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus.DELETED_FROM_FAIRE
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus.MATCHED
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.authentication.ExternalServices
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.catalog.BrandCatalogImportService
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatchTable
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.LinkingData
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOptionPriceTable
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOptionTable
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.common.persistence.ShopifySalesChannelPosLinkQueries
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGid
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerConfig
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerJob
import com.faire.shop_integration.syncpos.shopify.webhook.ShopifyWebhookProductListingAddOrUpdateJob
import com.faire.shop_integration.syncpos.shopify.webhook.ShopifyWebhookProductListingAddOrUpdateJobHandler
import com.faire.shop_integration.util.toShopifyApiTimeString
import com.faire.syncjobs.timestamp_iterator.TimestampIteratorQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeProductsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.clients.shopify.TestShopifyProductFactory
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import com.graphql.client.shopify.generated.PublishProduct
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class ShopifySalesChannelWebhookTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var dbPosLinkFactory: DbPosLink.Factory

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var productsGraphQLClient: FakeProductsGraphQLClient

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandCatalogImportService: BrandCatalogImportService

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var productListingAddOrUpdateHandler: ShopifyWebhookProductListingAddOrUpdateJobHandler

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var merchantId: String

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()

        merchantId = transactor.callPrimaryReadOnly { session ->
            PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!).merchantId!!
        }

        shopifyWebhookService.toggleWebhooks(enable = true)
    }

    @Test
    fun `should unpublish Faire product on product_listings remove webhook when deleted on Shopify`() {
        testProductListingsRemoveWebhookWithEndState(Product.LifecycleState.UNPUBLISHED)
    }

    @Test
    fun `should unpublish Faire product on product_listings remove webhook when unlisted on Shopify`() {
        testProductListingsRemoveWebhookWithEndState(Product.LifecycleState.UNPUBLISHED, false)
    }

    @Test
    fun `should not unpublish Faire product on product_listings remove webhook when deleted on Shopify if Faire product is already deleted`() {
        testProductListingsRemoveWebhookWithEndState(
            expectedLifecycleState = Product.LifecycleState.SOFT_DELETED,
            deleteProduct = true,
            isFaireProductDeletedBeforeShopifyWebhook = true,
        )
    }

    @Test
    fun `should not unpublish Faire product on product_listings remove webhook when unlisted on Shopify if Faire product is already deleted`() {
        testProductListingsRemoveWebhookWithEndState(
            expectedLifecycleState = Product.LifecycleState.SOFT_DELETED,
            deleteProduct = false,
            isFaireProductDeletedBeforeShopifyWebhook = true,
        )
    }

    /**
     * If a product was matched between Faire and Shopify and only the Faire product was deleted, when a new catalog
     * import job is triggered, a new Faire product will be created and a second match will be created for the same
     * Shopify product.
     */
    @Test
    fun `should unlist matched faire product when Shopify product is deleted`() {
        val shopifyProduct = TestShopifyProducts.buildShopifyProductWithConditions(id = 123, tags = "haha")
        shopifyClient.addProduct(shopifyProduct, enrich = false)
        shopifyWebhookService.flushWebhookQueue()

        val importToken = createBrandCatalogImport()
        brandsPosTester.inMiskScope {
            brandCatalogImportService.importInBrandLinkScope(importToken)
        }

        val brandTokenId = brandsPosTester.brandToken.id
        val faireProducts = brandFaireInternalClient.getAllProducts(brandTokenId)

        serviceEventFixture.deleteProduct(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProducts.single().token!!.toToken<PRODUCT>(),
        )

        val reimportToken = createBrandCatalogImport()
        brandsPosTester.inMiskScope {
            brandCatalogImportService.importInBrandLinkScope(reimportToken)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbProductOptionMatches = BrandProductOptionMatchQueries.findByBrandLinkId(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
            )
            assertThat(dbProductOptionMatches).hasSize(2)

            val posProductId = PosProductQueries.findActiveIdsToImportByPosLink(session, brandsPosTester.posLinkId!!).single()
            assertThat(dbProductOptionMatches.map { it.pos_product_option!!.product.id }).allMatch { it == posProductId }
            assertThat(dbProductOptionMatches.map { it.match_status }).containsExactlyInAnyOrder(DELETED_FROM_FAIRE, MATCHED)
        }

        productsGraphQLClient.deleteProduct(brandsPosTester.posMerchantId, shopifyProduct.id!!)
        shopifyWebhookService.flushWebhookQueue()

        // assert that job executed properly
        assertEntityCounts(
            nonDeletedDbPosProductCount = 0,
            nonDeletedDBPosProductOptionCount = 0,
            nonDeletedDbPosProductOptionPriceCount = 0,
            matchedDbBrandProductOptionMatchCount = 0,
        )
        with(brandFaireInternalClient.getAllProductsInState(Product.LifecycleState.UNPUBLISHED, brandsPosTester.brandToken)) {
            assertThat(this).hasSize(1)
            assertThat(single().name).isEqualTo(shopifyProduct.title)
        }
    }

    @Test
    fun `should unlist only the matched Faire option on product_listings remove webhook when a sibling option stays listed`() {
        val removedShopifyProduct = shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 123), enrich = false)
        val keptShopifyProduct = shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 456), enrich = false)
        shopifyWebhookService.flushWebhookQueueAndAdvanceClockAndRunDelayedJobs()

        val faireProduct = createPublishedFaireProductWithTwoOptions()
        val (unlistedOption, keptOption) = faireProduct.options
        brandsPosTester.matchSingle(
            productOptionToken = unlistedOption.token!!.toToken(),
            externalOptionId = removedShopifyProduct.variants.single().id!!.toString(),
        )
        brandsPosTester.matchSingle(
            productOptionToken = keptOption.token!!.toToken(),
            externalOptionId = keptShopifyProduct.variants.single().id!!.toString(),
        )
        assertEntityCounts(
            nonDeletedDbPosProductCount = 2,
            nonDeletedDBPosProductOptionCount = 2,
            nonDeletedDbPosProductOptionPriceCount = 2,
            matchedDbBrandProductOptionMatchCount = 2,
        )

        productsGraphQLClient.deleteProduct(brandsPosTester.posMerchantId, removedShopifyProduct.id!!)
        shopifyWebhookService.flushWebhookQueue()

        assertEntityCounts(
            nonDeletedDbPosProductCount = 1,
            nonDeletedDBPosProductOptionCount = 1,
            nonDeletedDbPosProductOptionPriceCount = 1,
            matchedDbBrandProductOptionMatchCount = 1,
        )
        assertFaireProductIsStillPublished(faireProduct)
        assertDiscontinuedProductOptions(faireProduct, unlistedOption)
    }

    @Test
    fun `should unpublish Faire product on product_listings remove webhook when all of its options are matched to the deleted Shopify product`() {
        val shopifyProduct = shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = 123, numberOfVariants = 2),
            enrich = false,
        )
        shopifyWebhookService.flushWebhookQueueAndAdvanceClockAndRunDelayedJobs()

        val faireProduct = createPublishedFaireProductWithTwoOptions()
        val (firstOption, secondOption) = faireProduct.options
        val (firstVariant, secondVariant) = shopifyProduct.variants
        brandsPosTester.matchSingle(
            productOptionToken = firstOption.token!!.toToken(),
            externalOptionId = firstVariant.id!!.toString(),
        )
        brandsPosTester.matchSingle(
            productOptionToken = secondOption.token!!.toToken(),
            externalOptionId = secondVariant.id!!.toString(),
        )
        assertEntityCounts(
            nonDeletedDbPosProductCount = 1,
            nonDeletedDBPosProductOptionCount = 2,
            nonDeletedDbPosProductOptionPriceCount = 2,
            matchedDbBrandProductOptionMatchCount = 2,
        )

        productsGraphQLClient.deleteProduct(brandsPosTester.posMerchantId, shopifyProduct.id!!)
        shopifyWebhookService.flushWebhookQueue()

        assertEntityCounts(
            nonDeletedDbPosProductCount = 0,
            nonDeletedDBPosProductOptionCount = 0,
            nonDeletedDbPosProductOptionPriceCount = 0,
            matchedDbBrandProductOptionMatchCount = 0,
        )
        with(brandFaireInternalClient.getAllProductsInState(Product.LifecycleState.UNPUBLISHED, brandsPosTester.brandToken)) {
            assertThat(this).hasSize(1)
            assertThat(single().token).isEqualTo(faireProduct.token)
        }
        assertThat(eventBus.takeEvents<DiscontinueProductOptionsEvent>()).isEmpty()
    }

    @Test
    fun `should unlist only the matched Faire option when a single Shopify variant is deleted`() {
        val shopifyProduct = shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 123, numberOfVariants = 2))
        shopifyWebhookService.flushWebhookQueueAndAdvanceClockAndRunDelayedJobs()

        val faireProduct = createPublishedFaireProductWithTwoOptions()
        val (unlistedOption, keptOption) = faireProduct.options
        val (deletedVariant, keptVariant) = shopifyProduct.variants
        brandsPosTester.matchSingle(
            productOptionToken = unlistedOption.token!!.toToken(),
            externalOptionId = deletedVariant.id!!.toString(),
        )
        brandsPosTester.matchSingle(
            productOptionToken = keptOption.token!!.toToken(),
            externalOptionId = keptVariant.id!!.toString(),
        )
        assertEntityCounts(
            nonDeletedDbPosProductCount = 1,
            nonDeletedDBPosProductOptionCount = 2,
            nonDeletedDbPosProductOptionPriceCount = 2,
            matchedDbBrandProductOptionMatchCount = 2,
        )

        clock.advance(1, TimeUnit.DAYS)
        shopifyClient.deleteProductVariants(shopifyProduct, setOf(deletedVariant.id!!))
        shopifyWebhookService.flushWebhookQueueAndAdvanceClockAndRunDelayedJobs()

        assertEntityCounts(
            nonDeletedDbPosProductCount = 1,
            nonDeletedDBPosProductOptionCount = 1,
            nonDeletedDbPosProductOptionPriceCount = 1,
            matchedDbBrandProductOptionMatchCount = 1,
        )
        assertFaireProductIsStillPublished(faireProduct)
        assertDiscontinuedProductOptions(faireProduct, unlistedOption)
    }

    private fun createPublishedFaireProductWithTwoOptions(): Product {
        val builder = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .setUnitMultiplier(1L)
            .setImages(listOf())
        for (style in listOf("A", "B")) {
            builder.addProductOption(
                productVariants = listOf(ProductVariation(name = "Style", value_ = style)),
                brandCode = "faire-option-$style",
            ) { lifecycleState = Product.LifecycleState.PUBLISHED }
        }
        val faireProduct = builder.build(brandsPosTester.brandToken)
        brandsPosTester.runFaireBrandPullTasks()
        assertThat(faireProduct.options).hasSize(2)
        return faireProduct
    }

    private fun assertFaireProductIsStillPublished(faireProduct: Product) {
        assertThat(
            brandFaireInternalClient.getAllProductsInState(Product.LifecycleState.UNPUBLISHED, brandsPosTester.brandToken),
        ).isEmpty()
        with(brandFaireInternalClient.getAllProductsInState(Product.LifecycleState.PUBLISHED, brandsPosTester.brandToken)) {
            assertThat(this).hasSize(1)
            assertThat(single().token).isEqualTo(faireProduct.token)
        }
    }

    private fun assertDiscontinuedProductOptions(
        faireProduct: Product,
        expectedOption: ProductOption,
    ) {
        with(eventBus.takeEvents<DiscontinueProductOptionsEvent>()) {
            assertThat(this).isNotEmpty()
            assertThat(map { it.brandToken }).containsOnly(brandsPosTester.brandToken)
            assertThat(map { it.productToken.id }).containsOnly(faireProduct.token)
            assertThat(flatMap { event -> event.options.map { option -> option.id } })
                .containsOnly(expectedOption.token)
        }
    }

    private fun testProductListingsRemoveWebhookWithEndState(
        expectedLifecycleState: Product.LifecycleState,
        deleteProduct: Boolean = true,
        isFaireProductDeletedBeforeShopifyWebhook: Boolean = false,
    ) {
        assertEntityCounts(
            nonDeletedDbPosProductCount = 0,
            nonDeletedDBPosProductOptionCount = 0,
            nonDeletedDbPosProductOptionPriceCount = 0,
            matchedDbBrandProductOptionMatchCount = 0,
        )

        // add products to Shopify + Faire side and pull to shop-integration
        val shopifyProduct = shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 123, tags = "haha"),
            enrich = false,
        )
        shopifyWebhookService.flushWebhookQueueAndAdvanceClockAndRunDelayedJobs()
        val faireProduct = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .setUnitMultiplier(1L)
            .setImages(listOf())
            .addProductOption(productVariants = listOf()) { lifecycleState = Product.LifecycleState.PUBLISHED }
            .build(brandsPosTester.brandToken)
        brandsPosTester.runFaireBrandPullTasks()
        assertEntityCounts(
            nonDeletedDbPosProductCount = 1,
            nonDeletedDBPosProductOptionCount = 1,
            nonDeletedDbPosProductOptionPriceCount = 1,
            matchedDbBrandProductOptionMatchCount = 0,
        )

        // create a manual match so we have brand product option matches
        brandsPosTester.matchSingle(
            productOptionToken = faireProduct.options.single().token!!.toToken(),
            externalOptionId = shopifyProduct.variants.single().id!!.toString(),
        )

        // check that an option match was created
        assertEntityCounts(
            nonDeletedDbPosProductCount = 1,
            nonDeletedDBPosProductOptionCount = 1,
            nonDeletedDbPosProductOptionPriceCount = 1,
            matchedDbBrandProductOptionMatchCount = 1,
        )

        val brandTokenId = brandsPosTester.brandToken.id
        val faireProducts = brandFaireInternalClient.getAllProducts(brandTokenId)
        assertThat(faireProducts).hasSize(1)

        if (isFaireProductDeletedBeforeShopifyWebhook) {
            clock.advance(1, TimeUnit.HOURS)
            serviceEventFixture.deleteProduct(
                brandToken = brandsPosTester.brandToken,
                productToken = faireProducts.single().token!!.toToken<PRODUCT>(),
            )
        }

        // delete product from shopify and handle product_listings/remove webhook
        if (deleteProduct) {
            productsGraphQLClient.deleteProduct(brandsPosTester.posMerchantId, shopifyProduct.id!!)
        } else {
            shopifyClient.unlistProduct(shopifyProduct.id!!)
        }

        shopifyWebhookService.flushWebhookQueue()

        // assert that job executed properly
        assertEntityCounts(
            nonDeletedDbPosProductCount = 0,
            nonDeletedDBPosProductOptionCount = 0,
            nonDeletedDbPosProductOptionPriceCount = 0,
            matchedDbBrandProductOptionMatchCount = 0,
        )

        with(brandFaireInternalClient.getAllProductsInState(expectedLifecycleState, brandsPosTester.brandToken)) {
            assertThat(this).hasSize(1)
            assertThat(single().name).isEqualTo(faireProduct.name)
        }
    }

    @Test
    fun `handle product_listings add webhooks`() {
        assertEntityCounts(
            nonDeletedDbPosProductCount = 0,
            nonDeletedDBPosProductOptionCount = 0,
            nonDeletedDbPosProductOptionPriceCount = 0,
        )

        clock.advance(1, TimeUnit.MINUTES)
        val shopifyProduct = ShopifyProduct(
            id = 1,
            title = "product name",
            variants = listOf(ShopifyProductVariant(option1 = "option", option2 = "another option")),
            options = listOf(
                ShopifyProductOption(values = listOf("option", "other option")),
                ShopifyProductOption(values = listOf("another option", "another other option")),
            ),
        )
        shopifyClient.addProduct(shopifyProduct)

        shopifyWebhookService.flushWebhookQueueAndAdvanceClockAndRunDelayedJobs()

        assertEntityCounts(
            nonDeletedDbPosProductCount = 1,
            nonDeletedDBPosProductOptionCount = 1,
            nonDeletedDbPosProductOptionPriceCount = 1,
        )
        transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = shopifyProduct.id!!.toString(),
            )
            assertThat(dbPosProduct.options.single().variations).hasSize(2)
        }
    }

    @Test
    fun `handle product_listings update webhooks`() {
        assertEntityCounts(
            nonDeletedDbPosProductCount = 0,
            nonDeletedDBPosProductOptionCount = 0,
            nonDeletedDbPosProductOptionPriceCount = 0,
        )

        clock.advance(1, TimeUnit.MINUTES)
        val shopifyProduct = ShopifyProduct(
            id = 1,
            title = "before_update_product",
            images = listOf(TestShopifyProductFactory.generateIndexedImage(1)),
        )
        shopifyClient.addProduct(shopifyProduct)

        shopifyWebhookService.flushWebhookQueueAndAdvanceClockAndRunDelayedJobs()

        assertEntityCounts(
            nonDeletedDbPosProductCount = 1,
            nonDeletedDBPosProductOptionCount = 1,
            nonDeletedDbPosProductOptionPriceCount = 1,
        )

        val addedAtTimestamp = transactor.callPrimaryReadOnly { session ->
            val posLinkId = ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(
                session,
                ShopifyStoreId.fromMerchantId(merchantId),
            )!!.id
            val dbPosProduct = PosProductQueries.singleByExternalId(session, posLinkId, shopifyProduct.id!!.toString())
            assertThat(dbPosProduct.imagesV2).hasSize(1)
            assertThat(dbPosProduct.name).isEqualTo(shopifyProduct.title)
            dbPosProduct.updatedAt
        }

        clock.advance(1, TimeUnit.DAYS)

        productsGraphQLClient.publishProduct(
            brandsPosTester.posMerchantId,
            PublishProduct(
                variables = PublishProduct.Variables(
                    id = ShopifyGid.toGidString(ShopifyGid.Type.PRODUCT, shopifyProduct.id!!),
                    publicationId = ShopifyGid.toGidString(ShopifyGid.Type.PUBLICATION, 1),
                ),
            ),
        )

        val productImageUrl = "https://www.test.com/product-image.png"
        val variantImageUrl = "https://www.test.com/variant-image.png"
        val productName = "after_update_product"
        shopifyClient.updateProduct(
            product = shopifyProduct.copy(
                title = productName,
                images = listOf(
                    ShopifyImage(src = variantImageUrl),
                    ShopifyImage(src = productImageUrl),
                ),
            ),
        )

        shopifyWebhookService.flushWebhookQueueAndAdvanceClockAndRunDelayedJobs()

        assertEntityCounts(
            nonDeletedDbPosProductCount = 1,
            nonDeletedDBPosProductOptionCount = 1,
            nonDeletedDbPosProductOptionPriceCount = 1,
        )
        transactor.callPrimaryReadOnly { session ->
            val posLinkId = ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(
                session,
                ShopifyStoreId.fromMerchantId(merchantId),
            )!!.id
            val dbPosProduct = PosProductQueries.singleByExternalId(session, posLinkId, shopifyProduct.id!!.toString())

            assertThat(dbPosProduct.updatedAt).isGreaterThan(addedAtTimestamp)
            assertThat(dbPosProduct.imagesV2).hasSize(2)
            assertThat(dbPosProduct.name).isEqualTo(productName)
        }
    }

    @Test
    fun `handle when product listings are added, removed, and then added again`() {
        assertEntityCounts(
            nonDeletedDbPosProductCount = 0,
            nonDeletedDBPosProductOptionCount = 0,
            nonDeletedDbPosProductOptionPriceCount = 0,
        )

        clock.advance(1, TimeUnit.DAYS)

        var shopifyProduct = ShopifyProduct(
            id = 1,
            variants = listOf(
                ShopifyProductVariant(
                    presentmentPrices = listOf(
                        PresentmentPrice(
                            price = PresentmentPrice.Price(
                                currencyCode = "USD",
                                amount = "4",
                            ),
                        ),
                        PresentmentPrice(
                            price = PresentmentPrice.Price(
                                currencyCode = "AUD",
                                amount = "4",
                            ),
                        ),
                    ),
                ),
                ShopifyProductVariant(
                    presentmentPrices = listOf(
                        PresentmentPrice(
                            price = PresentmentPrice.Price(
                                currencyCode = "CAD",
                                amount = "4",
                            ),
                        ),
                    ),
                ),
            ),
        )

        shopifyClient.addProduct(shopifyProduct)
        shopifyWebhookService.flushWebhookQueueAndAdvanceClockAndRunDelayedJobs()

        assertEntityCounts(
            nonDeletedDbPosProductCount = 1,
            nonDeletedDBPosProductOptionCount = 2,
            nonDeletedDbPosProductOptionPriceCount = 4,
        )

        shopifyClient.unlistProduct(shopifyProduct.id!!)
        shopifyWebhookService.flushWebhookQueue()

        // By unlisting, all entities should be deleted
        assertEntityCounts(
            nonDeletedDbPosProductCount = 0,
            nonDeletedDBPosProductOptionCount = 0,
            nonDeletedDbPosProductOptionPriceCount = 0,
        )

        shopifyProduct = shopifyProduct.copy(
            variants = listOf(
                shopifyProduct.variants.first().copy(
                    presentmentPrices = listOf(
                        PresentmentPrice(
                            price = PresentmentPrice.Price(
                                currencyCode = "USD",
                                amount = "5",
                            ),
                        ),
                        PresentmentPrice(
                            price = PresentmentPrice.Price(
                                currencyCode = "CAD",
                                amount = "6",
                            ),
                        ),
                    ),
                ),
            ),
        )

        // Updating the product causes it to be listed again
        clock.advance(1, TimeUnit.DAYS)
        shopifyClient.updateProduct(shopifyProduct)
        shopifyWebhookService.flushWebhookQueueAndAdvanceClockAndRunDelayedJobs()

        assertEntityCounts(
            nonDeletedDbPosProductCount = 1,
            nonDeletedDBPosProductOptionCount = 1,
            nonDeletedDbPosProductOptionPriceCount = 2,
        )

        shopifyClient.unlistProduct(shopifyProduct.id!!)
        shopifyWebhookService.flushWebhookQueue()

        assertEntityCounts(
            nonDeletedDbPosProductCount = 0,
            nonDeletedDBPosProductOptionCount = 0,
            nonDeletedDbPosProductOptionPriceCount = 0,
        )

        clock.advance(1, TimeUnit.DAYS)
        shopifyClient.listProduct(shopifyProduct.id!!)
        shopifyWebhookService.flushWebhookQueueAndAdvanceClockAndRunDelayedJobs()

        assertEntityCounts(
            nonDeletedDbPosProductCount = 1,
            nonDeletedDBPosProductOptionCount = 1,
            nonDeletedDbPosProductOptionPriceCount = 2,
        )
    }

    // Unit test
    @Test
    fun `ShopifyWebhookProductListingAddOrUpdateJobHandler is aborted if request is incomplete`() {
        val nullProductListingJobRun = productListingAddOrUpdateHandler.handle(
            ShopifyWebhookProductListingAddOrUpdateJob(
                merchantId = merchantId,
                event = ShopifyProductListingWebhookBody(),
                app = ExternalServices.SHOPIFY_SALES_CHANNEL_APP,
            ),
        )
        assertThat(nullProductListingJobRun.state).isEqualTo(RunState.ABORTED)
        assertThat(jobPublisher.delayedJobsInQueueCount<ShopifyProductPullerJob>()).isEqualTo(0)

        val nullUpdatedAtJobRun = productListingAddOrUpdateHandler.handle(
            ShopifyWebhookProductListingAddOrUpdateJob(
                merchantId = merchantId,
                event = ShopifyProductListingWebhookBody(productListing = ShopifyProductListing()),
                app = ExternalServices.SHOPIFY_SALES_CHANNEL_APP,
            ),
        )
        assertThat(nullUpdatedAtJobRun.state).isEqualTo(RunState.ABORTED)
        assertThat(jobPublisher.delayedJobsInQueueCount<ShopifyProductPullerJob>()).isEqualTo(0)
    }

    // Unit test
    @Test
    fun `ShopifyWebhookProductListingAddOrUpdateJobHandler is skipped if it is outdated`() {
        transactor.callPrimary { session ->
            val dbTimestampIterator = TimestampIteratorQueries.findByIdentifierTokenAndName(
                session = session,
                token = brandsPosTester.posLinkToken!!,
                name = ShopifyProductPullerConfig.uniqueIdentifierName,
            )
            dbTimestampIterator!!.setNextMinTime(
                nextMinTime = clock.currentInstant().plusSeconds(100),
                now = clock.currentInstant(),
            )
            session.update(dbTimestampIterator)
        }

        val alreadyUpdatedJobRun = productListingAddOrUpdateHandler.handle(
            ShopifyWebhookProductListingAddOrUpdateJob(
                merchantId = merchantId,
                event = ShopifyProductListingWebhookBody(
                    productListing = ShopifyProductListing(
                        updatedAt = clock.currentInstant().toShopifyApiTimeString(),
                    ),
                ),
                app = ExternalServices.SHOPIFY_SALES_CHANNEL_APP,
            ),
        )
        assertThat(alreadyUpdatedJobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobPublisher.delayedJobsInQueueCount<ShopifyProductPullerJob>()).isEqualTo(0)
    }

    // Unit test
    @Test
    fun `ShopifyWebhookProductListingAddOrUpdateJobHandler is skipped if sync has already been requested`() {
        transactor.callPrimary { session ->
            val dbTimestampIterator = TimestampIteratorQueries.findByIdentifierTokenAndName(
                session = session,
                token = brandsPosTester.posLinkToken!!,
                name = ShopifyProductPullerConfig.uniqueIdentifierName,
            )
            dbTimestampIterator!!.setNextMinTime(
                nextMinTime = clock.currentInstant().minusSeconds(100),
                now = clock.currentInstant(),
            )
            session.update(dbTimestampIterator)
        }
        val firstSyncRequestJobRun = productListingAddOrUpdateHandler.handle(
            ShopifyWebhookProductListingAddOrUpdateJob(
                merchantId = merchantId,
                event = ShopifyProductListingWebhookBody(
                    productListing = ShopifyProductListing(
                        updatedAt = clock.currentInstant().toShopifyApiTimeString(),
                    ),
                ),
                app = ExternalServices.SHOPIFY_SALES_CHANNEL_APP,
            ),
        )
        assertThat(firstSyncRequestJobRun.state).isEqualTo(RunState.DONE)
        assertThat(jobPublisher.delayedJobsInQueueCount<ShopifyProductPullerJob>()).isEqualTo(1)

        jobPublisher.clearDelayedJobQueue()
        clock.advance(1, TimeUnit.SECONDS)
        val syncAlreadyRequestedJobRun = productListingAddOrUpdateHandler.handle(
            ShopifyWebhookProductListingAddOrUpdateJob(
                merchantId = merchantId,
                event = ShopifyProductListingWebhookBody(
                    productListing = ShopifyProductListing(
                        updatedAt = clock.currentInstant().toShopifyApiTimeString(),
                    ),
                ),
                app = ExternalServices.SHOPIFY_SALES_CHANNEL_APP,
            ),
        )
        assertThat(syncAlreadyRequestedJobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobPublisher.delayedJobsInQueueCount<ShopifyProductPullerJob>()).isEqualTo(0)
    }

    @Test
    fun `orphan pos link will not cause 'No Shopify shop currency presently available for pos_link' error`() {
        // create an orphan Linking DbPosLink with the same merchantId and accessToken
        transactor.callPrimary { session ->
            dbPosLinkFactory.create(
                session = session,
                posType = RetailerPosType.SHOPIFY,
                linkingData = LinkingData(
                    source = PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND,
                    merchantId = brandsPosTester.posMerchantId,
                    accessToken = brandsPosTester.posAccessToken,
                    accessTokenExpiresAt = null,
                    accessRefreshToken = null,
                    abilities = setOf(),
                    appInstalledAt = clock.currentInstant(),
                ),
            )
        }

        // add product to trigger ShopifyWebhookProductCreateOrUpdateJobHandler which pulls shop currency
        shopifyClient.addProduct()
        assertDoesNotThrow {
            shopifyWebhookService.flushWebhookQueue()
        }
    }

    private fun assertEntityCounts(
        nonDeletedDbPosProductCount: Long = 0,
        nonDeletedDBPosProductOptionCount: Long = 0,
        nonDeletedDbPosProductOptionPriceCount: Long = 0,
        matchedDbBrandProductOptionMatchCount: Long = 0,
    ) {
        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            assertThat(
                session.createYawnCriteria(DbPosProductTable) { posProducts ->
                    addEq(posProducts.deleted, false)
                }.rowCount(),
            ).isEqualTo(nonDeletedDbPosProductCount)

            assertThat(
                session.createYawnCriteria(DbPosProductOptionTable) { posProductOptions ->
                    addEq(posProductOptions.deleted, false)
                }.rowCount(),
            ).isEqualTo(nonDeletedDBPosProductOptionCount)

            assertThat(
                session.createYawnCriteria(DbPosProductOptionPriceTable) { posProductOptionPrices ->
                    addEq(posProductOptionPrices.deleted, false)
                }.rowCount(),
            ).isEqualTo(nonDeletedDbPosProductOptionPriceCount)

            assertThat(
                session.createYawnCriteria(DbBrandProductOptionMatchTable) { brandProductOptionMatches ->
                    addEq(brandProductOptionMatches.match_status, MATCHED)
                }.rowCount(),
            ).isEqualTo(matchedDbBrandProductOptionMatchCount)
        }
    }

    private fun createBrandCatalogImport(
        brandCatalogImport: BrandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
            productSelectionType = PRODUCT_TAGS,
            productCreationLifecycleState = PUBLISHED,
            productTags = listOf("haha", "hihi"),
        ),
    ): Token<FAIRE_SYNC_CATALOG_IMPORT> {
        return brandsPosTester.createBrandCatalogImport(brandCatalogImport).token!!.toToken()
    }
}
