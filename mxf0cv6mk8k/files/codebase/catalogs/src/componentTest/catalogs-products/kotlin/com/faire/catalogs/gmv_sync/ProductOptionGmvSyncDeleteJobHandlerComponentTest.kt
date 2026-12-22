package com.faire.catalogs.gmv_sync

import com.faire.catalogs.CatalogsAppConfig
import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.catalogs.CatalogsProductsPersistenceModule
import com.faire.catalogs.CatalogsSchemaValidatorModule
import com.faire.catalogs.persistence.NoopImageUpdater
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionGmv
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

private object ProductOptionGmvSyncDeleteJobHandlerTestModule : KAbstractModule() {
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
internal class ProductOptionGmvSyncDeleteJobHandlerComponentTest {
    @MiskTestModule
    private val module = ProductOptionGmvSyncDeleteJobHandlerTestModule

    @Inject
    private lateinit var handler: ProductOptionGmvSyncDeleteJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `delete job removes record from product_option_gmv table`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>().id
        createGmvRecord(productOptionToken, 177.0)
        assertGmvValueWrittenToDb(productOptionToken, gmv = 177.0)

        val jobRun = handle(listOf(productOptionToken))

        assertThat(jobRun).isEqualTo(JobRun.done())
        assertGmvIsNotWrittenToDb(productOptionToken)
    }

    @Test
    fun `delete job handles non-existent records gracefully`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>().id

        val jobRun = handle(listOf(productOptionToken))

        assertThat(jobRun).isEqualTo(JobRun.done())
        assertGmvIsNotWrittenToDb(productOptionToken)
    }

    @Test
    fun `delete job processes multiple records correctly`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>().id
        val option2Token = Token.generate<PRODUCT_OPTION>().id
        createGmvRecord(productOptionToken, 100.0)
        createGmvRecord(option2Token, 200.0)
        assertGmvValueWrittenToDb(productOptionToken, gmv = 100.0)
        assertGmvValueWrittenToDb(option2Token, gmv = 200.0)

        handle(listOf(productOptionToken, option2Token))

        assertGmvIsNotWrittenToDb(productOptionToken)
        assertGmvIsNotWrittenToDb(option2Token)
    }

    @Test
    fun `delete job handles empty tokens list`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>().id
        createGmvRecord(productOptionToken, 177.0)
        assertGmvValueWrittenToDb(productOptionToken, gmv = 177.0)

        handle(listOf())

        assertGmvValueWrittenToDb(productOptionToken, gmv = 177.0)
    }

    @Test
    fun `delete job is idempotent when processing same token multiple times`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>().id
        createGmvRecord(productOptionToken, 177.0)
        assertGmvValueWrittenToDb(productOptionToken, gmv = 177.0)

        repeat(3) {
            handle(listOf(productOptionToken))
        }

        assertGmvIsNotWrittenToDb(productOptionToken)
    }

    @Test
    fun `delete job only deletes specified records`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>().id
        val option2Token = Token.generate<PRODUCT_OPTION>().id
        createGmvRecord(productOptionToken, 100.0)
        createGmvRecord(option2Token, 200.0)
        assertGmvValueWrittenToDb(productOptionToken, gmv = 100.0)
        assertGmvValueWrittenToDb(option2Token, gmv = 200.0)

        handle(listOf(productOptionToken))

        assertGmvIsNotWrittenToDb(productOptionToken)
        assertGmvValueWrittenToDb(option2Token, gmv = 200.0)
    }

    private fun handle(tokens: List<String>): JobRun {
        return handler.handle(ProductOptionGmvSyncDeleteJob(productOptionTokens = tokens))
    }

    private fun createGmvRecord(tokenString: String, gmv: Double) {
        transactor.callPrimary { session ->
            session.save(
                DbCatalogProductOptionGmv(
                    productOptionToken = tokenString.toToken(),
                    last180DGmv = gmv,
                ),
            )
        }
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

    private fun assertGmvValueWrittenToDb(productOptionToken: String, gmv: Double) {
        transactor.callPrimaryReadOnly { session ->
            val dbCatalogProductOptionGmv = CatalogProductOptionGmvQueries.getGmvByProductOptionToken(
                session = session,
                productOptionToken = productOptionToken.toToken(),
            )

            assertThat(dbCatalogProductOptionGmv).isNotNull()
            assertThat(dbCatalogProductOptionGmv!!.last180DGmv).isEqualTo(gmv)
        }
    }
}
