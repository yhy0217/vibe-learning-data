package com.faire.shop_integration.faire.brand.product_match

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.shopify.ShopifyProduct
import com.faire.retailers.internal_service.InternalProduct
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.PUBLISHED
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.sync.ShopifyProductSyncTestHelper
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal class FaireProductLifecycleStateChangedJobHandlerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var faireProductLifecycleStateChangedJobHandler: FaireProductLifecycleStateChangedJobHandler

    @Inject
    private lateinit var shopifyProductSyncTestHelper: ShopifyProductSyncTestHelper

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var faireInternalProducts: List<InternalProduct>
    private lateinit var shopifyProduct: ShopifyProduct
    private lateinit var posProductId: Id<DbPosProduct>

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandToken = brandsPosTester.brandToken
    }

    @Test
    fun `failed job due to API exception`() {
        setupSingleProduct()
        brandFaireInternalClient.productUpdateApiFailureExceptionQueue.add(
            ApiFailureException(
                ApiFailure(
                    requestMethod = "POST",
                    requestUrl = "/internal/products/${faireInternalProducts.single().token}",
                    message = "Something goes wrong",
                    reason = ApiFailureReason.INTERNAL_SERVER_ERROR,
                ),
            ),
        )

        val jobRun = faireProductLifecycleStateChangedJobHandler.handleInTokenScope(
            job = buildJob(
                shopifyProductStatusChange = ShopifyProduct.Status.active,
            ),
        )

        assertCreateProductErrorIsLogged(expected = false)

        assertThat(jobRun.state).isEqualTo(RunState.RETRY)
        assertThat(jobRun.message)
            .isEqualTo("Failed to sync product [${faireInternalProducts.single().token}] status with Faire.")
    }

    @Test
    fun `skip job due to non-transient API exception`() {
        setupSingleProduct()
        brandFaireInternalClient.productUpdateApiFailureExceptionQueue.add(
            ApiFailureException(
                ApiFailure(
                    requestMethod = "POST",
                    requestUrl = "/internal/products/${faireInternalProducts.single().token}",
                    message = "Cannot activate a deleted product",
                    reason = ApiFailureReason.BAD_REQUEST,
                ),
            ),
        )

        val jobRun = faireProductLifecycleStateChangedJobHandler.handleInTokenScope(
            job = buildJob(
                shopifyProductStatusChange = ShopifyProduct.Status.active,
            ),
        )

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message)
            .isEqualTo("Failed to sync product [${faireInternalProducts.single().token}] status with Faire due to non-transient error.")
    }

    @Test
    fun `will skip job if the expected status for shopify product is not active`() {
        setupSingleProduct()
        val jobRun = faireProductLifecycleStateChangedJobHandler.handle(
            job = buildJob(
                shopifyProductStatusChange = ShopifyProduct.Status.draft,
            ),
        )
        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo(
            "The expected status for the product is not active, skipping.",
        )
    }

    @Test
    fun `can complete job for status change`() {
        setupSingleProduct()
        transactor.callPrimaryReadOnly { session ->
            val dbFaireBrandProduct = FaireBrandProductQueries.findByToken(
                session,
                faireInternalProducts.single().token!!.toToken(),
            )
            assertThat(dbFaireBrandProduct.lifecycle_state2).isEqualTo(
                Product.LifecycleState.DRAFT,
            )
        }

        val jobRun = faireProductLifecycleStateChangedJobHandler.handleInTokenScope(
            job = buildJob(
                shopifyProductStatusChange = ShopifyProduct.Status.active,
            ),
        )
        assertThat(jobRun.state).isEqualTo(RunState.DONE)
    }

    @Test
    fun `will skip job without updating Faire when the Faire product is already published`() {
        setupSingleProduct()
        val faireProductToken = faireInternalProducts.single().token!!.toToken<PRODUCT>()
        transactor.callPrimary { session ->
            val dbFaireBrandProduct = FaireBrandProductQueries.findByToken(session, faireProductToken)
            dbFaireBrandProduct.lifecycle_state2 = Product.LifecycleState.PUBLISHED
            session.update(dbFaireBrandProduct)
        }

        val jobRun = faireProductLifecycleStateChangedJobHandler.handle(
            job = buildJob(
                shopifyProductStatusChange = ShopifyProduct.Status.active,
            ),
        )

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Faire product [$faireProductToken] is already published, skipping.")
    }

    @Test
    fun `will skip job in case the feature is not release for current posLink`() {
        setupSingleProduct()
        toggleProductStatusSyncFeature(false)
        transactor.callPrimaryReadOnly { session ->
            val dbFaireBrandProduct = FaireBrandProductQueries.findByToken(
                session,
                faireInternalProducts.single().token!!.toToken(),
            )
            assertThat(dbFaireBrandProduct.lifecycle_state2).isEqualTo(
                Product.LifecycleState.DRAFT,
            )
        }

        val jobRun = faireProductLifecycleStateChangedJobHandler.handleInTokenScope(
            job = buildJob(
                shopifyProductStatusChange = ShopifyProduct.Status.active,
            ),
        )
        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo(
            "Product status sync is not released for posLink ${brandsPosTester.posLinkToken}.",
        )
    }

    @Test
    fun `will skip job in case Brand has not finished Shopify integration onboarding`() {
        setupSingleProduct()
        transactor.callPrimaryReadOnly { session ->
            val dbFaireBrandProduct = FaireBrandProductQueries.findByToken(
                session,
                faireInternalProducts.single().token!!.toToken(),
            )
            assertThat(dbFaireBrandProduct.lifecycle_state2).isEqualTo(
                Product.LifecycleState.DRAFT,
            )
        }
        resetIntegrationOnboardingStage()

        assertThatThrownBy {
            faireProductLifecycleStateChangedJobHandler.handleInTokenScope(
                job = buildJob(
                    shopifyProductStatusChange = ShopifyProduct.Status.active,
                ),
            )
        }.isInstanceOf(JobHandler.SkipJobException::class.java)
            .hasMessage(
                "Brand hasn't finished integration onboarding flow yet.",
            )
    }

    @Test
    fun `will skip job in case Brand choose not to import catalog to faire as PUBLISHED`() {
        setupSingleProduct()
        val newSettings = brandsPosTester.getBrandSettings().copy(
            importProductsToFaireAs = DRAFT,
        )
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(settings = newSettings),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbFaireBrandProduct = FaireBrandProductQueries.findByToken(
                session,
                faireInternalProducts.single().token!!.toToken(),
            )
            assertThat(dbFaireBrandProduct.lifecycle_state2).isEqualTo(
                Product.LifecycleState.DRAFT,
            )
        }

        assertThatThrownBy {
            faireProductLifecycleStateChangedJobHandler.handleInTokenScope(
                job = buildJob(
                    shopifyProductStatusChange = ShopifyProduct.Status.active,
                ),
            )
        }.isInstanceOf(JobHandler.SkipJobException::class.java)
            .hasMessage(
                "Brand is not importing products to Faire as published (posLinkToken ${brandsPosTester.posLinkToken}).",
            )
    }

    @Test
    fun `will skip job in case the pos product is cross matched with faire product`() {
        setupSingleProduct()
        shopifyProductSyncTestHelper.setupCrossMatchedProduct(
            brandsPosTester = brandsPosTester,
            shopifyProduct = shopifyProduct,
        )

        val jobRun = faireProductLifecycleStateChangedJobHandler.handle(
            job = buildJob(
                shopifyProductStatusChange = ShopifyProduct.Status.active,
            ),
        )
        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).contains("Cross match")
        assertThat(jobRun.message).contains("posLinkToken=${brandsPosTester.posLinkToken}")
        assertThat(jobRun.message).contains("posProductId=$posProductId")
    }

    @Test
    fun `can complete job if pos product is cross matched with faire product while only one match is valid`() {
        setupSingleProduct()
        shopifyProductSyncTestHelper.setupCrossMatchedProduct(
            brandsPosTester = brandsPosTester,
            shopifyProduct = shopifyProduct,
            ignoreFirstMatch = true,
        )

        val jobRun = faireProductLifecycleStateChangedJobHandler.handleInTokenScope(
            job = buildJob(
                shopifyProductStatusChange = ShopifyProduct.Status.active,
            ),
        )
        assertThat(jobRun.state).isEqualTo(RunState.DONE)
    }

    @Test
    fun `will skip job in case no pos product match found with faire product, rematch is required to publish`() {
        setupSingleProduct()
        shopifyProductSyncTestHelper.unmatchAllProductOptions(brandsPosTester.posLinkToken!!)

        val jobRun = faireProductLifecycleStateChangedJobHandler.handle(
            job = buildJob(
                shopifyProductStatusChange = ShopifyProduct.Status.active,
            ),
        )
        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo(
            "PosLink [${brandsPosTester.posLinkToken}] with posProductId [$posProductId] has no matches",
        )

        shopifyProductSyncTestHelper.rematchProductOptions(brandsPosTester.posLinkToken!!)

        val jobRun2 = faireProductLifecycleStateChangedJobHandler.handleInTokenScope(
            job = buildJob(
                shopifyProductStatusChange = ShopifyProduct.Status.active,
            ),
        )
        assertThat(jobRun2.state).isEqualTo(RunState.DONE)
    }

    @Test
    fun `skipping job due to ProductManager validation does not result in ERROR-level logs`() {
        setupSingleProduct()

        /**
         * ApiFailureException follows what ProductManager validation would throw
         * See [com.faire.shop_integration.faire.GrpcExceptionMapperTest] for test coverage of this mapping
         */
        brandFaireInternalClient.productUpdateApiFailureExceptionQueue.add(
            ApiFailureException(
                ApiFailure(
                    requestMethod = "POST",
                    requestUrl = "/internal/products/${faireInternalProducts.single().token}",
                    message = "Cannot activate a product without images",
                    reason = ApiFailureReason.BAD_REQUEST,
                    httpCode = 400,
                    fieldName = "images",
                    serviceErrorCode = "Bad Request",
                ),
            ),
        )

        val jobRun = faireProductLifecycleStateChangedJobHandler.handleInTokenScope(
            job = buildJob(
                shopifyProductStatusChange = ShopifyProduct.Status.active,
            ),
        )

        // job is skipped without INFO logs (no ERROR logs)
        assertCreateProductErrorIsLogged(expected = false)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message)
            .contains("Failed to sync product")
            .contains("non-transient error")
    }

    @Test
    fun `skipping job due to RPC protocol errors result in at ERROR-level logs`() {
        setupSingleProduct()

        /**
         * ApiFailureException follows what the RPC server would throw:
         * no fieldName, serviceErrorCode="INVALID_ARGUMENT"
         * See [com.faire.shop_integration.faire.GrpcExceptionMapperTest] for test coverage of this mapping
         */
        brandFaireInternalClient.productUpdateApiFailureExceptionQueue.add(
            ApiFailureException(
                ApiFailure(
                    requestMethod = "POST",
                    requestUrl = "/internal/products/${faireInternalProducts.single().token}",
                    message = "Missing required field: brandToken",
                    reason = ApiFailureReason.BAD_REQUEST,
                    httpCode = 400,
                    fieldName = null,
                    serviceErrorCode = "INVALID_ARGUMENT",
                ),
            ),
        )

        val jobRun = faireProductLifecycleStateChangedJobHandler.handleInTokenScope(
            job = buildJob(
                shopifyProductStatusChange = ShopifyProduct.Status.active,
            ),
        )

        assertCreateProductErrorIsLogged(expected = true)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message)
            .contains("Failed to sync product")
            .contains("non-transient error")
    }

    @Test
    fun `NOT_FOUND logs error and skips the job`() {
        setupSingleProduct()
        brandFaireInternalClient.productUpdateApiFailureExceptionQueue.add(
            ApiFailureException(
                ApiFailure(
                    requestMethod = "POST",
                    requestUrl = "/internal/products/${faireInternalProducts.single().token}",
                    message = "Product Not Found",
                    reason = ApiFailureReason.NOT_FOUND,
                ),
            ),
        )

        val jobRun = faireProductLifecycleStateChangedJobHandler.handleInTokenScope(
            job = buildJob(
                shopifyProductStatusChange = ShopifyProduct.Status.active,
            ),
        )

        assertCreateProductErrorIsLogged(expected = true)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message)
            .contains("Failed to sync product")
            .contains("non-transient error")
    }

    private fun assertCreateProductErrorIsLogged(expected: Boolean) {
        val message = TestErrorAppender.removeLastMessageContaining(
            "Failed to sync product status to Faire",
        )
        if (expected) {
            assertThat(message).isNotNull()
        } else {
            assertThat(message).isNull()
        }
    }

    private fun setupSingleProduct() {
        toggleProductStatusSyncFeature(true)

        brandsPosTester.updateBrandSettings { it.copy(importProductsToFaireAs = DRAFT) }

        shopifyProduct = shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(
                id = 123,
                variantUpdatedAt = clock.currentInstant().toString(),
            ),
            enrich = true,
        )

        // Create draft product on Faire via CreateFaireBrandProductJobHandler
        brandsPosTester.runShopifyProductPullTasks()

        brandsPosTester.updateBrandSettings { it.copy(importProductsToFaireAs = PUBLISHED) }

        faireInternalProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        posProductId = transactor.callPrimaryReadOnly { session ->
            return@callPrimaryReadOnly PosProductQueries
                .findActiveIdsToImportByPosLink(session, brandsPosTester.posLinkId!!)
                .single()
        }
    }

    private fun resetIntegrationOnboardingStage() {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, brandsPosTester.posLinkToken!!)
            dbBrandLink!!.resetIntegrationOnboardingStage()
            session.save(dbBrandLink)
        }
    }

    private fun buildJob(
        shopifyProductStatusChange: ShopifyProduct.Status,
    ): FaireProductLifecycleStateChangedJob {
        return FaireProductLifecycleStateChangedJob(
            posLinkToken = brandsPosTester.posLinkToken!!,
            posProductId = posProductId,
            shopifyProductStatusChange = shopifyProductStatusChange,
        )
    }

    private fun toggleProductStatusSyncFeature(enabled: Boolean) {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            enabled,
        )
    }
}
