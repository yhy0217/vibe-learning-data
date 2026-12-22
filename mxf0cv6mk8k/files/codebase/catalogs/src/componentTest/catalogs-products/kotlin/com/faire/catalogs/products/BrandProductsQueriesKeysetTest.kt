package com.faire.catalogs.products

import com.faire.brand.catalog.client.FakeInternalBrandCatalogFlagClientModule
import com.faire.brands.BrandEvent
import com.faire.capabilities.TestCapabilitiesModule
import com.faire.catalog_verification.client.FakeInternalCatalogVerificationCheckClientModule
import com.faire.catalogs.CatalogsAppConfig
import com.faire.catalogs.CatalogsCommonModule
import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.catalogs.CatalogsSchemaValidatorModule
import com.faire.catalogs.bulk_products.TestCatalogsBulkProductsClientsModule
import com.faire.catalogs.localization.TestCatalogsLocalizationModule
import com.faire.catalogs.money.TestCatalogsConversionRateRetrieverModule
import com.faire.catalogs.pricing_parity.brand_penalty.FakeBrandPenaltyRPCServiceClientModule
import com.faire.catalogs.products.persistence.queries.BrandProductsQueries
import com.faire.catalogs.products.persistence.queries.BrandProductsQueries.InternalProductFilters
import com.faire.catalogs.products.service.BrandProductsPageToken
import com.faire.catalogs.products.service.ProductLifecycleStateService
import com.faire.catalogs.taxonomy.CatalogsDefaultTaxonomyTypeTestUtilModule
import com.faire.catalogs.test.CatalogsProductBuilderModule
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.translations.CatalogsTranslationClientModule
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.test.ResettableFake
import com.faire.common.toToken
import com.faire.core.env.ContainerType
import com.faire.core.jobqueue.SeedMapFilter
import com.faire.core.localization.persistence.TestLocalizationDynamoModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.machine_learning.TestBackendMachineLearningModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.employees.ReplicatedEmployeesModule
import com.faire.core.session.jwt.TestSessionsJwtModule
import com.faire.core.time.TestClock
import com.faire.core.vendor.amazon.s3.TestAmazonS3Module
import com.faire.data.provider.RedisBackedDataProvider
import com.faire.email.OutgoingEmailSender
import com.faire.email.client.FakeInternalOutgoingEmailServiceApi
import com.faire.email.client.InternalOutgoingEmailServiceApi
import com.faire.email.client.OutgoingEmailClient
import com.faire.events.TestEventRecorderModule
import com.faire.image_crop.FakeInternalImageCropClientModule
import com.faire.images.FakeInternalImageClientModule
import com.faire.internal_service.TestRpcAdminCommentCreatorModule
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.okhttp.FakeOkHttpClientModule
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.product.BrandProductsFilterRequest.StateCategory
import com.faire.sessions.FakeSessionsClientModule
import com.faire.shop_integration.client.TestShopIntegrationClientModule
import com.faire.slack.FakeSlackModule
import com.faire.tasks.TaskRunnerModule
import com.faire.tasks.TasksModule
import com.faire.tax.FakeInternalProductTaxProfilesClientModule
import com.faire.taxonomy.TestTaxonomyFetcherModule
import com.faire.translations.GptTranslationHandler
import com.faire.translations.StubGptTranslationHandler
import com.faire.translator.client.FakeTranslatorClientModule
import com.faire.users.FakeInternalMilestoneClientModule
import com.faire.vendor.braze.BrazeFakeModule
import com.faire.vendor.dnslookup.DNSLookupFakeModule
import com.faire.vendor.portkey.FakePortkeyModule
import com.google.gson.Gson
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING
import java.util.concurrent.TimeUnit

private const val PAGE_SIZE = 100

/**
 * Component-test wiring for [BrandProductsQueriesKeysetTest]: mirrors
 * [BrandProductWriteServiceTestModule], since seeding products through [ProductBuilder]
 * exercises the same production create-product graph.
 */
private object BrandProductsQueriesKeysetTestModule : KAbstractModule() {
    override fun configure() {
        val config = MiskConfig.load<CatalogsAppConfig>(CATALOGS_APP_NAME, TESTING)
        install(ConfigModule.create(CATALOGS_APP_NAME, config))

        install(FakeOkHttpClientModule)
        install(TestCatalogsLocalizationModule)
        install(CatalogsCommonModule())
        install(TestCatalogsBulkProductsClientsModule)
        install(
            Modules.override(CatalogsTranslationClientModule(bindRealAmazonTranslateModule = false))
                .with(TestLocalizationDynamoModule),
        )
        install(FakeTranslatorClientModule)
        install(DNSLookupFakeModule)
        install(FakePortkeyModule)
        install(TestCapabilitiesModule)
        bind<GptTranslationHandler>().to<StubGptTranslationHandler>()

        install(
            BaseFaireMiskTestModule(
                serviceName = CATALOGS_APP_NAME,
                webConfig = config.web,
                installJobPublisher = true,
                installExecutorJobPublisher = true,
                installSettings = true,
                installNoopStringTranslator = false,
            ),
        )

        install(TestCockroachDbModule(CATALOGS_APP_NAME))
        install(CatalogsSchemaValidatorModule)

        install(TasksModule(ContainerType.DEVELOPMENT))
        install(TaskRunnerModule)
        install(CatalogsProductBuilderModule)
        install(FakeInternalImageClientModule)
        install(FakeInternalImageCropClientModule)
        install(FakeInternalMilestoneClientModule)
        install(FakeInternalBrandCatalogFlagClientModule)
        install(FakeInternalCatalogVerificationCheckClientModule)
        install(BrazeFakeModule)
        install(TestRpcAdminCommentCreatorModule)
        install(FakeBrandPenaltyRPCServiceClientModule)
        install(FakeInternalProductTaxProfilesClientModule)
        install(TestShopIntegrationClientModule())

        install(TestCatalogsProductsModule)
        install(TestCatalogsDbSearchModule)

        install(TestEventRecorderModule)
        install(ReplicatedEmployeesModule)
        install(TestAmazonS3Module)
        install(TestProductsWireCacheModule)
        install(FakeSessionsClientModule())
        install(TestSessionsJwtModule())

        install(TestTaxonomyFetcherModule)
        install(CatalogsDefaultTaxonomyTypeTestUtilModule)

        install(FakeSlackModule())

        bind<InternalOutgoingEmailServiceApi>().to<FakeInternalOutgoingEmailServiceApi>()
        bindSet<ResettableFake> { to<FakeInternalOutgoingEmailServiceApi>() }
        bind<OutgoingEmailSender>().to<OutgoingEmailClient>()

        install(
            TestBackendMachineLearningModule(
                useRealGradientBoostingModel = false,
            ),
        )

        bindSet<RedisBackedDataProvider<*, *>> { }
        bindSet<SeedMapFilter> { }

        install(TestCatalogsConversionRateRetrieverModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.BULK_PRODUCT_EDIT)
internal class BrandProductsQueriesKeysetTest {
    @MiskTestModule
    private val module = BrandProductsQueriesKeysetTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var productLifecycleStateService: ProductLifecycleStateService

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `exhaustive scan returns every matching product exactly once in token ASC order`() {
        val seeded = seedPublishedProducts(count = PAGE_SIZE * 3 + 7)

        val scanned = drainKeyset()

        assertThat(scanned).containsExactlyElementsOf(seeded.sorted())
    }

    @Test
    fun `filter predicates still apply`() {
        val published = seedProducts(count = 20, lifecycleState = Product.LifecycleState.PUBLISHED)
        val drafts = seedProducts(count = 20, lifecycleState = Product.LifecycleState.DRAFT)

        val scanned = drainKeyset(filters = InternalProductFilters(state = StateCategory.PUBLISHED))

        assertThat(scanned).containsExactlyInAnyOrderElementsOf(published)
        assertThat(scanned).doesNotContainAnyElementsOf(drafts)
    }

    @Test
    fun `deletes between pages do not skip or duplicate rows`() {
        seedPublishedProducts(count = PAGE_SIZE * 3)

        val page1 = fetchPage(BrandProductsPageToken.first())
        val page1LastToken = page1.tokens.last()

        page1.tokens.take(5).forEach { productLifecycleStateService.deleteProduct(it, source = null) }

        val page2 = fetchPage(page1.nextPageToken!!)

        assertThat(page2.tokens).allSatisfy { assertThat(it > page1LastToken).isTrue() }
        assertThat(page2.tokens).doesNotContainAnyElementsOf(page1.tokens)
    }

    @Test
    fun `staleness guard includes rows where updatedAt equals snapshot and excludes rows after`() {
        val atOrBeforeSnapshot = seedPublishedProducts(count = 20)
        val selectionSnapshotAtMillis = clock.currentTimeMillis()

        clock.advance(1, TimeUnit.SECONDS)
        val afterSnapshot = seedPublishedProducts(count = 10)

        val scanned = drainKeyset(selectionSnapshotAtMillis = selectionSnapshotAtMillis)

        assertThat(scanned).containsExactlyInAnyOrderElementsOf(atOrBeforeSnapshot)
        assertThat(scanned).doesNotContainAnyElementsOf(afterSnapshot)
    }

    @Test
    fun `empty result when nothing matches`() {
        val scanned = drainKeyset()

        assertThat(scanned).isEmpty()
    }

    @Test
    fun `encodeToPageToken and decodeFromPageToken round-trip through the app's injected Gson`() {
        val original = BrandProductsPageToken(
            afterProductToken = Token.generate<PRODUCT>(),
            selectionSnapshotAtMillis = 1_700_000_000_000L,
        )

        val roundTripped = BrandProductsPageToken.decodeFromPageToken(gson, original.encodeToPageToken(gson))

        assertThat(roundTripped).isEqualTo(original)
    }

    @Test
    fun `non-positive pageSize throws IllegalArgumentException`() {
        assertThatThrownBy {
            transactor.callPrimaryReadOnly { session ->
                BrandProductsQueries.pageMatchingProducts(
                    session = session,
                    brandToken = brand.token,
                    productFilters = InternalProductFilters(),
                    pageToken = BrandProductsPageToken.first(),
                    pageSize = 0,
                )
            }
        }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `next page token is null when scan is exhausted in a single page`() {
        seedPublishedProducts(count = PAGE_SIZE / 2)

        val page = fetchPage(BrandProductsPageToken.first())

        assertThat(page.nextPageToken).isNull()
        assertThat(page.tokens).hasSize(PAGE_SIZE / 2)
    }

    private fun seedPublishedProducts(count: Int): List<Token<PRODUCT>> =
        seedProducts(count, Product.LifecycleState.PUBLISHED)

    private fun seedProducts(count: Int, lifecycleState: Product.LifecycleState): List<Token<PRODUCT>> {
        return List(count) {
            productBuilderProvider.get()
                .setLifecycleState(lifecycleState)
                .build(brand)
                .token!!
                .toToken()
        }
    }

    private data class PageTokens(
        val tokens: List<Token<PRODUCT>>,
        val nextPageToken: BrandProductsPageToken?,
    )

    private fun fetchPage(pageToken: BrandProductsPageToken): PageTokens {
        return transactor.callPrimaryReadOnly { session ->
            val page = BrandProductsQueries.pageMatchingProducts(
                session = session,
                brandToken = brand.token,
                productFilters = InternalProductFilters(),
                pageToken = pageToken,
                pageSize = PAGE_SIZE,
            )
            PageTokens(
                tokens = page.items.map { it.token },
                nextPageToken = page.nextPageToken,
            )
        }
    }

    private fun drainKeyset(
        filters: InternalProductFilters = InternalProductFilters(),
        selectionSnapshotAtMillis: Long? = null,
    ): List<Token<PRODUCT>> {
        val collected = mutableListOf<Token<PRODUCT>>()
        var pageToken: BrandProductsPageToken? = BrandProductsPageToken.first(selectionSnapshotAtMillis)

        while (pageToken != null) {
            val current = pageToken
            val page = transactor.callPrimaryReadOnly { session ->
                val result = BrandProductsQueries.pageMatchingProducts(
                    session = session,
                    brandToken = brand.token,
                    productFilters = filters,
                    pageToken = current,
                    pageSize = PAGE_SIZE,
                )
                PageTokens(
                    tokens = result.items.map { it.token },
                    nextPageToken = result.nextPageToken,
                )
            }
            collected += page.tokens
            pageToken = page.nextPageToken
        }

        return collected
    }
}
