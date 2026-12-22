package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.persistence.TestMigratorService
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.shopify.ShopifyProduct
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_GRAPHQL_BRAND_GET_PRODUCT_MAX_SUPPORTED_VARIANTS
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.BrandProductOptionMatchDetails
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.product.ShopifyPosProductValidationResultsQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class CreateFaireBrandProductMissingSyncStateComponentTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var createFaireBrandProductJobHandler: CreateFaireBrandProductJobHandler

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var migratorService: TestMigratorService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setUp() {
        migratorService.startService()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
    }

    @Test
    fun `matches the product to an existing Faire product with the same SKU instead of creating a duplicate`() {
        val shopifyProduct = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        ).shopifyProducts.single()
        brandsPosTester.updateBrandSettings { it.copy(importProductsToFaireAs = ProductCreationLifecycleState.PUBLISHED) }
        val faireProductTokensBeforeJob = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).map { it.token }
        val posProductId = transactor.callPrimary { session ->
            BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!).enableAutomaticProductMatching()
            BrandProductOptionMatchQueries.findByBrandLinkId(session, brandsPosTester.getBrandLinkId())
                .forEach { session.delete(it) }
            PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = shopifyProduct.id.toString(),
            ).id
        }

        val jobRun = runCreateProductJob(posProductId = posProductId)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Invalid state for product creation: Product already created on Faire")
        assertThat(brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).map { it.token })
            .containsExactlyElementsOf(faireProductTokensBeforeJob)
        transactor.callPrimaryReadOnly { session ->
            val dbMatch = BrandProductOptionMatchQueries.findByBrandLinkId(session, brandsPosTester.getBrandLinkId()).single()
            assertThat(dbMatch.match_status).isEqualTo(BrandProductOptionMatchDetails.MatchStatus.MATCHED)
            assertThat(dbMatch.match_source).isEqualTo(BrandProductOptionMatchDetails.BrandMatchSource.AUTOMATIC_BY_SKU)
            assertThat(dbMatch.pos_product_option!!.productId).isEqualTo(posProductId)
        }
    }

    @Test
    fun `computes the missing validation result and creates the product`() {
        val productTitle = "Product Without Validation Result"
        createProductWithTitle(productId = 60L, title = productTitle)
        val posProductId = findPosProductIdByTitle(productTitle)
        deleteValidationResult(posProductId)

        val jobRun = runCreateProductJob(posProductId = posProductId)

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)).hasSize(1)
        transactor.callPrimaryReadOnly { session ->
            assertThat(ShopifyPosProductValidationResultsQueries.findByPosProductId(session, posProductId)).isNotNull()
        }
    }

    @Test
    fun `skips product creation when the computed validation result has too many options`() {
        val maxSupportedVariants = 2
        settingsMutator.writeSingleValue(SHOPIFY_GRAPHQL_BRAND_GET_PRODUCT_MAX_SUPPORTED_VARIANTS, maxSupportedVariants)
        val productTitle = "Too Many Options Without Validation Result"
        createProductWithTitle(productId = 61L, title = productTitle, numberOfVariants = maxSupportedVariants + 1L)
        val posProductId = findPosProductIdByTitle(productTitle)
        deleteValidationResult(posProductId)

        val jobRun = runCreateProductJob(posProductId = posProductId)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Product has too many options or variants to be created on Faire")
        transactor.callPrimaryReadOnly { session ->
            val dbValidationResult = ShopifyPosProductValidationResultsQueries.findByPosProductId(session, posProductId)!!
            assertThat(dbValidationResult.productHasMoreThanMaxSupportedOptions).isTrue()
        }
        assertThat(brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)).isEmpty()
    }

    private fun createProductWithTitle(productId: Long, title: String, numberOfVariants: Long = 1) {
        val baseProduct = TestShopifyProducts.buildValidShopifyProduct(
            productId = productId,
            numberOfVariants = numberOfVariants,
        )
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.createProduct(baseProduct.copy(status = ShopifyProduct.Status.active, title = title)).product!!
        }
        brandsPosTester.updateBrandSettings { it.copy(importProductsToFaireAs = ProductCreationLifecycleState.PUBLISHED) }
    }

    private fun findPosProductIdByTitle(title: String): Id<DbPosProduct> = transactor.callPrimary { session ->
        session.withoutIndexChecking {
            session.createYawnCriteria(DbPosProductTable) { posProducts ->
                addEq(posProducts.name, title)
            }.uniqueResult()!!.id
        }
    }

    private fun deleteValidationResult(posProductId: Id<DbPosProduct>) {
        transactor.callPrimary { session ->
            session.delete(ShopifyPosProductValidationResultsQueries.findByPosProductId(session, posProductId)!!)
        }
    }

    private fun runCreateProductJob(posProductId: Id<DbPosProduct>): JobRun = createFaireBrandProductJobHandler.handle(
        CreateFaireBrandProductJob(
            brandLinkToken = brandsPosTester.brandLinkToken!!,
            posProductId = posProductId,
            changeSet = null,
        ),
    )
}
