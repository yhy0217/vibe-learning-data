package com.faire.catalogs.gmv_sync

import com.faire.catalogs.CatalogsAppConfig
import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.catalogs.CatalogsProductsPersistenceModule
import com.faire.catalogs.CatalogsSchemaValidatorModule
import com.faire.catalogs.persistence.NoopImageUpdater
import com.faire.catalogs.persistence.queries.CatalogProductOptionGmvQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.cache.NoOpWireCacheUpdater
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCacheLocaleSpecificUpdater
import com.faire.core.jobqueue.JobRun
import com.faire.core.localization.LocalizableStringReadModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.images.ImageUpdater
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING

private object ProductOptionGmvSyncUpsertJobHandlerTestModule : KAbstractModule() {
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

        bind<WireAdapter>().to<UncachedWireAdapter>()
        bind<WireCacheLocaleSpecificUpdater>().to<NoOpWireCacheUpdater>()
        bind<ImageUpdater>().toInstance(NoopImageUpdater)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class ProductOptionGmvSyncUpsertJobHandlerComponentTest {
    @MiskTestModule
    private val module = ProductOptionGmvSyncUpsertJobHandlerTestModule

    @Inject
    private lateinit var handler: ProductOptionGmvSyncUpsertJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `upsert job writes to product_option_gmv table`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>().id

        val jobRun = handle(listOf(GmvRecord(productOptionToken = productOptionToken, last180DayGmv = 177.0)))

        assertThat(jobRun).isEqualTo(JobRun.done())
        assertGmvValueWrittenToDb(productOptionToken, last180DayGmv = 177.0, last30DayGmv = 0.0)
    }

    @Test
    fun `upsert job updates existing record on next sync`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>().id
        handle(listOf(GmvRecord(productOptionToken = productOptionToken, last180DayGmv = 177.0)))

        handle(listOf(GmvRecord(productOptionToken = productOptionToken, last180DayGmv = 121.0)))

        assertGmvValueWrittenToDb(productOptionToken, last180DayGmv = 121.0, last30DayGmv = 0.0)
    }

    @Test
    fun `upsert job processes multiple records correctly`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>().id
        val option2Token = Token.generate<PRODUCT_OPTION>().id

        handle(
            listOf(
                GmvRecord(productOptionToken = productOptionToken, last180DayGmv = 100.0),
                GmvRecord(productOptionToken = option2Token, last180DayGmv = 200.0),
            ),
        )

        assertGmvValueWrittenToDb(productOptionToken, last180DayGmv = 100.0, last30DayGmv = 0.0)
        assertGmvValueWrittenToDb(option2Token, last180DayGmv = 200.0, last30DayGmv = 0.0)
    }

    @Test
    fun `upsert job handles GMV value with more than 2 decimal points`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>().id

        handle(listOf(GmvRecord(productOptionToken = productOptionToken, last180DayGmv = 123.4567)))

        // rounds up
        assertGmvValueWrittenToDb(productOptionToken, last180DayGmv = 123.46, last30DayGmv = 0.0)
    }

    @Test
    fun `upsert job handles empty records list`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>().id

        val jobRun = handle(listOf())

        assertThat(jobRun).isEqualTo(JobRun.done())
        assertGmvIsNotWrittenToDb(productOptionToken)
    }

    @Test
    fun `upsert job is idempotent when processing same value multiple times`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>().id

        repeat(3) {
            handle(listOf(GmvRecord(productOptionToken = productOptionToken, last180DayGmv = 177.0)))
        }

        assertGmvValueWrittenToDb(productOptionToken, last180DayGmv = 177.0, last30DayGmv = 0.0)
        assertOnlyOneRecordExists(productOptionToken)
    }

    @Test
    fun `upsert job persists gmv_30d when provided`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>().id

        handle(
            listOf(
                GmvRecord(productOptionToken = productOptionToken, last180DayGmv = 300.0, last30DayGmv = 42.5),
            ),
        )

        assertGmvValueWrittenToDb(productOptionToken, last180DayGmv = 300.0, last30DayGmv = 42.5)
    }

    @Test
    fun `upsert job leaves last30DGmv unchanged when message omits gmv_30d on update`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>().id
        handle(
            listOf(
                GmvRecord(productOptionToken = productOptionToken, last180DayGmv = 100.0, last30DayGmv = 55.0),
            ),
        )

        handle(listOf(GmvRecord(productOptionToken = productOptionToken, last180DayGmv = 200.0)))

        assertGmvValueWrittenToDb(productOptionToken, last180DayGmv = 200.0, last30DayGmv = 55.0)
    }

    private fun handle(records: List<GmvRecord>): JobRun {
        return handler.handle(ProductOptionGmvSyncUpsertJob(optionTokenToGmvRecords = records))
    }

    private fun assertGmvIsNotWrittenToDb(productOptionToken: String) {
        transactor.callPrimaryReadOnly { session ->
            assertThat(
                CatalogProductOptionGmvQueries.getGmvByProductOptionToken(
                    session = session,
                    productOptionToken = productOptionToken.toToken(),
                ),
            ).isNull()
        }
    }

    private fun assertGmvValueWrittenToDb(
        productOptionToken: String,
        last180DayGmv: Double,
        last30DayGmv: Double,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbCatalogProductOptionGmv = CatalogProductOptionGmvQueries.getGmvByProductOptionToken(
                session = session,
                productOptionToken = productOptionToken.toToken(),
            )!!

            with(dbCatalogProductOptionGmv) {
                assertThat(last180DGmv).isEqualTo(last180DayGmv)
                assertThat(last30DGmv).isEqualTo(last30DayGmv)
            }
        }
    }

    private fun assertOnlyOneRecordExists(productOptionToken: String) {
        transactor.callPrimaryReadOnly { session ->
            assertThat(
                CatalogProductOptionGmvQueries.findByTokens(
                    session = session,
                    optionTokens = listOf(productOptionToken.toToken()),
                ),
            ).hasSize(1)
        }
    }
}
