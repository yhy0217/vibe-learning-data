package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductVariation
import com.faire.proto.shopify.ShopifyProduct
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductImportPreferenceState.REQUESTED
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerTask
import com.faire.tasks.TestTaskRunner
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Module
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class MarkUnmatchedPosProductsAsDoNotImportJobHandlerTest {
    @MiskTestModule
    val module: Module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var markUnmatchedPosProductsAsDoNotImportJobHandler: MarkUnmatchedPosProductsAsDoNotImportJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var releaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper

    @Inject
    private lateinit var shopifyProductAutoSyncTestHelper: ShopifyProductAutoSyncTestHelper

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var shopifyClient: FakeShopifyClient

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var unmatchedShopifyProduct1: ShopifyProduct
    private lateinit var unmatchedShopifyProduct2: ShopifyProduct
    private lateinit var archivedUnmatchedShopifyProduct: ShopifyProduct
    private lateinit var draftUnmatchedShopifyProduct: ShopifyProduct
    private lateinit var partiallyMatchedShopifyProduct: ShopifyProduct
    private lateinit var fullyMatchedShopifyProduct: ShopifyProduct

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        shopifyClient = brandsPosTester.getShopifyClient()
        brandToken = brandsPosTester.brandToken
        shopifyProductAutoSyncTestHelper.disableProductStatusSyncFeatureForNewIntegrations()

        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!)
            releaseHelper.recordReleaseStatusForExistingBrandLink(session, dbBrandLink)
        }

        unmatchedShopifyProduct1 = shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = 1, numberOfVariants = 1),
        )
        unmatchedShopifyProduct2 = shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = 2, numberOfVariants = 2),
        )
        draftUnmatchedShopifyProduct = shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = 3, numberOfVariants = 3, status = ShopifyProduct.Status.draft),
        )
        archivedUnmatchedShopifyProduct = shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = 4, numberOfVariants = 3, status = ShopifyProduct.Status.archived),
        )

        // Product has 3 variations, with only 1 variation matched.
        partiallyMatchedShopifyProduct = shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = 5, numberOfVariants = 3),
        )
        fullyMatchedShopifyProduct = shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = 6, numberOfVariants = 2),
        )
        brandsPosTester.runShopifyProductPullTasks()

        val faireProductWithOptions1 = productBuilderProvider.get()
            .setLifecycleState(UNPUBLISHED)
            .setUnitMultiplier(1L)
            .setImages(listOf())
            .addProductOption(
                productVariants = listOf(ProductVariation(name = "Style", value_ = "A")),
                brandCode = "product A - 0",
            ) { lifecycleState = UNPUBLISHED }
            .build(brandToken)
        val faireProductWithOptions2 = productBuilderProvider.get()
            .setLifecycleState(UNPUBLISHED)
            .setUnitMultiplier(1L)
            .setImages(listOf())
            .addProductOption(
                productVariants = listOf(ProductVariation(name = "Style", value_ = "A")),
                brandCode = "product B - 1",
            ) { lifecycleState = UNPUBLISHED }
            .addProductOption(
                productVariants = listOf(ProductVariation(name = "Style", value_ = "B")),
                brandCode = "product B - 2",
            ) { lifecycleState = UNPUBLISHED }
            .build(brandToken)
        brandsPosTester.runFaireBrandPullTasks()

        val partiallyMatchedProductVariations = partiallyMatchedShopifyProduct.variants
        brandsPosTester.matchSingle(
            faireProductWithOptions1.options[0].token!!.toToken(),
            partiallyMatchedProductVariations[0].id!!.toString(),
        )
        val fullyMatchedProductVariations = fullyMatchedShopifyProduct.variants
        brandsPosTester.matchSingle(
            faireProductWithOptions2.options[0].token!!.toToken(),
            fullyMatchedProductVariations[0].id!!.toString(),
        )
        brandsPosTester.matchSingle(
            faireProductWithOptions2.options[1].token!!.toToken(),
            fullyMatchedProductVariations[1].id!!.toString(),
        )

        taskRunner.runTask<ShopifyProductPullerTask>()
    }

    @Test
    fun `product with any matched options will not be marked do not import`() {
        shopifyProductAutoSyncTestHelper.assertThatThereAreNoImportPreferenceSetForPosProducts(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                partiallyMatchedShopifyProduct.id.toString(),
                fullyMatchedShopifyProduct.id.toString(),
            ),
        )

        val jobRun = markUnmatchedPosProductsAsDoNotImportJobHandler.handle(
            MarkUnmatchedPosProductsAsDoNotImportJob(
                posLinkId = brandsPosTester.posLinkId!!,
                faireBrandToken = brandToken,
            ),
        )
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        shopifyProductAutoSyncTestHelper.assertThatThereAreNoImportPreferenceSetForPosProducts(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                partiallyMatchedShopifyProduct.id.toString(),
                fullyMatchedShopifyProduct.id.toString(),
            ),
        )
    }

    @Test
    fun `product with all options unmatched are marked as do not import if not active`() {
        shopifyProductAutoSyncTestHelper.assertThatThereAreNoImportPreferenceSetForPosProducts(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(draftUnmatchedShopifyProduct.id.toString(), archivedUnmatchedShopifyProduct.id.toString()),
        )

        val jobRun = markUnmatchedPosProductsAsDoNotImportJobHandler.handle(
            MarkUnmatchedPosProductsAsDoNotImportJob(
                posLinkId = brandsPosTester.posLinkId!!,
                faireBrandToken = brandToken,
            ),
        )
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        shopifyProductAutoSyncTestHelper.assertThatAllExternalIdPreferencesAre(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                draftUnmatchedShopifyProduct.id.toString(),
                archivedUnmatchedShopifyProduct.id.toString(),
            ),
            posProductImportPreferenceState = REQUESTED,
            importToFaire = false,
            setByUser = false,
        )
    }

    @Test
    fun `job should mark all unlinked products as do not import`() {
        shopifyProductAutoSyncTestHelper.assertThatThereAreNoImportPreferenceSetForPosProducts(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct1.id.toString(),
                unmatchedShopifyProduct2.id.toString(),
                partiallyMatchedShopifyProduct.id.toString(),
            ),
        )

        val jobRun = markUnmatchedPosProductsAsDoNotImportJobHandler.handle(
            MarkUnmatchedPosProductsAsDoNotImportJob(
                posLinkId = brandsPosTester.posLinkId!!,
                faireBrandToken = brandToken,
            ),
        )
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        shopifyProductAutoSyncTestHelper.assertThatAllExternalIdPreferencesAre(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct1.id.toString(),
                unmatchedShopifyProduct2.id.toString(),
            ),
            posProductImportPreferenceState = REQUESTED,
            importToFaire = false,
            setByUser = false,
        )

        shopifyProductAutoSyncTestHelper.assertThatThereAreNoImportPreferenceSetForPosProducts(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                partiallyMatchedShopifyProduct.id.toString(),
            ),
        )
    }

    @Test
    fun `unlinked products with import preferences set will not be overridden`() {
        shopifyProductAutoSyncTestHelper.assertThatThereAreNoImportPreferenceSetForPosProducts(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct1.id.toString(),
                unmatchedShopifyProduct2.id.toString(),
                partiallyMatchedShopifyProduct.id.toString(),
            ),
        )

        shopifyProductAutoSyncTestHelper.markProductPreferencesAs(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct1.id.toString(),
            ),
            importToFaire = true,
        )

        val jobRun = markUnmatchedPosProductsAsDoNotImportJobHandler.handle(
            MarkUnmatchedPosProductsAsDoNotImportJob(
                posLinkId = brandsPosTester.posLinkId!!,
                faireBrandToken = brandToken,
            ),
        )
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        shopifyProductAutoSyncTestHelper.assertThatAllExternalIdPreferencesAre(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct1.id.toString(),
            ),
            posProductImportPreferenceState = REQUESTED,
            importToFaire = true,
            setByUser = true,
        )

        shopifyProductAutoSyncTestHelper.assertThatAllExternalIdPreferencesAre(
            posLinkId = brandsPosTester.posLinkId!!,
            externalIds = setOf(
                unmatchedShopifyProduct2.id.toString(),
            ),
            posProductImportPreferenceState = REQUESTED,
            importToFaire = false,
            setByUser = false,
        )
    }
}
