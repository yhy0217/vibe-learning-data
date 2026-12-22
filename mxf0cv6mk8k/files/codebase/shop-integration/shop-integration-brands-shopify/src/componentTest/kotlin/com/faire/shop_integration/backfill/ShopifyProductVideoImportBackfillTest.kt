package com.faire.shop_integration.backfill

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createDryRun
import app.cash.backfila.embedded.createWetRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.ALL_PRODUCTS
import com.faire.shop_integration.backfill.ShopifyProductVideoImportOutcomeMetric.Labels
import com.faire.shop_integration.backfill.ShopifyProductVideoImportOutcomeMetric.RunType
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGraphQLProductVideoClient
import com.faire.shop_integration.syncpos.shopify.client.ShopifyReadyProductVideo
import com.faire.shop_integration.syncpos.shopify.client.ShopifyVideoSource
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import com.google.inject.util.Modules
import com.graphql.client.shopify.generated.enums.MediaContentType
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

private const val IMPORT_BATCH_ID = "test-batch"
private const val FILE_SIZE_BYTES = 500_000L
private const val OTHER_SHOP_ID = "other-pos-merchant-id"

@ExtendWith(TestMetricsExtension::class)
@MiskTest(startService = true)
@TagProductArea(ProductArea.VIDEOS)
internal class ShopifyProductVideoImportBackfillTest {
    private val videoClient = mockk<ShopifyGraphQLProductVideoClient>()

    @MiskTestModule
    val module = Modules.override(TestBrandsShopifyModule()).with(
        object : KAbstractModule() {
            override fun configure() {
                bind<ShopifyGraphQLProductVideoClient>().toInstance(videoClient)
            }
        },
    )

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandsPosTester: BrandsPosTester

    private var readyVideosByProductId: Map<Long, List<ShopifyReadyProductVideo>> = mapOf()
    private var shopifyFailure: ApiFailureException? = null
    private var unexpectedFailure: RuntimeException? = null
    private val shopifyFetches = mutableListOf<Collection<Long>>()

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        settingsMutator.writeSingleValue(
            ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )
        every { videoClient.getReadyProductVideos(any(), any<Collection<Long>>()) } answers {
            val requested = secondArg<Collection<Long>>()
            shopifyFetches += requested
            unexpectedFailure?.let { throw it }
            shopifyFailure?.let { throw it }
            readyVideosByProductId.filterKeys { it in requested }
        }
    }

    @Test
    fun `imports one selected video for each matched product`() {
        createMatchedProducts(listOf(1, 2))
        readyVideosByProductId = mapOf(
            1L to listOf(readyVideo(productId = 1, mediaId = 11), readyVideo(productId = 1, mediaId = 12)),
            2L to listOf(readyVideo(productId = 2, mediaId = 21)),
        )

        runWetRun()

        val requests = brandFaireInternalClient.productVideoImportRequests
        assertThat(requests.map { it.shopifyMediaId }).containsExactlyInAnyOrder("11", "21")
        assertThat(requests.map { it.importBatchId }).containsOnly(IMPORT_BATCH_ID)
        assertThat(requests.map { it.brandToken }).containsOnly(brandsPosTester.brandToken.id)
        assertThat(requests.map { it.productToken }).containsExactlyInAnyOrderElementsOf(
            brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).map { it.token },
        )
        assertThat(requests.map { it.fileSize }).containsOnly(FILE_SIZE_BYTES)
    }

    @ParameterizedTest
    @EnumSource(RunType::class)
    fun `emits a metric for every outcome value tagged with the run type`(runType: RunType) {
        val counter = VideoImportOutcomeCounter()
        VideoImportOutcome.entries.forEachIndexed { index, outcome -> counter.add(outcome, index + 1) }

        counter.emitMetrics(runType, dryRun = false, completed = true)

        VideoImportOutcome.entries.forEachIndexed { index, outcome ->
            assertOutcomeCount(outcome, runType, dryRun = false, completed = true).hasCountOf(index + 1)
        }
    }

    @Test
    fun `tags metrics from a batch that failed partway as not completed`() {
        createMatchedProducts(listOf(1))
        unexpectedFailure = IllegalStateException("unexpected Shopify client failure")

        assertThatThrownBy { runWetRun() }.hasStackTraceContaining("unexpected Shopify client failure")

        assertOutcomeCount(VideoImportOutcome.POS_PRODUCT, RunType.FULL, dryRun = false, completed = false)
            .hasCountOf(1)
        assertOutcomeCount(VideoImportOutcome.POS_PRODUCT, RunType.FULL, dryRun = false, completed = true)
            .recordedNoMetrics()
    }

    @Test
    fun `emits outcome metrics tagged as a full run when no POS links are listed`() {
        createMatchedProducts(listOf(1))
        readyVideosByProductId = mapOf(1L to listOf(readyVideo(productId = 1, mediaId = 11)))

        runWetRun()

        assertOutcomeCount(VideoImportOutcome.IMPORTED_OR_EXISTING, RunType.FULL, dryRun = false, completed = true)
            .hasCountOf(1)
        assertOutcomeCount(VideoImportOutcome.IMPORTED_OR_EXISTING, RunType.PILOT, dryRun = false, completed = true)
            .recordedNoMetrics()
    }

    @Test
    fun `emits outcome metrics tagged as a pilot run when POS links are listed`() {
        createMatchedProducts(listOf(1))
        readyVideosByProductId = mapOf(1L to listOf(readyVideo(productId = 1, mediaId = 11)))

        backfila.createWetRun<ShopifyProductVideoImportBackfill>(
            parameters = params().copy(posLinkTokens = checkNotNull(brandsPosTester.posLinkToken).id),
        ).execute()

        assertOutcomeCount(VideoImportOutcome.IMPORTED_OR_EXISTING, RunType.PILOT, dryRun = false, completed = true)
            .hasCountOf(1)
        assertOutcomeCount(VideoImportOutcome.IMPORTED_OR_EXISTING, RunType.FULL, dryRun = false, completed = true)
            .recordedNoMetrics()
    }

    @Test
    fun `tags metrics from a dry run so they are separable from wet runs`() {
        createMatchedProducts(listOf(1, 2))

        backfila.createDryRun<ShopifyProductVideoImportBackfill>(parameters = params()).execute()

        assertOutcomeCount(VideoImportOutcome.POS_PRODUCT, RunType.FULL, dryRun = true, completed = true)
            .hasCountOf(2)
        assertOutcomeCount(VideoImportOutcome.POS_PRODUCT, RunType.FULL, dryRun = false, completed = true)
            .recordedNoMetrics()
    }

    @Test
    fun `dry run reads candidates but neither calls Shopify nor imports`() {
        createMatchedProducts(listOf(1, 2))
        readyVideosByProductId = mapOf(1L to listOf(readyVideo(productId = 1, mediaId = 11)))

        backfila.createDryRun<ShopifyProductVideoImportBackfill>(parameters = params()).execute()

        assertThat(shopifyFetches).isEmpty()
        assertThat(brandFaireInternalClient.productVideoImportRequests).isEmpty()
    }

    @Test
    fun `rejects a max file size above the allowed cap`() {
        createMatchedProducts(listOf(1))

        assertThatThrownBy {
            backfila.createWetRun<ShopifyProductVideoImportBackfill>(
                parameters = params().copy(maxFileSizeBytes = 2_000_000_001L),
            ).execute()
        }.hasStackTraceContaining("maxFileSizeBytes must be between 1 and 2000000000")

        assertThat(shopifyFetches).isEmpty()
        assertThat(brandFaireInternalClient.productVideoImportRequests).isEmpty()
    }

    @Test
    fun `only imports for the listed POS links when posLinkTokens is set`() {
        val otherBrandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .shopifyStoreId(OTHER_SHOP_ID)
            .completeIntegrationOnboarding()
            .buildBrandTester()
        for (tester in listOf(brandsPosTester, otherBrandsPosTester)) {
            tester.inPosLinkScope {
                shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 1))
            }
        }
        shopifyIntegrationTester.runPullTasks()
        for (tester in listOf(brandsPosTester, otherBrandsPosTester)) {
            tester.createBrandCatalogImport(
                TestShopifyProducts.makeBrandCatalogImport(
                    productSelectionType = ALL_PRODUCTS,
                    productCreationLifecycleState = DRAFT,
                ),
            )
        }
        readyVideosByProductId = mapOf(1L to listOf(readyVideo(productId = 1, mediaId = 11)))

        backfila.createWetRun<ShopifyProductVideoImportBackfill>(
            parameters = params().copy(posLinkTokens = checkNotNull(brandsPosTester.posLinkToken).id),
        ).execute()

        val requests = brandFaireInternalClient.productVideoImportRequests
        assertThat(requests).isNotEmpty()
        assertThat(requests.map { it.brandToken }).containsOnly(brandsPosTester.brandToken.id)
    }

    @Test
    fun `rejects posLinkTokens that contain no tokens instead of running for every link`() {
        createMatchedProducts(listOf(1))
        readyVideosByProductId = mapOf(1L to listOf(readyVideo(productId = 1, mediaId = 11)))

        assertThatThrownBy {
            backfila.createWetRun<ShopifyProductVideoImportBackfill>(
                parameters = params().copy(posLinkTokens = " , "),
            ).execute()
        }.hasStackTraceContaining("posLinkTokens must list at least one token")

        assertThat(shopifyFetches).isEmpty()
        assertThat(brandFaireInternalClient.productVideoImportRequests).isEmpty()
    }

    @Test
    fun `skips Shopify products that are not matched to a Faire product`() {
        shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 1))
        shopifyIntegrationTester.runPullTasks()
        readyVideosByProductId = mapOf(1L to listOf(readyVideo(productId = 1, mediaId = 11)))

        runWetRun()

        assertThat(shopifyFetches).isEmpty()
        assertThat(brandFaireInternalClient.productVideoImportRequests).isEmpty()
    }

    @Test
    fun `does not import a product without a ready hosted video`() {
        createMatchedProducts(listOf(1, 2))
        readyVideosByProductId = mapOf(2L to listOf(readyVideo(productId = 2, mediaId = 21)))

        runWetRun()

        assertThat(brandFaireInternalClient.productVideoImportRequests.map { it.shopifyMediaId })
            .containsExactly("21")
    }

    @Test
    fun `treats a product whose variants all match one Faire product as a single candidate`() {
        createMatchedProducts(listOf(1), numberOfVariants = 3)
        readyVideosByProductId = mapOf(1L to listOf(readyVideo(productId = 1, mediaId = 11)))

        runWetRun()

        assertThat(shopifyFetches).containsExactly(listOf(1L))
        assertThat(brandFaireInternalClient.productVideoImportRequests.map { it.shopifyMediaId })
            .containsExactly("11")
        assertOutcomeCount(VideoImportOutcome.AMBIGUOUS_MATCH, RunType.FULL, dryRun = false, completed = true)
            .recordedNoMetrics()
    }

    @Test
    fun `does not import a video that fails selection`() {
        createMatchedProducts(listOf(1))
        readyVideosByProductId = mapOf(1L to listOf(readyVideo(productId = 1, mediaId = 11, url = "https://example.com/a.mp4")))

        runWetRun()

        assertThat(brandFaireInternalClient.productVideoImportRequests).isEmpty()
    }

    @Test
    fun `stops fetching for a link after an unauthorized response and does not retry it in later batches`() {
        createMatchedProducts(listOf(1, 2, 3))
        shopifyFailure = apiFailure(ApiFailureReason.UNAUTHORIZED)

        backfila.createWetRun<ShopifyProductVideoImportBackfill>(parameters = params()).apply {
            batchSize = 1
            execute()
        }

        assertThat(shopifyFetches).hasSize(1)
        assertThat(brandFaireInternalClient.productVideoImportRequests).isEmpty()
    }

    @Test
    fun `fetches videos in batches of at most 25 products`() {
        createMatchedProducts((1L..60L).toList())

        backfila.createWetRun<ShopifyProductVideoImportBackfill>(parameters = params()).apply {
            batchSize = 60
            execute()
        }

        assertThat(shopifyFetches.map { it.size }).containsExactly(25, 25, 10)
    }

    @Test
    fun `skips a link without credentials without calling Shopify`() {
        createMatchedProducts(listOf(1))
        readyVideosByProductId = mapOf(1L to listOf(readyVideo(productId = 1, mediaId = 11)))
        transactor.callPrimary { session ->
            val posLink = session.load(checkNotNull(brandsPosTester.posLinkId))
            posLink.updatePosAccessToken(null)
            session.update(posLink)
        }

        runWetRun()

        assertThat(shopifyFetches).isEmpty()
        assertThat(brandFaireInternalClient.productVideoImportRequests).isEmpty()
    }

    @Test
    fun `skips a product whose brand is no longer linked to the POS link`() {
        createMatchedProducts(listOf(1))
        readyVideosByProductId = mapOf(1L to listOf(readyVideo(productId = 1, mediaId = 11)))
        transactor.callPrimary { session ->
            val brandLink = BrandLinkQueries.findByToken(session, checkNotNull(brandsPosTester.brandLinkToken))
            brandLink.moveToUnlinkedState()
            session.update(brandLink)
        }

        runWetRun()

        assertThat(shopifyFetches).isEmpty()
        assertThat(brandFaireInternalClient.productVideoImportRequests).isEmpty()
    }

    @Test
    fun `does not retry a transient Shopify failure within a batch`() {
        createMatchedProducts(listOf(1, 2))
        shopifyFailure = apiFailure(ApiFailureReason.INTERNAL_SERVER_ERROR)

        runWetRun()

        assertThat(shopifyFetches).hasSize(1)
        assertThat(brandFaireInternalClient.productVideoImportRequests).isEmpty()
    }

    @Test
    fun `treats an already covered product as a normal outcome and keeps importing others`() {
        createMatchedProducts(listOf(1, 2))
        readyVideosByProductId = mapOf(
            1L to listOf(readyVideo(productId = 1, mediaId = 11)),
            2L to listOf(readyVideo(productId = 2, mediaId = 21)),
        )
        brandFaireInternalClient.productVideoImportFailureByRequest = { request ->
            if (request.shopifyMediaId == "11") apiFailure(ApiFailureReason.CONFLICT) else null
        }

        runWetRun()

        assertThat(brandFaireInternalClient.productVideoImportRequests.map { it.shopifyMediaId })
            .containsExactlyInAnyOrder("11", "21")
    }

    @Test
    fun `keeps importing other products when the endpoint rejects one`() {
        createMatchedProducts(listOf(1, 2))
        readyVideosByProductId = mapOf(
            1L to listOf(readyVideo(productId = 1, mediaId = 11)),
            2L to listOf(readyVideo(productId = 2, mediaId = 21)),
        )
        brandFaireInternalClient.productVideoImportFailureByRequest = { request ->
            if (request.shopifyMediaId == "11") apiFailure(ApiFailureReason.NOT_FOUND) else null
        }

        runWetRun()

        assertThat(brandFaireInternalClient.productVideoImportRequests.map { it.shopifyMediaId })
            .containsExactlyInAnyOrder("11", "21")
    }

    private fun assertOutcomeCount(
        outcome: VideoImportOutcome,
        runType: RunType,
        dryRun: Boolean,
        completed: Boolean,
    ): MetricAssert.CounterAssert<ShopifyProductVideoImportOutcomeMetric, Long> {
        return assertThatMetric(ShopifyProductVideoImportOutcomeMetric).withLabels(
            Labels.OUTCOME withValue outcome,
            Labels.RUN_TYPE withValue runType,
            Labels.DRY_RUN withValue dryRun,
            Labels.COMPLETED withValue completed,
        )
    }

    private fun runWetRun() {
        backfila.createWetRun<ShopifyProductVideoImportBackfill>(parameters = params()).execute()
    }

    private fun params(): ShopifyProductVideoImportBackfill.Params {
        return ShopifyProductVideoImportBackfill.Params(importBatchId = IMPORT_BATCH_ID)
    }

    private fun createMatchedProducts(productIds: List<Long>, numberOfVariants: Long = 1) {
        for (productId in productIds) {
            shopifyClient.addProduct(
                TestShopifyProducts.buildValidShopifyProduct(productId = productId, numberOfVariants = numberOfVariants),
            )
        }
        shopifyIntegrationTester.runPullTasks()
        brandsPosTester.createBrandCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = DRAFT,
            ),
        )
    }

    private fun apiFailure(reason: ApiFailureReason): ApiFailureException {
        return ApiFailureException(ApiFailure(reason = reason))
    }

    private fun readyVideo(
        productId: Long,
        mediaId: Long,
        url: String = "https://cdn.shopify.com/videos/c/o/v/$mediaId.mp4",
    ): ShopifyReadyProductVideo {
        val source = ShopifyVideoSource(
            url = url,
            mimeType = "video/mp4",
            format = "mp4",
            width = 1280,
            height = 720,
            fileSize = FILE_SIZE_BYTES.toInt(),
        )
        return ShopifyReadyProductVideo(
            productId = productId,
            mediaGid = "gid://shopify/Video/$mediaId",
            durationMs = 10_000,
            mediaContentType = MediaContentType.VIDEO,
            originalSource = source,
            sources = listOf(source),
        )
    }
}
