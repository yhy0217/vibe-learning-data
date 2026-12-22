package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.api.isInstanceOf
import com.faire.catalogs.client.FakeCatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.cluster.lock.FakeRefreshableGlobalLock
import com.faire.cluster.lock.LockAcquisitionResult
import com.faire.cluster.lock.RefreshableGlobalLock
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.jobqueue.JobLocker
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.load
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.shopify.ShopifyImage
import com.faire.proto.shopify.ShopifyProductOption
import com.faire.retailers.internal_service.InternalProduct
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopifyVariantImportBatchingSetting.ENABLE_SHOPIFY_VARIANT_IMPORT_BATCHING_261202
import com.faire.settings.ShopifyVariantImportBatchingSetting.SHOPIFY_VARIANT_IMPORT_MAX_NEW_OPTIONS_PER_REQUEST
import com.faire.shop_integration.BrandMatchRequest.BrandMatch
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.CoreShopIntegrationSetting.ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.addVariants
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductImagesChangedJob
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandPosProductOptionImporter.ImportResult
import com.faire.shop_integration.faire.brand.sync.variant_import.metrics.VariantImportPartialImportMetric
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.preorder_sync.DbPreorderSyncClassifiedProductOptionTable
import com.faire.shop_integration.link.brand.preorder_sync.PreorderMissingShipWindowHandling
import com.faire.shop_integration.link.brand.preorder_sync.PreorderOrderDeadline
import com.faire.shop_integration.link.brand.preorder_sync.PreorderProductSyncMode
import com.faire.shop_integration.link.brand.preorder_sync.PreorderSignalSource
import com.faire.shop_integration.link.brand.preorder_sync.PushPreorderFieldsToFaireJob
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.brands_shopify.PreorderSyncSettingSeeder
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Named
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.util.concurrent.TimeUnit

private const val UPDATE_PRODUCT_ERROR_LOG_MESSAGE = "Failed to sync product VARIANT_IMPORT to Faire"

@ExtendWith(TestMetricsExtension::class)
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class BrandPosProductOptionImporterBatchingComponentTest {
    @MiskTestModule
    val module = Modules.override(TestBrandsShopifyModule()).with(
        object : KAbstractModule() {
            override fun configure() {
                bind<RefreshableGlobalLock>().to<FakeRefreshableGlobalLock>()
            }

            @Provides
            @Named("brandPosProductOptionImportEnableListeners")
            fun provideEnableListeners(): Boolean = false
        },
    )

    @Inject
    private lateinit var brandPosProductOptionImporter: BrandPosProductOptionImporter

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var catalogsRPCServiceClient: FakeCatalogsRPCServiceClient

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var refreshableGlobalLock: FakeRefreshableGlobalLock

    @Inject
    private lateinit var preorderSyncSettingSeeder: PreorderSyncSettingSeeder

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandsPosTester: BrandsPosTester

    private lateinit var brandLinkToken: Token<TokenType.RETAILER_POS_BRAND_LINK>

    private lateinit var brandLinkId: Id<DbBrandLink>

    private lateinit var brandToken: Token<TokenType.BRAND>

    @BeforeEach
    fun setUp() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandLinkToken = brandsPosTester.brandLinkToken!!
        brandLinkId = brandsPosTester.getBrandLinkId()
        brandToken = brandsPosTester.brandToken
    }

    @Test
    fun `when batching is on and another import holds the product lock, returns lock unavailable without importing`() {
        val (posProductId, unmatchedOptionIds) = createValidPosProduct(unmatchedOptionsCount = 3)

        val result = holdingImportLock(posProductId) { runImport(posProductId) }

        assertThat(result).isInstanceOf<ImportResult.LockUnavailable>()
        assertThat(unmatchedOptionIds).allSatisfy { assertThat(hasPosProductOptionBeenImportedToFaire(it)).isFalse() }
    }

    @Test
    fun `when batching is off, imports without taking the product lock`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_VARIANT_IMPORT_BATCHING_261202, false)
        val (posProductId, unmatchedOptionIds) = createValidPosProduct(unmatchedOptionsCount = 3)

        val result = holdingImportLock(posProductId) { runImport(posProductId) }

        assertThat(result).isInstanceOf<ImportResult.Imported>()
        assertThat(unmatchedOptionIds).allSatisfy { assertThat(hasPosProductOptionBeenImportedToFaire(it)).isTrue() }
    }

    @Test
    fun `when new options fit in one request, sends a single request with every create and update`() {
        val (posProductId, _) = createValidPosProduct(matchedOptionsCount = 2, unmatchedOptionsCount = 3)

        catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
        val result = runImport(posProductId)

        assertThat(result).isInstanceOf<ImportResult.Imported>()
        val updateProductRequest = catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct).single()
        assertThat(newOptions(updateProductRequest)).hasSize(3)
        assertThat(updatedOptions(updateProductRequest)).hasSize(2)
    }

    @Test
    fun `when batching is disabled, sends a single request even above the limit`() {
        settingsMutator.writeSingleValue(SHOPIFY_VARIANT_IMPORT_MAX_NEW_OPTIONS_PER_REQUEST, 2)
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_VARIANT_IMPORT_BATCHING_261202, false)
        val (posProductId, _) = createValidPosProduct(unmatchedOptionsCount = 5)

        catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
        val result = runImport(posProductId)

        assertThat(result).isInstanceOf<ImportResult.Imported>()
        val updateProductRequest = catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct).single()
        assertThat(newOptions(updateProductRequest)).hasSize(5)
    }

    @Test
    fun `when an import adds an axis above the limit, existing options get the axis before new options are created`() {
        settingsMutator.writeSingleValue(SHOPIFY_VARIANT_IMPORT_MAX_NEW_OPTIONS_PER_REQUEST, 2)
        val (posProductId, _) = createValidPosProduct(matchedOptionsCount = 2, unmatchedOptionsCount = 3)
        val matchedFaireOptionTokens = getMatchedFaireOptionTokensForPosProduct(posProductId).map { it.id }
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            brandShopifyIntegrationTestHelper.addNewVariationToPosProductOptions(
                getExternalId(posProductId),
                variationName = "Size",
                variationValue = "Small",
            )
        }

        catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
        val result = runImport(posProductId)

        assertThat(result).isInstanceOf<ImportResult.Imported>()
        val updateProductRequests = catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
        assertThat(updateProductRequests.map { newOptions(it).size }).containsExactly(0, 2, 1)
        assertThat(updatedOptions(updateProductRequests.first()).map { it.token })
            .containsExactlyInAnyOrderElementsOf(matchedFaireOptionTokens)
        assertThat(updatedOptions(updateProductRequests.first())).allSatisfy { update ->
            assertThat(update.variations.map { it.name }).containsExactlyInAnyOrder("Color", "Size")
        }
        assertThat(updateProductRequests.drop(1).flatMap { updatedOptions(it) }).isEmpty()
        assertThat(getFaireProduct().options).hasSize(5).allSatisfy { option ->
            assertThat(option.variations.map { it.name }).containsExactlyInAnyOrder("Color", "Size")
        }
    }

    @Test
    fun `when a renamed value is reused by a new option, the rename is sent before the new option`() {
        settingsMutator.writeSingleValue(SHOPIFY_VARIANT_IMPORT_MAX_NEW_OPTIONS_PER_REQUEST, 1)
        val (posProductId, _) = createValidPosProduct(matchedOptionsCount = 1)
        val matchedFaireOptionToken = getMatchedFaireOptionTokensForPosProduct(posProductId).single().id
        val shopifyProduct = shopifyClient.getProductById(getExternalId(posProductId))!!
        val existingVariant = shopifyProduct.variants.single()
        val originalColor = existingVariant.option1!!
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                shopifyProduct.copy(
                    options = listOf(
                        ShopifyProductOption(name = "Color", values = listOf("Navy", originalColor, "Green"), position = 1),
                    ),
                    variants = listOf(
                        existingVariant.copy(title = "Navy", option1 = "Navy"),
                        existingVariant.copy(id = null, title = originalColor, option1 = originalColor, sku = "sku-reused"),
                        existingVariant.copy(id = null, title = "Green", option1 = "Green", sku = "sku-green"),
                    ),
                ),
            )
        }

        catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
        val result = runImport(posProductId)

        assertThat(result).isInstanceOf<ImportResult.Imported>()
        val updateProductRequests = catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
        assertThat(updateProductRequests.map { newOptions(it).size }).containsExactly(0, 1, 1)
        val rename = updatedOptions(updateProductRequests.first()).single()
        assertThat(rename.token).isEqualTo(matchedFaireOptionToken)
        assertThat(rename.variations.map { it.value_ }).containsExactly("Navy")
        assertThat(getFaireProduct().options.map { option -> option.variations.single().value_ })
            .containsExactlyInAnyOrder("Navy", originalColor, "Green")
    }

    @Test
    fun `when a batch fails, earlier batches stay matched and a retry imports the rest without duplicates`() {
        settingsMutator.writeSingleValue(SHOPIFY_VARIANT_IMPORT_MAX_NEW_OPTIONS_PER_REQUEST, 2)
        val (posProductId, unmatchedOptionIds) = createValidPosProduct(unmatchedOptionsCount = 5)
        brandFaireInternalClient.productUpdateApiFailureExceptionQueue.addAll(listOf(null, null, networkTimeout()))

        val failedResult = runImport(posProductId)

        assertThat(failedResult).isInstanceOf<ImportResult.Failed>()
        assertThat((failedResult as ImportResult.Failed).retriable).isTrue()
        assertThat(getMatchedFaireOptionTokensForPosProduct(posProductId)).hasSize(3)

        val retriedResult = runImport(posProductId)

        assertThat(retriedResult).isInstanceOf<ImportResult.Imported>()
        val faireOptions = getFaireProduct().options
        assertThat(faireOptions).hasSize(6)
        assertThat(faireOptions.map { it.name }).doesNotHaveDuplicates()
        assertThat(getMatchedFaireOptionTokensForPosProduct(posProductId)).hasSize(6)
        assertThat(unmatchedOptionIds).allSatisfy { assertThat(hasPosProductOptionBeenImportedToFaire(it)).isTrue() }
    }

    @Test
    fun `when a later batch fails after an earlier batch was applied, counts a partial import`() {
        settingsMutator.writeSingleValue(SHOPIFY_VARIANT_IMPORT_MAX_NEW_OPTIONS_PER_REQUEST, 2)
        val (posProductId, _) = createValidPosProduct(unmatchedOptionsCount = 5)
        brandFaireInternalClient.productUpdateApiFailureExceptionQueue.addAll(listOf(null, null, networkTimeout()))

        val result = runImport(posProductId)

        assertThat(result).isInstanceOf<ImportResult.Failed>()
        assertThatMetric(VariantImportPartialImportMetric)
            .withLabels(
                VariantImportPartialImportMetric.Labels.STOP_REASON withValue
                    VariantImportPartialImportMetric.StopReason.TRANSIENT_FAILURE,
            )
            .hasCountOf(1)
    }

    @Test
    fun `when a later batch gets an unexpected catalogs error, the import is retried and the retry imports the rest`() {
        settingsMutator.writeSingleValue(SHOPIFY_VARIANT_IMPORT_MAX_NEW_OPTIONS_PER_REQUEST, 2)
        val (posProductId, unmatchedOptionIds) = createValidPosProduct(unmatchedOptionsCount = 5)
        brandFaireInternalClient.productUpdateApiFailureExceptionQueue.addAll(
            listOf(null, null, unexpectedResponse(httpCode = 500)),
        )

        val failedResult = runImport(posProductId)

        assertThat(failedResult).isInstanceOf<ImportResult.Failed>()
        assertThat((failedResult as ImportResult.Failed).retriable).isTrue()
        assertThatMetric(VariantImportPartialImportMetric)
            .withLabels(
                VariantImportPartialImportMetric.Labels.STOP_REASON withValue
                    VariantImportPartialImportMetric.StopReason.TRANSIENT_FAILURE,
            )
            .hasCountOf(1)
        assertThat(TestErrorAppender.takeMessages()).containsExactly(UPDATE_PRODUCT_ERROR_LOG_MESSAGE)

        val retriedResult = runImport(posProductId)

        assertThat(retriedResult).isInstanceOf<ImportResult.Imported>()
        assertThat(getMatchedFaireOptionTokensForPosProduct(posProductId)).hasSize(6)
        assertThat(unmatchedOptionIds).allSatisfy { assertThat(hasPosProductOptionBeenImportedToFaire(it)).isTrue() }
    }

    @Test
    fun `when the first request gets an unexpected catalogs error, the import fails without a retry`() {
        settingsMutator.writeSingleValue(SHOPIFY_VARIANT_IMPORT_MAX_NEW_OPTIONS_PER_REQUEST, 2)
        val (posProductId, _) = createValidPosProduct(unmatchedOptionsCount = 5)
        brandFaireInternalClient.productUpdateApiFailureExceptionQueue.add(unexpectedResponse(httpCode = 500))

        val result = runImport(posProductId)

        assertThat(result).isInstanceOf<ImportResult.Failed>()
        assertThat((result as ImportResult.Failed).retriable).isFalse()
        assertThat(TestErrorAppender.takeMessages()).containsExactly(UPDATE_PRODUCT_ERROR_LOG_MESSAGE)
    }

    @Test
    fun `when a later batch gets an unexpected catalogs error that is not a 500, the import fails without a retry`() {
        settingsMutator.writeSingleValue(SHOPIFY_VARIANT_IMPORT_MAX_NEW_OPTIONS_PER_REQUEST, 2)
        val (posProductId, _) = createValidPosProduct(unmatchedOptionsCount = 5)
        brandFaireInternalClient.productUpdateApiFailureExceptionQueue.addAll(
            listOf(null, null, unexpectedResponse(httpCode = 400)),
        )

        val result = runImport(posProductId)

        assertThat(result).isInstanceOf<ImportResult.Failed>()
        assertThat((result as ImportResult.Failed).retriable).isFalse()
        assertThatMetric(VariantImportPartialImportMetric)
            .withLabels(
                VariantImportPartialImportMetric.Labels.STOP_REASON withValue
                    VariantImportPartialImportMetric.StopReason.ERROR,
            )
            .hasCountOf(1)
        assertThat(TestErrorAppender.takeMessages()).containsExactly(UPDATE_PRODUCT_ERROR_LOG_MESSAGE)
    }

    @Test
    fun `when a batched import promotes an option image, the request that creates that option sends it`() {
        brandsPosTester.enableContentSyncFields(pushImages = true)
        settingsMutator.writeSingleValue(SHOPIFY_VARIANT_IMPORT_MAX_NEW_OPTIONS_PER_REQUEST, 1)
        val imageUrl = "https://example.com/batched-option-image.jpg"
        val (posProductId, _) = createValidPosProduct(unmatchedOptionsCount = 3)
        addImagesToUnmatchedOptions(posProductId, listOf(imageUrl))
        jobPublisher.takePublishedJobs<FaireProductImagesChangedJob>()

        catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
        val result = runImport(posProductId)

        assertThat(result).isInstanceOf<ImportResult.Imported>()
        val variantImportRequests = catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
            .filter { it.product!!.variationMap != null }
        assertThat(variantImportRequests.map { newOptions(it).size }).containsExactly(0, 1, 1, 1)
        val requestsWithImages = variantImportRequests.filter { it.product!!.images.isNotEmpty() }
        assertThat(requestsWithImages).hasSize(1)
        assertThat(newOptions(requestsWithImages.single()).single().images.map { it.url }).containsExactly(imageUrl)
        assertThat(requestsWithImages.single().product!!.images.map { it.url }).contains(imageUrl)
        assertThat(jobPublisher.takePublishedJobs<FaireProductImagesChangedJob>()).hasSize(1)
    }

    @Test
    fun `when two batches promote option images, later requests keep earlier images and a shared image is promoted once`() {
        brandsPosTester.enableContentSyncFields(pushImages = true)
        settingsMutator.writeSingleValue(SHOPIFY_VARIANT_IMPORT_MAX_NEW_OPTIONS_PER_REQUEST, 1)
        val firstImageUrl = "https://example.com/first-batched-image.jpg"
        val secondImageUrl = "https://example.com/second-batched-image.jpg"
        val (posProductId, _) = createValidPosProduct(unmatchedOptionsCount = 3)
        addImagesToUnmatchedOptions(posProductId, listOf(firstImageUrl, secondImageUrl, firstImageUrl))

        catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
        val result = runImport(posProductId)

        assertThat(result).isInstanceOf<ImportResult.Imported>()
        val requestsWithImages = catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
            .filter { it.product!!.variationMap != null && it.product!!.images.isNotEmpty() }
        assertThat(requestsWithImages).hasSize(2)
        val earlierRequest = requestsWithImages.first()
        val laterRequest = requestsWithImages.last()
        val earlierImageUrl = newOptions(earlierRequest).single().images.single().url
        val laterImageUrl = newOptions(laterRequest).single().images.single().url
        assertThat(listOf(earlierImageUrl, laterImageUrl)).containsExactlyInAnyOrder(firstImageUrl, secondImageUrl)
        val earlierRequestImages = earlierRequest.product!!.images
        assertThat(earlierRequestImages.map { it.url }).contains(earlierImageUrl).doesNotContain(laterImageUrl)
        val laterRequestImages = laterRequest.product!!.images
        assertThat(laterRequestImages.map { it.url }).contains(earlierImageUrl, laterImageUrl)
        assertThat(laterRequestImages.single { it.url == laterImageUrl }.sequence!!)
            .isGreaterThan(laterRequestImages.single { it.url == earlierImageUrl }.sequence!!)
        assertThat(getFaireProduct().images.map { it.url }.filter { it == firstImageUrl }).hasSize(1)
        assertThat(getFaireProduct().images.map { it.url }.filter { it == secondImageUrl }).hasSize(1)
    }

    @Test
    fun `when a batch is saved in catalogs but the response is lost, a batched retry matches those options without duplicates`() {
        settingsMutator.writeSingleValue(SHOPIFY_VARIANT_IMPORT_MAX_NEW_OPTIONS_PER_REQUEST, 2)
        val (posProductId, unmatchedOptionIds) = createValidPosProduct(unmatchedOptionsCount = 5)
        brandFaireInternalClient.productUpdateApiFailureAfterApplyExceptionQueue.addAll(listOf(null, networkTimeout()))

        val failedResult = runImport(posProductId)

        assertThat(failedResult).isInstanceOf<ImportResult.Failed>()
        assertThat((failedResult as ImportResult.Failed).retriable).isTrue()
        assertThat(getFaireProduct().options).hasSize(3)
        assertThat(getMatchedFaireOptionTokensForPosProduct(posProductId)).hasSize(1)

        val retriedResult = runImport(posProductId)

        assertThat(retriedResult).isInstanceOf<ImportResult.Imported>()
        val faireOptions = getFaireProduct().options
        assertThat(faireOptions).hasSize(6)
        assertThat(faireOptions.map { it.name }).doesNotHaveDuplicates()
        assertThat(getMatchedFaireOptionTokensForPosProduct(posProductId)).hasSize(6)
        assertThat(unmatchedOptionIds).allSatisfy { assertThat(hasPosProductOptionBeenImportedToFaire(it)).isTrue() }
    }

    @Test
    fun `when batching is off and a saved request loses its response, the retry matches the created options without duplicates`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_VARIANT_IMPORT_BATCHING_261202, false)
        val (posProductId, unmatchedOptionIds) = createValidPosProduct(unmatchedOptionsCount = 2)
        brandFaireInternalClient.productUpdateApiFailureAfterApplyExceptionQueue.add(networkTimeout())

        val failedResult = runImport(posProductId)

        assertThat(failedResult).isInstanceOf<ImportResult.Failed>()
        assertThat(getMatchedFaireOptionTokensForPosProduct(posProductId)).hasSize(1)

        val retriedResult = runImport(posProductId)

        assertThat(retriedResult).isInstanceOf<ImportResult.Imported>()
        val faireOptions = getFaireProduct().options
        assertThat(faireOptions).hasSize(3)
        assertThat(faireOptions.map { it.name }).doesNotHaveDuplicates()
        assertThat(getMatchedFaireOptionTokensForPosProduct(posProductId)).hasSize(3)
        assertThat(unmatchedOptionIds).allSatisfy { assertThat(hasPosProductOptionBeenImportedToFaire(it)).isTrue() }
    }

    @Test
    fun `when a saved preorder option loses its response, the retry records its preorder fields as applied`() {
        val (posProductId, unmatchedOptionIds) = createValidPosProduct(unmatchedOptionsCount = 1)
        seedPreorderSettings()
        brandFaireInternalClient.productUpdateApiFailureAfterApplyExceptionQueue.add(networkTimeout())

        val failedResult = runImport(posProductId)

        assertThat(failedResult).isInstanceOf<ImportResult.Failed>()
        assertThat(findAppliedPreorderPosProductOptionIds()).isEmpty()

        jobPublisher.takePublishedJobs<PushPreorderFieldsToFaireJob>()

        runImport(posProductId)

        assertThat(getMatchedFaireOptionTokensForPosProduct(posProductId)).hasSize(2)
        assertThat(findAppliedPreorderPosProductOptionIds()).containsExactly(unmatchedOptionIds.single())
        assertThat(jobPublisher.takePublishedJobs<PushPreorderFieldsToFaireJob>()).isEmpty()
    }

    @Test
    fun `when the preorder dates move before a saved preorder option is recovered, the retry pushes the new dates`() {
        val (posProductId, unmatchedOptionIds) = createValidPosProduct(unmatchedOptionsCount = 1)
        seedPreorderSettings()
        brandFaireInternalClient.productUpdateApiFailureAfterApplyExceptionQueue.add(networkTimeout())
        runImport(posProductId)
        val matchedFaireOptionTokens = getMatchedFaireOptionTokensForPosProduct(posProductId)
        val orphanedFaireOptionToken = getFaireProduct().options
            .mapNotNull { it.token?.toToken<PRODUCT_OPTION>() }
            .single { it !in matchedFaireOptionTokens }
        jobPublisher.takePublishedJobs<PushPreorderFieldsToFaireJob>()
        clock.advance(1, TimeUnit.DAYS)

        runImport(posProductId)

        assertThat(findAppliedPreorderPosProductOptionIds()).containsExactly(unmatchedOptionIds.single())
        assertThat(jobPublisher.takePublishedJobs<PushPreorderFieldsToFaireJob>().flatMap { it.preorderOptionTokensToPush })
            .containsExactly(orphanedFaireOptionToken)
    }

    @Test
    fun `when an orphaned option was marked as not sold on Shopify, a batched retry leaves it ignored`() {
        settingsMutator.writeSingleValue(SHOPIFY_VARIANT_IMPORT_MAX_NEW_OPTIONS_PER_REQUEST, 2)
        val (posProductId, _) = createValidPosProduct(unmatchedOptionsCount = 5)
        brandFaireInternalClient.productUpdateApiFailureAfterApplyExceptionQueue.addAll(listOf(null, networkTimeout()))
        runImport(posProductId)
        val matchedFaireOptionTokens = getMatchedFaireOptionTokensForPosProduct(posProductId).map { it.id }
        val orphanedFaireOptionTokens = getFaireProduct().options.mapNotNull { it.token }
            .filterNot { it in matchedFaireOptionTokens }
        assertThat(orphanedFaireOptionTokens).hasSize(2)
        val ignoredFaireOptionToken = orphanedFaireOptionTokens.first().toToken<PRODUCT_OPTION>()
        brandsPosTester.matchSingle(
            productOptionToken = ignoredFaireOptionToken,
            externalOptionId = null,
            matchStatus = BrandMatch.ManualMatchStatus.IGNORED,

            releaseConflictingMatches = true,
        )

        val retriedResult = runImport(posProductId)

        assertThat(retriedResult).isInstanceOf<ImportResult.Imported>()
        assertThat(getFaireProduct().options).hasSize(6)
        assertThat(getMatchedFaireOptionTokensForPosProduct(posProductId)).hasSize(5)
        transactor.callPrimaryReadOnly { session ->
            val ignoredMatch = BrandProductOptionMatchQueries.singleByFaireOptionToken(session, brandLinkId, ignoredFaireOptionToken)
            assertThat(ignoredMatch.match_status).isEqualTo(MatchStatus.IGNORED)
            assertThat(ignoredMatch.posProductOptionId).isNull()
        }
    }

    @Test
    fun `when the brand manually unmatched an imported option and its import metadata is reset, a batched rerun leaves it unmatched`() {
        val (posProductId, _) = createValidPosProduct(unmatchedOptionsCount = 2)
        assertThat(runImport(posProductId)).isInstanceOf<ImportResult.Imported>()
        val unmatchedFaireOptionToken = getFaireProduct().options
            .first { it.idempotenceToken?.startsWith("variant_import_") == true }
            .token!!
            .toToken<PRODUCT_OPTION>()
        val unmatchedPosProductOptionId = transactor.callPrimaryReadOnly { session ->
            BrandProductOptionMatchQueries.singleByFaireOptionToken(session, brandLinkId, unmatchedFaireOptionToken)
                .posProductOptionId!!
        }
        brandsPosTester.matchSingle(
            productOptionToken = unmatchedFaireOptionToken,
            externalOptionId = null,
            matchStatus = BrandMatch.ManualMatchStatus.UNMATCHED,

            releaseConflictingMatches = true,
        )
        transactor.callPrimary { session ->
            BrandPosProductOptionImportMetadataResetter.resetToUnlinked(
                session = session,
                brandLinkId = brandLinkId,
                posProductOptionId = unmatchedPosProductOptionId,
                createIfMissing = true,
            )
        }

        runImport(posProductId)

        assertThat(getFaireProduct().options).hasSize(3)
        assertThat(getMatchedFaireOptionTokensForPosProduct(posProductId)).hasSize(2)
        transactor.callPrimaryReadOnly { session ->
            val manualMatch = BrandProductOptionMatchQueries.singleByFaireOptionToken(session, brandLinkId, unmatchedFaireOptionToken)
            assertThat(manualMatch.match_status).isEqualTo(MatchStatus.UNMATCHED)
            assertThat(manualMatch.match_source).isEqualTo(BrandMatchSource.MANUAL)
            assertThat(manualMatch.posProductOptionId).isNull()
        }
    }

    @Test
    fun `when the lock is lost before a batch is sent, the import stops without creating that batch`() {
        settingsMutator.writeSingleValue(SHOPIFY_VARIANT_IMPORT_MAX_NEW_OPTIONS_PER_REQUEST, 2)
        val (posProductId, _) = createValidPosProduct(unmatchedOptionsCount = 3)
        refreshableGlobalLock.failOnRefreshNumberSinceReset(BrandPosProductOptionImportLock.name(brandLinkToken, posProductId), 1)

        val result = runImport(posProductId)

        assertThat(result).isInstanceOf<ImportResult.LockUnavailable>()
        assertThat(getFaireProduct().options).hasSize(1)
        assertThat(getMatchedFaireOptionTokensForPosProduct(posProductId)).hasSize(1)
    }

    @Test
    fun `when the lock is lost before a batch's matches are saved, the import stops without saving them`() {
        settingsMutator.writeSingleValue(SHOPIFY_VARIANT_IMPORT_MAX_NEW_OPTIONS_PER_REQUEST, 2)
        val (posProductId, _) = createValidPosProduct(unmatchedOptionsCount = 3)
        refreshableGlobalLock.failOnRefreshNumberSinceReset(BrandPosProductOptionImportLock.name(brandLinkToken, posProductId), 2)

        val result = runImport(posProductId)

        assertThat(result).isInstanceOf<ImportResult.LockUnavailable>()
        assertThat(getFaireProduct().options).hasSize(3)
        assertThat(getMatchedFaireOptionTokensForPosProduct(posProductId)).hasSize(1)
    }

    @Test
    fun `when the lock is lost after the last batch, the import reports lock unavailable`() {
        settingsMutator.writeSingleValue(SHOPIFY_VARIANT_IMPORT_MAX_NEW_OPTIONS_PER_REQUEST, 2)
        val (posProductId, _) = createValidPosProduct(unmatchedOptionsCount = 3)
        refreshableGlobalLock.failOnRefreshNumberSinceReset(BrandPosProductOptionImportLock.name(brandLinkToken, posProductId), 5)

        val result = runImport(posProductId)

        assertThat(result).isInstanceOf<ImportResult.LockUnavailable>()
        assertThat(getFaireProduct().options).hasSize(4)
        assertThat(getMatchedFaireOptionTokensForPosProduct(posProductId)).hasSize(4)
    }

    private fun runImport(posProductId: Id<DbPosProduct>): ImportResult {
        return brandsPosTester.inBrandLinkScope {
            brandPosProductOptionImporter.importPosProductOptions(brandLinkToken, posProductId)
        }
    }

    private fun createValidPosProduct(
        matchedOptionsCount: Int = 1,
        unmatchedOptionsCount: Int = 0,
    ): Pair<Id<DbPosProduct>, List<Id<DbPosProductOption>>> {
        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.createProduct(
                TestShopifyProducts.buildValidShopifyProduct(productId = 1, numberOfVariants = matchedOptionsCount.toLong()),
            ).product!!
        }
        val newVariants = (1..unmatchedOptionsCount).map { index ->
            val newVariantIndex = shopifyProduct.variants.size + index.toLong()
            TestShopifyProducts.buildValidShopifyProductVariant(
                productId = shopifyProduct.id!!,
                index = newVariantIndex,
                option1Value = "Color ${shopifyProduct.id} - $newVariantIndex",
            )
        }
        if (newVariants.isNotEmpty()) {
            shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
                shopifyClient.updateProduct(product = shopifyProduct.addVariants(newVariants))
            }
        }
        val unmatchedVariantExternalIds = newVariants.mapToSet { it.id!!.toString() }

        return transactor.callPrimary { session ->
            val dbPosProduct = session.createYawnCriteria(DbPosProductTable) { posProducts ->
                addEq(posProducts.pos_link_id, brandsPosTester.posLinkId!!)
                addEq(posProducts.external_id, shopifyProduct.id!!.toString())
            }.uniqueResult()!!
            dbPosProduct.options.forEach { insertImportMetadata(session, it) }

            Pair(dbPosProduct.id, dbPosProduct.options.filter { it.external_id in unmatchedVariantExternalIds }.map { it.id })
        }
    }

    private fun seedPreorderSettings() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, true)
        transactor.callPrimary { session ->
            preorderSyncSettingSeeder.seed(
                session = session,
                dbBrandLink = session.load(brandLinkId),
                mode = PreorderProductSyncMode.SYNC_AS_PREORDER,
                keywordsBySource = mapOf(PreorderSignalSource.TITLE to listOf("Title")),
                missingShipWindowHandling = PreorderMissingShipWindowHandling.DEFAULT_SHIP_WINDOW,
                defaultShipWindowStartDaysAfterBecomingPreorder = 30,
                orderDeadline = PreorderOrderDeadline.AVAILABLE_TO_SHIP_AT_SHIP_WINDOW_START,
            )
        }
    }

    private fun findAppliedPreorderPosProductOptionIds(): List<Id<DbPosProductOption>> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbPreorderSyncClassifiedProductOptionTable) { classifiedOptions ->
                addEq(classifiedOptions.brandLinkId, brandLinkId)
                addIsNotNull(classifiedOptions.appliedToFaireProductAt)
            }.list().map { it.posProductOptionId }
        }
    }

    private fun insertImportMetadata(session: WriteSession, dbPosProductOption: DbPosProductOption) {
        session.save(
            DbBrandPosProductOptionImportMetadata().apply {
                brandLink = session.load(brandLinkId)
                posProductOption = session.load(dbPosProductOption.id)
                wasMatchedAfterLastMadeAvailable = false
            },
        )
    }

    private fun hasPosProductOptionBeenImportedToFaire(posProductOptionId: Id<DbPosProductOption>): Boolean {
        val posProductOptionName = transactor.callPrimaryReadOnly { session -> session.load(posProductOptionId).name }
        return getFaireProduct().options.any { it.name == posProductOptionName }
    }

    private fun getMatchedFaireOptionTokensForPosProduct(posProductId: Id<DbPosProduct>): List<Token<PRODUCT_OPTION>> {
        return transactor.callPrimaryReadOnly { session ->
            BrandProductOptionMatchQueries.findAllMatchedByPosOptionExternalId(
                session = session,
                brandLinkId = brandLinkId,
                posOptionExternalIds = session.load(posProductId).options.map { it.external_id },
            ).map { it.faire_product_option.token }
        }
    }

    private fun addImagesToUnmatchedOptions(posProductId: Id<DbPosProduct>, imageUrls: List<String>) {
        val shopifyProduct = shopifyClient.getProductById(getExternalId(posProductId))!!
        val firstImageId = (shopifyProduct.images.maxByOrNull { it.id!! }?.id ?: 0) + 1
        val newImages = imageUrls.distinct().mapIndexed { index, imageUrl ->
            ShopifyImage(
                id = firstImageId + index,
                src = imageUrl,
                position = shopifyProduct.images.size.toLong() + index,
            )
        }
        val imageIdByUrl = newImages.associate { it.src to it.id }
        val unmatchedVariants = shopifyProduct.variants.takeLast(imageUrls.size)
        val imageIdByVariantId = unmatchedVariants.zip(imageUrls).associate { (variant, imageUrl) ->
            variant.id to imageIdByUrl.getValue(imageUrl)
        }

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                product = shopifyProduct.copy(
                    variants = shopifyProduct.variants.map { variant ->
                        imageIdByVariantId[variant.id]?.let { variant.copy(imageId = it) } ?: variant
                    },
                    images = shopifyProduct.images + newImages,
                ),
            )
        }
    }

    private fun networkTimeout(): ApiFailureException {
        return ApiFailureException(
            ApiFailure(
                requestMethod = "POST",
                message = "Network timeout occurred",
                reason = ApiFailureReason.NETWORK_ERROR,
            ),
        )
    }

    private fun unexpectedResponse(httpCode: Int): ApiFailureException {
        return ApiFailureException(
            ApiFailure(
                requestMethod = "gRPC",
                message = null,
                reason = ApiFailureReason.UNEXPECTED_RESPONSE,
                httpCode = httpCode,
            ),
        )
    }

    private fun holdingImportLock(posProductId: Id<DbPosProduct>, block: () -> ImportResult): ImportResult {
        val lockAcquisitionResult = refreshableGlobalLock.tryAcquire(
            lockName = BrandPosProductOptionImportLock.name(brandLinkToken, posProductId),
            lockDuration = JobLocker.DEFAULT_LOCK_DURATION,
        ) { block() }
        return (lockAcquisitionResult as LockAcquisitionResult.Held).runnableResult
    }

    private fun newOptions(request: UpdateProductRequest): List<BrandProductOptionUpdate> {
        return request.product!!.options.filter { it.token == null }
    }

    private fun updatedOptions(request: UpdateProductRequest): List<BrandProductOptionUpdate> {
        return request.product!!.options.filter { it.token != null }
    }

    private fun getExternalId(posProductId: Id<DbPosProduct>): Long {
        return transactor.callPrimaryReadOnly { session -> session.load(posProductId).external_id.toLong() }
    }

    private fun getFaireProduct(): InternalProduct {
        return brandFaireInternalClient.getAllProducts(requestedBrandToken = brandToken.id).single()
    }
}
