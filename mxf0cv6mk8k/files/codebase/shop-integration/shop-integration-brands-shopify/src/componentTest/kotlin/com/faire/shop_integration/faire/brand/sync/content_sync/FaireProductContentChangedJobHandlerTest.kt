package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.address.Country
import com.faire.catalogs.client.FakeCatalogsRPCServiceClient
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.changetracking.ChangeSet
import com.faire.changetracking.MutableChangeSet
import com.faire.changetracking.PropertyChange
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.GlobalTradeItemNumber
import com.faire.proto.measurements.MassUnit
import com.faire.proto.shopify.ShopifyInventoryItem
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.UpdateShopifyInventoryItemRequest
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.converters.ShopifyToFaireProductConverter.Companion.FAIRE_PRODUCT_NAME_MAX_LENGTH
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.catalog.sync.AutomaticProductOptionMatchingTestHelper
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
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
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class FaireProductContentChangedJobHandlerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var catalogsRPCServiceClient: FakeCatalogsRPCServiceClient

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var automaticProductOptionMatchingTestHelper: AutomaticProductOptionMatchingTestHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var faireProductContentChangedJobHandler: FaireProductContentChangedJobHandler

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var shopifyProduct: ShopifyProduct
    private lateinit var posProductId: Id<DbPosProduct>
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandToken = brandsPosTester.brandToken
        val shopifyProductData = setupSingleProduct()
        shopifyProduct = shopifyProductData.shopifyProduct
        posProductId = shopifyProductData.posProductId
        productToken = shopifyProductData.productToken
    }

    @Test
    fun `failed job due to API exception`() {
        brandsPosTester.enableContentSyncFields(pushNames = true, pushDescriptions = true)
        brandFaireInternalClient.productUpdateApiFailureExceptionQueue.add(
            ApiFailureException(
                ApiFailure(
                    requestMethod = "POST",
                    requestUrl = "/internal/products/$productToken",
                    message = "Something goes wrong",
                    reason = ApiFailureReason.INTERNAL_SERVER_ERROR,
                ),
            ),
        )

        val jobRun = faireProductContentChangedJobHandler.handle(
            job = buildJob(),
        )

        assertThat(jobRun.state).isEqualTo(RunState.RETRY)
        assertThat(jobRun.message)
            .isEqualTo("Failed to sync product [$productToken] content with Faire.")
    }

    @Test
    fun `aborts job due to non-skippable non-transient API exception`() {
        brandsPosTester.enableContentSyncFields(pushNames = true, pushDescriptions = true)
        brandFaireInternalClient.productUpdateApiFailureExceptionQueue.add(
            ApiFailureException(
                ApiFailure(
                    requestMethod = "POST",
                    requestUrl = "/internal/products/$productToken",
                    message = "Failed to sync product content to Faire",
                    reason = ApiFailureReason.BUSINESS_LOGIC_OTHER,
                ),
            ),
        )

        val jobRun = faireProductContentChangedJobHandler.handle(
            job = buildJob(),
        )
        assertThat(
            TestErrorAppender.removeLastMessageContaining(
                "Failed to sync product content to Faire",
            ),
        )
            .isNotEmpty()

        assertThat(jobRun.state).isEqualTo(RunState.ABORTED)
        assertThat(jobRun.message)
            .isEqualTo("Failed to sync product [$productToken] content with Faire due to non-transient error.")
    }

    @Test
    fun `can complete job for name change`() {
        brandsPosTester.enableContentSyncFields(pushNames = true)
        val newProductName = "New Product Name"
        setPosProductName(newProductName)

        val changeSet = MutableChangeSet().apply {
            this += PropertyChange.Scalar(
                DbPosProduct::name,
                oldValue = "Old Product Name",
                newValue = newProductName,
            )
        }

        val jobRun = faireProductContentChangedJobHandler.handle(
            job = buildJob(changeSet),
        )

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(jobRun.message).isEqualTo("Updated product $productToken content on Faire.")

        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id, includeDeleted = true)
        assertThat(faireProducts).hasSize(1)
        assertThat(faireProducts.single().name).isEqualTo(newProductName)
    }

    @Test
    fun `skips job when field scope excludes the only field with content to sync`() {
        // Name changed and is enabled, but the job is scoped to DESCRIPTION only (e.g. a per-field backfill
        // for a different field), so the effective mask ends up empty after applying the field scope.
        brandsPosTester.enableContentSyncFields(pushNames = true)
        val newProductName = "New Product Name"
        setPosProductName(newProductName)

        val changeSet = MutableChangeSet().apply {
            this += PropertyChange.Scalar(
                DbPosProduct::name,
                oldValue = "Old Product Name",
                newValue = newProductName,
            )
        }

        val jobRun = faireProductContentChangedJobHandler.handle(
            job = FaireProductContentChangedJob(
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                posProductId = posProductId,
                changeSet = changeSet,
                fields = setOf(ContentSyncField.DESCRIPTION),
            ),
        )

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("No content fields to push after applying field scope")

        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id, includeDeleted = true)
        assertThat(faireProducts).hasSize(1)
        assertThat(faireProducts.single().name).isNotEqualTo(newProductName)
    }

    @Test
    fun `name longer than max length will be trimmed`() {
        brandsPosTester.enableContentSyncFields(pushNames = true)
        // Max length is 255 characters
        val nameLongerThanMaxLength = "A".repeat(FAIRE_PRODUCT_NAME_MAX_LENGTH + 1)
        setPosProductName(nameLongerThanMaxLength)

        val changeSet = MutableChangeSet().apply {
            this += PropertyChange.Scalar(
                DbPosProduct::name,
                oldValue = "Old Product Name",
                newValue = nameLongerThanMaxLength,
            )
        }

        val jobRun = faireProductContentChangedJobHandler.handle(
            job = buildJob(changeSet),
        )

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(jobRun.message).isEqualTo("Updated product $productToken content on Faire.")

        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id, includeDeleted = true)
        assertThat(faireProducts).hasSize(1)
        with(faireProducts.single()) {
            assertThat(name).isNotEqualTo(nameLongerThanMaxLength)
            assertThat(name).isEqualTo(nameLongerThanMaxLength.take(FAIRE_PRODUCT_NAME_MAX_LENGTH))
        }
    }

    @Test
    fun `product values pushed to Faire are read from dbPosProduct`() {
        brandsPosTester.enableContentSyncFields(pushNames = true)
        val newProductName = "New Product Name"
        transactor.callPrimary { session ->
            val dbPosProduct = PosProductQueries.findById(session, posProductId)
            dbPosProduct.name = newProductName
            session.update(dbPosProduct)
        }

        val changeSet = MutableChangeSet().apply {
            this += PropertyChange.Scalar(
                DbPosProduct::name,
                oldValue = "Old Product Name",
                newValue = "Other Product Name", // Different name than what was set above
            )
        }

        val jobRun = faireProductContentChangedJobHandler.handle(
            job = buildJob(changeSet),
        )

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(jobRun.message).isEqualTo("Updated product $productToken content on Faire.")

        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id, includeDeleted = true)
        assertThat(faireProducts).hasSize(1)
        assertThat(faireProducts.single().name).isEqualTo(newProductName)
    }

    @Test
    fun `can complete job for description change`() {
        brandsPosTester.enableContentSyncFields(pushDescriptions = true)
        val newProductDescription = "New Description"
        setPosProductDescription(newProductDescription)

        val changeSet = MutableChangeSet().apply {
            this += PropertyChange.Scalar(
                DbPosProduct::description,
                oldValue = "Old Description",
                newValue = newProductDescription,
            )
        }

        val jobRun = faireProductContentChangedJobHandler.handle(
            job = buildJob(changeSet),
        )

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(jobRun.message).isEqualTo("Updated product $productToken content on Faire.")

        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id, includeDeleted = true)
        assertThat(faireProducts).hasSize(1)
        assertThat(faireProducts.single().description).isEqualTo(newProductDescription)
    }

    @Test
    fun `can wipe a Faire description when Shopify description is wiped`() {
        brandsPosTester.enableContentSyncFields(pushDescriptions = true)
        val nullProductDescription = null
        setPosProductDescription(nullProductDescription)

        val changeSet = MutableChangeSet().apply {
            this += PropertyChange.Scalar(
                DbPosProduct::description,
                oldValue = "Old Description",
                newValue = nullProductDescription,
            )
        }

        val jobRun = faireProductContentChangedJobHandler.handle(
            job = buildJob(changeSet),
        )

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(jobRun.message).isEqualTo("Updated product $productToken content on Faire.")

        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id, includeDeleted = true)
        assertThat(faireProducts).hasSize(1)
        assertThat(faireProducts.single().description).isEqualTo("")
    }

    @Test
    fun `pos product description is converts html to text`() {
        brandsPosTester.enableContentSyncFields(pushDescriptions = true)
        val htmlDescription = """
         <h1>Heading 1</h1>
         <p> some paragraph. blaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaah <p>
         <table>
           <tr>
             <td> cell 1 </td>
             <td> cell 2 </td>
           </tr>
         </table>
        """.trimIndent()
        setPosProductDescription(htmlDescription)

        val changeSet = MutableChangeSet().apply {
            this += PropertyChange.Scalar(
                DbPosProduct::description,
                oldValue = "Old Product Description",
                newValue = htmlDescription,
            )
        }

        val jobRun = faireProductContentChangedJobHandler.handle(
            job = buildJob(changeSet),
        )

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(jobRun.message).isEqualTo("Updated product $productToken content on Faire.")

        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id, includeDeleted = true)
        assertThat(faireProducts).hasSize(1)
        assertThat(faireProducts.single().description).isEqualTo(
            "Heading 1\n\n some paragraph. blaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaah \n\n\n\n " +
                "cell 1  cell 2 ",
        )
    }

    @Test
    fun `can complete job for both name and description change`() {
        brandsPosTester.enableContentSyncFields(pushNames = true, pushDescriptions = true)
        val newProductName = "New Product Name"
        val newProductDescription = "New Description"
        setPosProductName(newProductName)
        setPosProductDescription(newProductDescription)

        val changeSet = MutableChangeSet().apply {
            this += PropertyChange.Scalar(
                DbPosProduct::name,
                oldValue = "Old Product Name",
                newValue = newProductName,
            )
            this += PropertyChange.Scalar(
                DbPosProduct::description,
                oldValue = "Old Description",
                newValue = newProductDescription,
            )
        }

        val jobRun = faireProductContentChangedJobHandler.handle(
            job = buildJob(changeSet),
        )

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(jobRun.message).isEqualTo("Updated product $productToken content on Faire.")

        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id, includeDeleted = true)
        assertThat(faireProducts).hasSize(1)
        with(faireProducts.single()) {
            assertThat(name).isEqualTo(newProductName)
            assertThat(description).isEqualTo(newProductDescription)
        }
    }

    @Test
    fun `job pushes all content when pushAllContent is true`() {
        brandsPosTester.enableAllContentSyncFields()
        val originalProductName = shopifyProduct.title
        val originalProductDescription = shopifyProduct.bodyHtml

        val newProductName = "Updated Product Name on Faire"
        val newProductDescription = "Updated Product Description on Faire"

        // Modify the product content on Faire but not on Shopify
        serviceEventFixture.updateProduct(productToken) { event ->
            event.copy(
                name = newProductName,
                description = newProductDescription,
            )
        }

        val faireProductsBeforePush = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProductsBeforePush).hasSize(1)
        with(faireProductsBeforePush.single()) {
            assertThat(name).isEqualTo(newProductName)
            assertThat(description).isEqualTo(newProductDescription)
        }

        // Push all Shopify content to Faire
        val jobRun = faireProductContentChangedJobHandler.handle(
            job = FaireProductContentChangedJob(
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                posProductId = posProductId,
                changeSet = null,
                pushAllContent = true,
            ),
        )

        // Verify the modification
        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(jobRun.message).isEqualTo("Updated product $productToken content on Faire.")

        val faireProductsAfterPush = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProductsAfterPush).hasSize(1)
        with(faireProductsAfterPush.single()) {
            assertThat(name).isEqualTo(originalProductName)
            assertThat(description).isEqualTo(originalProductDescription)
        }
    }

    @Test
    fun `can sync SKU changes from Shopify to Faire`() {
        brandsPosTester.enableContentSyncFields(pushSku = true)
        val newSku = "NEW-SKU-123"

        // Update the Shopify product variant with new SKU
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                shopifyProduct.copy(
                    variants = shopifyProduct.variants.map { variant ->
                        variant.copy(sku = newSku)
                    },
                ),
            )
        }

        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProducts.single().options).hasSize(1)
        assertThat(faireProducts.single().options.single().sku).isEqualTo(newSku)
    }

    @Test
    fun `removing SKU from Shopify will remove SKU on Faire`() {
        brandsPosTester.enableContentSyncFields(pushSku = true)
        val initialFaireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        assertThat(initialFaireProduct.options.single().sku).isNull()

        // Update the Shopify product variant with new SKU
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                shopifyProduct.copy(
                    variants = shopifyProduct.variants.map { variant ->
                        variant.copy(sku = "ABC-123")
                    },
                ),
            )
        }

        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProducts.single().options).hasSize(1)
        assertThat(faireProducts.single().options.single().sku).isEqualTo("ABC-123")

        // Remove the SKU
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                shopifyProduct.copy(
                    variants = shopifyProduct.variants.map { variant ->
                        variant.copy(sku = null)
                    },
                ),
            )
        }

        val faireProductsWithNullSku = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProductsWithNullSku.single().options).hasSize(1)
        assertThat(faireProductsWithNullSku.single().options.single().sku).isNull()
    }

    @Test
    fun `can sync GTIN (UPC) changes from Shopify to Faire`() {
        brandsPosTester.enableContentSyncFields(pushUpc = true)
        val newUpc = "123456789012"

        // Update the Shopify product variant with new UPC
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                shopifyProduct.copy(
                    variants = shopifyProduct.variants.map { variant ->
                        variant.copy(barcode = newUpc)
                    },
                ),
            )
        }

        // Verify the UPC was synced to Faire as GTIN
        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProducts.single().options).hasSize(1)
        assertThat(faireProducts.single().options.single().gtin).isEqualTo(newUpc)
    }

    @Test
    fun `an invalid GTIN (UPC) will not block syncing other changes from Shopify to Faire`() {
        brandsPosTester.enableContentSyncFields(pushSku = true, pushUpc = true)
        val invalidGtin = "123"
        val newSku = "NEW-SKU-123"
        assertThatThrownBy { GlobalTradeItemNumber.createOrThrow(invalidGtin) }
            .isInstanceOf(GlobalTradeItemNumber.GTINValidationException::class.java)
            .hasMessageContaining("Invalid GTIN code: [$invalidGtin]")

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                shopifyProduct.copy(
                    variants = shopifyProduct.variants.map { variant ->
                        variant.copy(
                            barcode = invalidGtin,
                            sku = newSku,
                        )
                    },
                ),
            )
        }

        // Verify the SKU was synced to Faire, but the invalid GTIN was not
        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProducts.single().options).hasSize(1)
        with(faireProducts.single().options.single()) {
            assertThat(gtin).isNotEqualTo(invalidGtin)
            assertThat(sku).isEqualTo(newSku)
        }
    }

    @Test
    fun `removing GTIN (UPC) from Shopify will remove it on Faire`() {
        brandsPosTester.enableContentSyncFields(pushUpc = true)
        val newUpc = "123456789012"

        // Set GTIN to be non-null
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                shopifyProduct.copy(
                    variants = shopifyProduct.variants.map { variant ->
                        variant.copy(barcode = newUpc)
                    },
                ),
            )
        }

        // Verify the UPC was synced to Faire as GTIN
        val faireProductsWithGtin = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProductsWithGtin.single().options).hasSize(1)
        assertThat(faireProductsWithGtin.single().options.single().gtin).isEqualTo(newUpc)

        // Update the Shopify product variant to have a null UPC
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                shopifyProduct.copy(
                    variants = shopifyProduct.variants.map { variant ->
                        variant.copy(barcode = null)
                    },
                ),
            )
        }

        // Verify the null UPC was synced to Faire as GTIN
        val faireProductsWithoutGtin = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProductsWithoutGtin.single().options).hasSize(1)
        assertThat(faireProductsWithoutGtin.single().options.single().gtin).isNull()
    }

    @Test
    fun `can sync weight changes from Shopify to Faire`() {
        brandsPosTester.enableContentSyncFields(pushWeight = true)
        val newWeight = 2.5

        // Update the Shopify product variant with new weight
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                shopifyProduct.copy(
                    variants = shopifyProduct.variants.map { variant ->
                        variant.copy(
                            weight = newWeight,
                            weightUnit = "kg",
                        )
                    },
                ),
            )
        }

        // Verify the weight was synced to Faire
        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProducts.single().options).hasSize(1)
        with(faireProducts.single().options.single()) {
            assertThat(weight).isEqualTo(newWeight)
            assertThat(massUnit).isEqualTo(MassUnit.KILOGRAMS)
        }
    }

    @Test
    fun `can sync tariff code (harmonized system code) changes from Shopify to Faire`() {
        brandsPosTester.enableContentSyncFields(pushHarmonizedSystemCode = true)
        val tariffCode = "123456"

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateInventoryItem(
                UpdateShopifyInventoryItemRequest(
                    ShopifyInventoryItem(
                        id = shopifyProduct.variants.first().inventoryItemId,
                        requiresShipping = false,
                        harmonizedSystemCode = tariffCode,
                    ),
                ),
            )
        }
        brandsPosTester.runShopifyProductPullTasks()

        // Verify the harmonized system code was synced to Faire as the tariff code
        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProducts.single().options).hasSize(1)
        assertThat(faireProducts.single().options.single().tariffCode).isEqualTo(tariffCode)
    }

    @Test
    fun `removing tariff code (harmonized system code) from Shopify will not be reflected on Faire`() {
        brandsPosTester.enableContentSyncFields(pushHarmonizedSystemCode = true)
        val tariffCode = "123456"

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateInventoryItem(
                UpdateShopifyInventoryItemRequest(
                    ShopifyInventoryItem(
                        id = shopifyProduct.variants.first().inventoryItemId,
                        requiresShipping = false,
                        harmonizedSystemCode = tariffCode,
                    ),
                ),
            )
        }
        brandsPosTester.runShopifyProductPullTasks()

        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProducts.single().options).hasSize(1)
        assertThat(faireProducts.single().options.single().tariffCode).isEqualTo(tariffCode)

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateInventoryItem(
                UpdateShopifyInventoryItemRequest(
                    ShopifyInventoryItem(
                        id = shopifyProduct.variants.first().inventoryItemId,
                        requiresShipping = false,
                        harmonizedSystemCode = null,
                    ),
                ),
            )
        }
        clock.advance(1, TimeUnit.MINUTES)
        brandsPosTester.runShopifyProductPullTasks()

        val faireProductAfterSettingCodeToNull = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProductAfterSettingCodeToNull.single().options).hasSize(1)
        assertThat(faireProductAfterSettingCodeToNull.single().options.single().tariffCode).isEqualTo(tariffCode)
    }

    @Test
    fun `can sync multiple option fields simultaneously from Shopify to Faire`() {
        brandsPosTester.enableContentSyncFields(pushSku = true, pushUpc = true, pushWeight = true)
        val newSku = "MULTI-SKU-456"
        val newUpc = "987654321098"
        val newWeight = 2.5

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                shopifyProduct.copy(
                    variants = shopifyProduct.variants.map { variant ->
                        variant.copy(
                            sku = newSku,
                            barcode = newUpc,
                            weight = newWeight,
                            weightUnit = "kg",
                        )
                    },
                ),
            )
        }

        // Verify all fields were synced to Faire
        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProducts).hasSize(1)
        assertThat(faireProducts.single().options).hasSize(1)
        with(faireProducts.single().options.single()) {
            assertThat(sku).isEqualTo(newSku)
            assertThat(weight).isEqualTo(newWeight)
            assertThat(gtin).isEqualTo(newUpc)
            assertThat(massUnit).isEqualTo(MassUnit.KILOGRAMS)
        }
    }

    @Test
    fun `can sync option level fields for product with multiple variants`() {
        brandsPosTester.enableContentSyncFields(pushSku = true, pushUpc = true, pushWeight = true)
        val (multiVariantShopifyProduct, _) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 3,
            shopifyProductMutator = { product ->
                product.copy(
                    variants = product.variants.mapIndexed { index, variant ->
                        variant.copy(inventoryItemId = variant.inventoryItemId ?: (product.id!! * 1000 + index + 1))
                    },
                )
            },
        )

        val faireProductsBeforeUpdate = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProductsBeforeUpdate).hasSize(2)
        assertThat(faireProductsBeforeUpdate.singleOrNull { it.options.size == 3 }).isNotNull()

        // Update different option-level fields on different variants
        val newSku = "UPDATED-SKU-123"
        val newUpc = "123456789012"
        val newWeight = 3.5
        val updatedVariants = multiVariantShopifyProduct.variants.mapIndexed { index, variant ->
            when (index) {
                0 -> variant.copy(sku = newSku) // Update SKU on first variant
                1 -> variant.copy(barcode = newUpc) // Update UPC on second variant
                2 -> variant.copy(weight = newWeight, weightUnit = "kg") // Update weight on third variant
                else -> variant
            }
        }

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                multiVariantShopifyProduct.copy(variants = updatedVariants),
            )
        }

        // Verify that all option-level changes were synced correctly to Faire
        val faireProductsAfterUpdate = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        val updatedMultiVariantFaireProduct = faireProductsAfterUpdate.single { it.options.size == 3 }
        assertThat(updatedMultiVariantFaireProduct.options).hasSize(3)
        val options = updatedMultiVariantFaireProduct.options

        val firstOption = options.single { it.name == multiVariantShopifyProduct.variants[0].option1 }
        assertThat(firstOption.sku).isEqualTo(newSku)

        val secondOption = options.single { it.name == multiVariantShopifyProduct.variants[1].option1 }
        assertThat(secondOption.gtin).isEqualTo(newUpc)

        val thirdOption = options.single { it.name == multiVariantShopifyProduct.variants[2].option1 }
        with(thirdOption) {
            assertThat(weight).isEqualTo(newWeight)
            assertThat(massUnit).isEqualTo(MassUnit.KILOGRAMS)
        }
    }

    @Test
    fun `setting the weight unit to null will remove weight in Faire`() {
        brandsPosTester.enableContentSyncFields(pushWeight = true)
        val initialFaireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(initialFaireProducts).hasSize(1)
        assertThat(initialFaireProducts.single().options).hasSize(1)
        with(initialFaireProducts.single().options.single()) {
            assertThat(massUnit).isEqualTo(MassUnit.GRAMS)
            assertThat(weight).isEqualTo(420.0)
        }

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                shopifyProduct.copy(
                    variants = shopifyProduct.variants.map { variant ->
                        variant.copy(
                            weightUnit = null,
                        )
                    },
                ),
                enrich = false,
            )
        }

        // Verify null weight unit results in null measurements on Faire
        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProducts).hasSize(1)
        assertThat(faireProducts.single().options).hasSize(1)
        with(faireProducts.single().options.single()) {
            assertThat(massUnit).isNull()
            assertThat(weight).isNull()
        }
    }

    @Test
    fun `Removing weight value on Shopify will remove weight on Faire`() {
        brandsPosTester.enableContentSyncFields(pushWeight = true)
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            val updatedProduct = shopifyProduct.copy(
                variants = shopifyProduct.variants.map { variant ->
                    variant.copy(
                        weight = null,
                    )
                },
            )
            shopifyClient.updateProduct(
                product = updatedProduct,
                enrich = false,
            )
        }

        // Verify zero weight results in null measurements on Faire
        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProducts).hasSize(1)
        assertThat(faireProducts.single().options).hasSize(1)
        with(faireProducts.single().options.single()) {
            assertThat(weight).isNull()
            assertThat(massUnit).isNull()
        }
    }

    @Test
    fun `Setting weight to zero on Shopify removes the weight on Faire`() {
        brandsPosTester.enableContentSyncFields(pushWeight = true)
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                shopifyProduct.copy(
                    variants = shopifyProduct.variants.map { variant ->
                        variant.copy(
                            weight = 0.0,
                        )
                    },
                ),
            )
        }

        // Verify zero weight results in null measurements on Faire
        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProducts).hasSize(1)
        assertThat(faireProducts.single().options).hasSize(1)
        with(faireProducts.single().options.single()) {
            assertThat(weight).isNull()
            assertThat(massUnit).isNull()
        }
    }

    @Test
    fun `mass conversion handles zero and non-zero values correctly`() {
        brandsPosTester.enableContentSyncFields(pushWeight = true)
        // First, set a non-zero mass value to verify it syncs properly
        val nonZeroMass = 1.5
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                shopifyProduct.copy(
                    variants = shopifyProduct.variants.map { variant ->
                        variant.copy(
                            weight = nonZeroMass,
                            weightUnit = "kg",
                        )
                    },
                ),
            )
        }

        // Verify non-zero mass syncs properly
        val faireProductsWithNonZeroMass = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProductsWithNonZeroMass).hasSize(1)
        with(faireProductsWithNonZeroMass.single().options.single()) {
            assertThat(weight).isEqualTo(nonZeroMass)
            assertThat(massUnit).isEqualTo(MassUnit.KILOGRAMS)
        }

        // Now set mass to exactly 0.0 to verify it converts to null
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                shopifyProduct.copy(
                    variants = shopifyProduct.variants.map { variant ->
                        variant.copy(
                            weight = 0.0,
                            weightUnit = "kg", // Keep unit but set weight to 0.0
                        )
                    },
                ),
            )
        }

        // Verify 0.0 mass results in null weight and null massUnit on Faire
        val faireProductsWithZeroMass = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProductsWithZeroMass).hasSize(1)
        with(faireProductsWithZeroMass.single().options.single()) {
            assertThat(weight).isNull()
            assertThat(massUnit).isNull()
        }
    }

    @Test
    fun `can sync country of origin changes from Shopify to Faire product level`() {
        brandsPosTester.enableContentSyncFields(pushCountryOfOrigin = true)
        val countryOfOrigin = Country.USA

        // Update the Shopify inventory item with new country of origin
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateInventoryItem(
                UpdateShopifyInventoryItemRequest(
                    ShopifyInventoryItem(
                        id = shopifyProduct.variants.first().inventoryItemId,
                        countryCodeOfOrigin = countryOfOrigin.iso3166alpha2.toString(),
                    ),
                ),
            )
        }
        brandsPosTester.runShopifyProductPullTasks()

        // Verify the country of origin was synced to Faire product level
        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProducts.single().madeInCountry).isEqualTo(countryOfOrigin.iso3166alpha3)
    }

    @Test
    fun `can sync country of origin from multiple variants with same origin`() {
        brandsPosTester.enableContentSyncFields(pushCountryOfOrigin = true)
        val (multiVariantShopifyProduct, _) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 2,
            shopifyProductMutator = { product ->
                product.copy(
                    variants = product.variants.mapIndexed { index, variant ->
                        variant.copy(inventoryItemId = variant.inventoryItemId ?: (product.id!! * 1000 + index + 1))
                    },
                )
            },
        )

        val countryOfOrigin = Country.CAN
        // Update inventory items for all variants with same country of origin
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            multiVariantShopifyProduct.variants.forEach { variant ->
                shopifyClient.updateInventoryItem(
                    UpdateShopifyInventoryItemRequest(
                        ShopifyInventoryItem(
                            id = variant.inventoryItemId,
                            countryCodeOfOrigin = countryOfOrigin.iso3166alpha2.toString(),
                        ),
                    ),
                )
            }
        }
        brandsPosTester.runShopifyProductPullTasks()

        // Verify all variants with same country results in product-level madeInCountry
        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        val multiVariantFaireProduct = faireProducts.single { it.options.size == 2 }
        assertThat(multiVariantFaireProduct.madeInCountry).isEqualTo(countryOfOrigin.iso3166alpha3)
    }

    @Test
    fun `different countries of origin across variants results in null product madeInCountry`() {
        brandsPosTester.enableContentSyncFields(pushCountryOfOrigin = true)
        val (multiVariantShopifyProduct, _) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 2,
            shopifyProductMutator = { product ->
                product.copy(
                    variants = product.variants.mapIndexed { index, variant ->
                        variant.copy(inventoryItemId = variant.inventoryItemId ?: (product.id!! * 1000 + index + 1))
                    },
                )
            },
        )

        // Set different countries for different variants
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            multiVariantShopifyProduct.variants.forEachIndexed { index, variant ->
                val countryCode = when (index) {
                    0 -> Country.USA
                    1 -> Country.CAN
                    else -> null
                }
                if (countryCode != null) {
                    shopifyClient.updateInventoryItem(
                        UpdateShopifyInventoryItemRequest(
                            ShopifyInventoryItem(
                                id = variant.inventoryItemId,
                                countryCodeOfOrigin = countryCode.iso3166alpha2.toString(),
                            ),
                        ),
                    )
                }
            }
        }
        brandsPosTester.runShopifyProductPullTasks()

        // Verify conflicting countries result in null madeInCountry
        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        val multiVariantFaireProduct = faireProducts.single { it.options.size == 2 }
        assertThat(multiVariantFaireProduct.madeInCountry).isNull()
    }

    @Test
    fun `removing country of origin from Shopify will remove it from Faire`() {
        brandsPosTester.enableContentSyncFields(pushCountryOfOrigin = true)
        val initialCountryOfOrigin = Country.USA

        // Set initial country of origin
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateInventoryItem(
                UpdateShopifyInventoryItemRequest(
                    ShopifyInventoryItem(
                        id = shopifyProduct.variants.first().inventoryItemId,
                        countryCodeOfOrigin = initialCountryOfOrigin.iso3166alpha2.toString(),
                    ),
                ),
            )
        }
        brandsPosTester.runShopifyProductPullTasks()

        val faireProductsWithCountry = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProductsWithCountry.single().madeInCountry).isEqualTo(initialCountryOfOrigin.iso3166alpha3)

        // Remove the country of origin
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateInventoryItem(
                UpdateShopifyInventoryItemRequest(
                    ShopifyInventoryItem(
                        id = shopifyProduct.variants.first().inventoryItemId,
                        countryCodeOfOrigin = null,
                    ),
                ),
            )
        }
        brandsPosTester.runShopifyProductPullTasks()

        val faireProductsWithoutCountry = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProductsWithoutCountry.single().madeInCountry).isNull()
    }

    @Test
    fun `country of origin syncing works together with other option-level changes`() {
        brandsPosTester.enableContentSyncFields(pushSku = true, pushCountryOfOrigin = true)
        val newSku = "MULTI-SKU-789"
        val newCountryOfOrigin = Country.MEX

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            // Update SKU on the variant
            shopifyClient.updateProduct(
                shopifyProduct.copy(
                    variants = shopifyProduct.variants.map { variant ->
                        variant.copy(sku = newSku)
                    },
                ),
            )

            // Update country of origin on the inventory item
            shopifyClient.updateInventoryItem(
                UpdateShopifyInventoryItemRequest(
                    ShopifyInventoryItem(
                        id = shopifyProduct.variants.first().inventoryItemId,
                        countryCodeOfOrigin = newCountryOfOrigin.iso3166alpha2.toString(),
                    ),
                ),
            )
        }
        brandsPosTester.runShopifyProductPullTasks()

        // Verify both SKU and country of origin were synced correctly
        val faireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProducts).hasSize(1)
        with(faireProducts.single()) {
            assertThat(madeInCountry).isEqualTo(newCountryOfOrigin.iso3166alpha3)
            assertThat(options.single().sku).isEqualTo(newSku)
        }
    }

    @Test
    fun `only options with content sync relevant changes are included in update request`() {
        brandsPosTester.enableContentSyncFields(pushWeight = true)
        val (multiVariantProduct, _) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 3,
            shopifyProductMutator = { product ->
                product.copy(
                    variants = product.variants.mapIndexed { index, variant ->
                        variant.copy(inventoryItemId = variant.inventoryItemId ?: (product.id!! * 1000 + index + 1))
                    },
                )
            },
        )

        val faireProductsBeforeUpdate = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProductsBeforeUpdate).hasSize(2)
        val multiVariantFaireProduct = faireProductsBeforeUpdate.singleOrNull { it.options.size == 3 }
        val thirdVariantOptionName = multiVariantProduct.variants[2].option1
        val thirdOptionToken = multiVariantFaireProduct?.options?.single { it.name == thirdVariantOptionName }?.token

        // Clear any previous update requests
        catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)

        val updatedProduct = multiVariantProduct.copy(
            variants = multiVariantProduct.variants.mapIndexed { index, variant ->
                when (index) {
                    0 -> variant // No changes to first variant
                    1 -> variant.copy(price = "25.00") // Price change on second variant
                    2 -> variant.copy(weight = 2.5, weightUnit = "kg") // Weight change on third variant
                    else -> variant
                }
            },
        )

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(updatedProduct)
        }

        // Verify that only the option with measurements change is included in the update request
        val updateRequest = takeLastUpdateProductRequest()
        assertThat(updateRequest.product!!.options).hasSize(1)

        with(updateRequest.product!!.options.single()) {
            assertThat(token).isEqualTo(thirdOptionToken)
            assertThat(updateMask!!.paths).containsExactly("measurements")
        }
    }

    private fun takeLastUpdateProductRequest(): UpdateProductRequest {
        val requests = catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
        assertThat(requests).isNotEmpty()
        return requests.last()
    }

    private fun setupSingleProduct(): ShopifyProductData {
        val shopifyProduct = shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(
                id = 123,
                variantUpdatedAt = clock.currentInstant().toString(),
            ),
            enrich = true,
        )

        // Create product on Faire via CreateFaireBrandProductJobHandler
        brandsPosTester.runShopifyProductPullTasks()

        val faireInternalProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        val productToken = faireInternalProducts.single().token!!.toToken<PRODUCT>()
        val posProductId = transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = session.createYawnCriteria(DbPosProductTable) { posProduct ->
                addEq(posProduct.pos_link, brandsPosTester.posLinkId!!)
            }.uniqueResult()!!

            dbPosProduct.id
        }
        return ShopifyProductData(
            shopifyProduct = shopifyProduct,
            productToken = productToken,
            posProductId = posProductId,
        )
    }

    private fun buildJob(
        changeSet: ChangeSet = buildProductNameChangeSet(),
    ): FaireProductContentChangedJob {
        return FaireProductContentChangedJob(
            brandLinkToken = brandsPosTester.brandLinkToken!!,
            posProductId = posProductId,
            changeSet = changeSet,
        )
    }

    private fun buildProductNameChangeSet(): ChangeSet {
        return MutableChangeSet().apply {
            this += PropertyChange.Scalar(
                DbPosProduct::name,
                oldValue = "Old Product Name",
                newValue = "New Product Name",
            )
        }
    }

    private fun setPosProductName(newName: String) {
        transactor.callPrimary { session ->
            val dbPosProduct = PosProductQueries.findById(session, posProductId)
            dbPosProduct.name = newName
            session.update(dbPosProduct)
        }
    }

    private fun setPosProductDescription(newDescription: String?) {
        transactor.callPrimary { session ->
            val dbPosProduct = PosProductQueries.findById(session, posProductId)
            dbPosProduct.description = newDescription
            session.update(dbPosProduct)
        }
    }

    private data class ShopifyProductData(
        val shopifyProduct: ShopifyProduct,
        val productToken: Token<PRODUCT>,
        val posProductId: Id<DbPosProduct>,
    )
}
