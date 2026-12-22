package com.faire.catalogs.bulk_products

import com.faire.brand.FakeInternalProductArrangementClientModule
import com.faire.brand.FakeInternalProductArrangementServiceApi
import com.faire.brand.InternalProductArrangementClient
import com.faire.brand.shop_preferences.ShopPreferencesFetcher
import com.faire.catalogs.CatalogsAppConfig
import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.catalogs.CatalogsProductsPersistenceModule
import com.faire.catalogs.CatalogsSchemaValidatorModule
import com.faire.catalogs.bulk_products.entities.CatalogsBulkProductsEntitiesModule
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.service.DbBulkProductImportRunLogFactory
import com.faire.catalogs.persistence.NoopImageUpdater
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.test.ResettableFake
import com.faire.core.cache.DatabaseBackedTestWireCache
import com.faire.core.cache.NoOpWireCacheUpdater
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.cache.WireCacheLocaleSpecificUpdater
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.localization.LocalizableStringReadModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.images.ImageUpdater
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.Id
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportRun.ImportType
import com.faire.proto.data.BulkProductImportRunLog.EntityAction
import com.faire.proto.data.ShopPreferences
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING
import java.util.concurrent.ConcurrentHashMap

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class OrderProductsJobHandlerTest {
    @MiskTestModule
    private val module = orderProductsJobHandlerTestModule()

    @Inject
    private lateinit var orderProductsJobHandler: OrderProductsJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopPreferencesFetcher: StubShopPreferencesFetcher

    @Inject
    private lateinit var internalProductArrangementServiceApi: FakeInternalProductArrangementServiceApi

    @Inject
    private lateinit var importRunFactory: DbCatalogsBulkProductImportRun.Factory

    @Inject
    private lateinit var importRunLogFactory: DbBulkProductImportRunLogFactory

    private val brandToken: Token<BRAND> = Token.generate()

    @BeforeEach
    fun setup() {
        shopPreferencesFetcher.reset()
        internalProductArrangementServiceApi.reset()
    }

    @Test
    fun `handle returns done when useCustomProductSort is false`() {
        // Arrange
        shopPreferencesFetcher.set(brandToken, ShopPreferences(useCustomProductSort = false))
        val importRunId = createMockImportRun()
        val job = OrderProductsJob(importRunId)

        // Act
        val result = orderProductsJobHandler.handle(job)

        // Assert
        assertThat(result).isEqualTo(JobRun.done())
    }

    @Test
    fun `handle returns done when useCustomProductSort is null`() {
        // Arrange
        shopPreferencesFetcher.set(brandToken, ShopPreferences(useCustomProductSort = null))
        val importRunId = createMockImportRun()
        val job = OrderProductsJob(importRunId)

        // Act
        val result = orderProductsJobHandler.handle(job)

        // Assert
        assertThat(result).isEqualTo(JobRun.done())
    }

    @Test
    fun `handle returns done when no new products were added`() {
        // Arrange
        shopPreferencesFetcher.set(brandToken, ShopPreferences(useCustomProductSort = true))
        val importRunId = createMockImportRun() // No new products in logs
        val job = OrderProductsJob(importRunId)

        // Act
        val result = orderProductsJobHandler.handle(job)

        // Assert
        assertThat(result).isEqualTo(JobRun.done())
    }

    @Test
    fun `handle arranges products when custom sort is enabled and new products exist`() {
        // Arrange
        shopPreferencesFetcher.set(brandToken, ShopPreferences(useCustomProductSort = true))

        // Create new products that will be added via bulk import
        val newProduct1 = Token.generate<PRODUCT>()
        val newProduct2 = Token.generate<PRODUCT>()

        val importRunId = createMockImportRunWithProducts(listOf(newProduct1, newProduct2))
        val job = OrderProductsJob(importRunId)

        // Act
        val result = orderProductsJobHandler.handle(job)

        // Assert
        assertThat(result).isEqualTo(JobRun.done())

        assertThat(internalProductArrangementServiceApi.getArrangedProductTokens(brandToken))
            .containsExactly(newProduct1, newProduct2)
    }

    @Test
    fun `handle retries when ProductArrangementManager throws BadRequestException`() {
        // Arrange
        shopPreferencesFetcher.set(brandToken, ShopPreferences(useCustomProductSort = true))

        // Create a product that will be added via bulk import
        val product = Token.generate<PRODUCT>()

        val importRunId = createMockImportRunWithProducts(listOf(product))
        val job = OrderProductsJob(importRunId)

        internalProductArrangementServiceApi.rejectAsBadRequest = true

        val result = orderProductsJobHandler.handle(job)

        TestErrorAppender.takeEntries() // clear logs from the simulated failure
        assertThat(result.state).isEqualTo(RunState.RETRY)
        assertThat(result.message).contains("Error in preserving product order")
    }

    private fun createMockImportRun(): Id<DbCatalogsBulkProductImportRun> {
        return transactor.callPrimary { session ->
            val importRun = importRunFactory.create(
                session = session,
                token = Token.generate(),
                brandToken = brandToken,
                documentId = "test-document-id",
                userToken = Token.generate(),
                type = ImportType.BULK_UPLOADER,
            )
            importRun.id
        }
    }

    private fun createMockImportRunWithProducts(products: List<Token<PRODUCT>>): Id<DbCatalogsBulkProductImportRun> {
        return transactor.callPrimary { session ->
            val importRun = importRunFactory.create(
                session = session,
                token = Token.generate(),
                brandToken = brandToken,
                documentId = "test-document-id-with-products",
                userToken = Token.generate(),
                type = ImportType.BULK_UPLOADER,
            )

            for ((index, product) in products.withIndex()) {
                // Add log entries for new products
                importRunLogFactory.createRowSuccessLog(
                    session = session,
                    bulkProductImportRunToken = importRun.token,
                    rowNumber = index + 1,
                    rowKey = "product-${index + 1}",
                    rootEntityToken = product.id,
                    action = EntityAction.ENTITY_CREATED,
                )
            }

            importRun.id
        }
    }
}

@Singleton
internal class StubShopPreferencesFetcher @Inject constructor() : ShopPreferencesFetcher, ResettableFake {
    private val shopPreferencesByBrand = ConcurrentHashMap<Token<BRAND>, ShopPreferences>()

    fun set(brandToken: Token<BRAND>, shopPreferences: ShopPreferences) {
        shopPreferencesByBrand[brandToken] = shopPreferences
    }

    override fun reset() {
        shopPreferencesByBrand.clear()
    }

    override fun get(brandTokens: Collection<Token<BRAND>>): Map<Token<BRAND>, ShopPreferences> =
        brandTokens.mapNotNull { brandToken -> shopPreferencesByBrand[brandToken]?.let { brandToken to it } }.toMap()
}

private fun orderProductsJobHandlerTestModule(): KAbstractModule {
    return object : KAbstractModule() {
        override fun configure() {
            val config = MiskConfig.load<CatalogsAppConfig>(CATALOGS_APP_NAME, TESTING)
            install(ConfigModule.create(CATALOGS_APP_NAME, config))
            install(
                BaseFaireMiskTestModule(
                    serviceName = CATALOGS_APP_NAME,
                    webConfig = config.web,
                    installSettings = true,
                    installNoopStringTranslator = true,
                ),
            )
            install(TestCockroachDbModule(CATALOGS_APP_NAME))
            install(CatalogsSchemaValidatorModule)
            install(LocalizableStringReadModule)
            install(CatalogsProductsPersistenceModule)
            install(CatalogsBulkProductsEntitiesModule)
            install(FakeInternalProductArrangementClientModule)

            bind<WireAdapter>().to<UncachedWireAdapter>()
            bind<WireCache>().to<DatabaseBackedTestWireCache>()
            bind<WireCacheLocaleSpecificUpdater>().to<NoOpWireCacheUpdater>()
            bind<ImageUpdater>().toInstance(NoopImageUpdater)
            bind<InternalProductArrangementClient>()
            bind<ShopPreferencesFetcher>().to<StubShopPreferencesFetcher>()
        }
    }
}
