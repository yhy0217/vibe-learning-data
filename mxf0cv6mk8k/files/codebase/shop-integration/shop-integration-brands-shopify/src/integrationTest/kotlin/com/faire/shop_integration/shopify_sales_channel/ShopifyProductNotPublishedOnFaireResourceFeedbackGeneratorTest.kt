package com.faire.shop_integration.shopify_sales_channel

import com.faire.catalogs.products.updateProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.shopify.ShopifyProduct
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.BrandMatchRequest.BrandMatch.ManualMatchStatus
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.sync.product.FaireBrandProductPullerJob
import com.faire.shop_integration.faire.brand.sync.product.FaireBrandProductPullerJobHandler
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGid
import com.faire.shop_integration.syncpos.shopify.location.ShopifyLocationPullerTask
import com.faire.tasks.TestTaskRunner
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.catalogs.FakeCatalogsServiceClient
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.faire.configureIndexedFaireProduct
import com.faire.test.shop_integration.clients.shopify.FakeProductsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import com.graphql.client.shopify.generated.CreateProductVariant
import com.graphql.client.shopify.generated.enums.WeightUnit
import com.graphql.client.shopify.generated.inputs.InventoryItemInput
import com.graphql.client.shopify.generated.inputs.InventoryItemMeasurementInput
import com.graphql.client.shopify.generated.inputs.ProductVariantsBulkInput
import com.graphql.client.shopify.generated.inputs.VariantOptionValueInput
import com.graphql.client.shopify.generated.inputs.WeightInput
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class ShopifyProductNotPublishedOnFaireResourceFeedbackGeneratorTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var generator: ShopifyProductNotPublishedOnFaireResourceFeedbackGenerator

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var productsGraphQLClient: FakeProductsGraphQLClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var faireBrandProductPullerJobHandler: FaireBrandProductPullerJobHandler

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var catalogsServiceClient: FakeCatalogsServiceClient

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setUp() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandsPosTester.updateBrandSettings { it.copy(importProductsToFaireAs = ProductCreationLifecycleState.PUBLISHED) }
    }

    /**
     * Criteria to generate the feedback:
     * - The product is not published on Faire
     * - The product is matched to a single Faire product
     * - Shopify product creation and status sync is enabled for the brand
     */
    @Test
    fun `when criteria to generate the feedback is met, then feedback is generated`() {
        taskRunner.runTask<ShopifyLocationPullerTask>()

        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(1L).copy(status = ShopifyProduct.Status.active))
        }

        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        unpublishFaireProduct(faireProduct.token!!)
        pullFaireProductUpdates(brandsPosTester.brandToken)

        val posProductId = transactor.callPrimaryReadOnly { session ->
            PosProductQueries.singleByExternalId(session, brandsPosTester.posLinkId!!, shopifyProduct.id!!.toString()).id
        }

        val generatedMessages = generator.generate(brandsPosTester.posLinkToken!!, posProductId)
        assertThat(generatedMessages).hasSize(1)
        assertThat(generatedMessages.single()).isEqualTo("Product is not published on Faire.")
    }

    @Test
    fun `generated feedback is localized`() {
        shopifyClient.primaryLocale = "fr"
        taskRunner.runTask<ShopifyLocationPullerTask>()

        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(1L).copy(status = ShopifyProduct.Status.active))
        }

        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        unpublishFaireProduct(faireProduct.token!!)
        pullFaireProductUpdates(brandsPosTester.brandToken)

        val posProductId = transactor.callPrimaryReadOnly { session ->
            PosProductQueries.singleByExternalId(session, brandsPosTester.posLinkId!!, shopifyProduct.id!!.toString()).id
        }

        val generatedMessages = generator.generate(brandsPosTester.posLinkToken!!, posProductId)
        assertThat(generatedMessages).hasSize(1)
        assertThat(generatedMessages.single()).isEqualTo(
            stringTranslator.get(
                LocaleKey.FRENCH,
                key = "retailers_pos.shopify_product_feedback.product_not_published_on_faire",
            ),
        )
    }

    @Test
    fun `when product creation and status sync is not enabled for the brand, then no feedback is generated`() {
        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(1L).copy(status = ShopifyProduct.Status.active))
        }

        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        unpublishFaireProduct(faireProduct.token!!)
        pullFaireProductUpdates(brandsPosTester.brandToken)

        val posProductId = transactor.callPrimaryReadOnly { session ->
            PosProductQueries.singleByExternalId(session, brandsPosTester.posLinkId!!, shopifyProduct.id!!.toString()).id
        }

        settingsMutator.writeSingleValue(
            ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )

        val generatedMessages = generator.generate(brandsPosTester.posLinkToken!!, posProductId)
        assertThat(generatedMessages).isEmpty()
    }

    @Test
    fun `when the product product is published on Faire, then no feedback is generated`() {
        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(1L).copy(status = ShopifyProduct.Status.active))
        }

        // ensure the product has been created as published on Faire
        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).singleOrNull()
        assertThat(faireProduct).isNotNull()
        assertThat(faireProduct?.lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
        pullFaireProductUpdates(brandsPosTester.brandToken)

        val posProductId = transactor.callPrimaryReadOnly { session ->
            PosProductQueries.singleByExternalId(session, brandsPosTester.posLinkId!!, shopifyProduct.id!!.toString()).id
        }

        val generatedMessages = generator.generate(brandsPosTester.posLinkToken!!, posProductId)
        assertThat(generatedMessages).isEmpty()
    }

    @Test
    fun `when local mirror is stale but product is published on Faire, then no feedback is generated and mirror is healed`() {
        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(1L).copy(status = ShopifyProduct.Status.active))
        }

        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        assertThat(faireProduct.lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
        pullFaireProductUpdates(brandsPosTester.brandToken)

        transactor.callPrimary { session ->
            val dbFaireProduct = FaireBrandProductQueries.findByToken(session, faireProduct.token!!.toToken())
            dbFaireProduct.lifecycle_state2 = Product.LifecycleState.UNPUBLISHED
            session.update(dbFaireProduct)
        }

        val posProductId = transactor.callPrimaryReadOnly { session ->
            PosProductQueries.singleByExternalId(session, brandsPosTester.posLinkId!!, shopifyProduct.id!!.toString()).id
        }

        val generatedMessages = generator.generate(brandsPosTester.posLinkToken!!, posProductId)
        assertThat(generatedMessages).isEmpty()

        val healedLifecycleState = transactor.callPrimaryReadOnly { session ->
            FaireBrandProductQueries.findByToken(session, faireProduct.token!!.toToken()).lifecycle_state2
        }
        assertThat(healedLifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
    }

    @Test
    fun `when the authoritative read fails, then no feedback is generated`() {
        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(1L).copy(status = ShopifyProduct.Status.active))
        }

        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        assertThat(faireProduct.lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
        pullFaireProductUpdates(brandsPosTester.brandToken)

        transactor.callPrimary { session ->
            val dbFaireProduct = FaireBrandProductQueries.findByToken(session, faireProduct.token!!.toToken())
            dbFaireProduct.lifecycle_state2 = Product.LifecycleState.UNPUBLISHED
            session.update(dbFaireProduct)
        }

        catalogsServiceClient.failGetProductsOnPageQueue.add(1)

        val posProductId = transactor.callPrimaryReadOnly { session ->
            PosProductQueries.singleByExternalId(session, brandsPosTester.posLinkId!!, shopifyProduct.id!!.toString()).id
        }

        val generatedMessages = generator.generate(brandsPosTester.posLinkToken!!, posProductId)
        assertThat(generatedMessages).isEmpty()

        val unchangedLifecycleState = transactor.callPrimaryReadOnly { session ->
            FaireBrandProductQueries.findByToken(session, faireProduct.token!!.toToken()).lifecycle_state2
        }
        assertThat(unchangedLifecycleState).isEqualTo(Product.LifecycleState.UNPUBLISHED)
    }

    @Test
    fun `when the product is not matched to a Faire product, then no feedback is generated`() {
        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(1L).copy(status = ShopifyProduct.Status.active))
        }

        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        pullFaireProductUpdates(brandsPosTester.brandToken)

        // unmatch the product option
        brandsPosTester.matchSingle(
            productOptionToken = faireProduct.options.single().token!!.toToken(),
            externalOptionId = null,
            matchStatus = ManualMatchStatus.IGNORED,

            releaseConflictingMatches = true,
        )

        val posProductId = transactor.callPrimaryReadOnly { session ->
            PosProductQueries.singleByExternalId(session, brandsPosTester.posLinkId!!, shopifyProduct.id!!.toString()).id
        }

        val generatedMessages = generator.generate(brandsPosTester.posLinkToken!!, posProductId)
        assertThat(generatedMessages).isEmpty()
    }

    @Test
    fun `when the product is matched to multiple Faire products, then no feedback is generated`() {
        // create a Shopify product and ensure it was created on Faire
        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            productsGraphQLClient.createDefaultProduct(brandsPosTester.posMerchantId)
        }
        brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()

        // create a second variant on Shopify, this one is not automatically synced to Faire
        val secondShopifyVariant = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            productsGraphQLClient.createProductVariant(
                brandsPosTester.posMerchantId,
                CreateProductVariant(
                    variables = CreateProductVariant.Variables(
                        productId = shopifyProduct.id,
                        variants = listOf(
                            ProductVariantsBulkInput(
                                optionValues = listOf(
                                    VariantOptionValueInput(name = "Variant Title 2", optionName = "Title"),
                                ),
                                price = "10.0",
                                inventoryItem = InventoryItemInput(
                                    measurement = InventoryItemMeasurementInput(
                                        weight = WeightInput(WeightUnit.GRAMS, 100.0),
                                    ),
                                ),
                            ),
                        ),
                    ),
                ),
            ).productVariantsBulkCreate!!.productVariants!!.single()
        }

        // / create a second product on Faire and match it to the second variant
        val faireProduct2 = productBuilderProvider.get()
            .configureIndexedFaireProduct(productIndex = 2, numberOfOptions = 1)
            .build(brandsPosTester.brandToken)
        pullFaireProductUpdates(brandsPosTester.brandToken)
        brandsPosTester.matchSingle(
            productOptionToken = faireProduct2.options.single().token!!.toToken(),
            externalOptionId = ShopifyGid.parseSafeAndGetId(ShopifyGid.Type.PRODUCT_VARIANT, secondShopifyVariant.id),
            matchStatus = ManualMatchStatus.MATCHED,

            releaseConflictingMatches = true,
        )

        val posProductId = transactor.callPrimaryReadOnly { session ->
            val productId = ShopifyGid.parseSafeAndGetId(ShopifyGid.Type.PRODUCT, shopifyProduct.id)
            PosProductQueries.singleByExternalId(session, brandsPosTester.posLinkId!!, productId).id
        }

        val generatedMessages = generator.generate(brandsPosTester.posLinkToken!!, posProductId)
        assertThat(generatedMessages).isEmpty()
    }

    private fun pullFaireProductUpdates(brandToken: Token<BRAND>) {
        faireBrandProductPullerJobHandler.handle(FaireBrandProductPullerJob(brandToken, syncAll = true))
    }

    private fun unpublishFaireProduct(productToken: String) {
        serviceEventFixture.updateProduct(productToken.toToken<PRODUCT>()) { event ->
            event.copy(lifecycleState = Product.LifecycleState.UNPUBLISHED)
        }
    }
}
