package com.faire.catalogs.units_sold_sync

import com.faire.catalogs.CatalogsAppConfig
import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.catalogs.CatalogsProductsPersistenceModule
import com.faire.catalogs.CatalogsSchemaValidatorModule
import com.faire.catalogs.persistence.NoopImageUpdater
import com.faire.catalogs.persistence.queries.ProductOptionUnitsSoldQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.cache.NoOpWireCacheUpdater
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCacheLocaleSpecificUpdater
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

private object ProductOptionUnitsSoldSyncUpsertJobHandlerTestModule : KAbstractModule() {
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
@TagProductArea(ProductArea.INVENTORY)
internal class ProductOptionUnitsSoldSyncUpsertJobHandlerComponentTest {
    @MiskTestModule
    private val module = ProductOptionUnitsSoldSyncUpsertJobHandlerTestModule

    @Inject
    private lateinit var handler: ProductOptionUnitsSoldSyncUpsertJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `upsert job writes units sold to product_option_units_sold table`() {
        val productOptionToken = randomProductOptionToken()

        handler.handle(
            ProductOptionUnitsSoldSyncUpsertJob(
                unitsSoldRecords = listOf(
                    UnitsSoldRecord(
                        productOptionToken = productOptionToken,
                        unitsSold7d = 5L,
                        unitsSold30d = 42L,
                        unitsSold90d = 100L,
                    ),
                ),
            ),
        )

        assertUnitsSoldInDb(productOptionToken, unitsSold7d = 5L, unitsSold30d = 42L, unitsSold90d = 100L)
    }

    @Test
    fun `upsert job preserves existing unitsSold90d when payload omits the field`() {
        val productOptionToken = randomProductOptionToken()
        // Seed an existing row with a non-zero unitsSold90d, then upsert a payload that omits the field.
        // The handler must preserve the existing value — overwriting it with the data-class default would be
        // silent data loss for pre-PR-3 in-flight / replayed messages once the DAG starts emitting L90D.
        handler.handle(
            ProductOptionUnitsSoldSyncUpsertJob(
                unitsSoldRecords = listOf(
                    UnitsSoldRecord(
                        productOptionToken = productOptionToken,
                        unitsSold7d = 5L,
                        unitsSold30d = 42L,
                        unitsSold90d = 250L,
                    ),
                ),
            ),
        )

        handler.handle(
            ProductOptionUnitsSoldSyncUpsertJob(
                unitsSoldRecords = listOf(
                    UnitsSoldRecord(
                        productOptionToken = productOptionToken,
                        unitsSold7d = 5L,
                        unitsSold30d = 42L,
                        // unitsSold90d omitted — handler must preserve the existing 250L
                    ),
                ),
            ),
        )

        assertUnitsSoldInDb(productOptionToken, unitsSold7d = 5L, unitsSold30d = 42L, unitsSold90d = 250L)
    }

    @Test
    fun `upsert job updates existing record on next sync`() {
        val productOptionToken = randomProductOptionToken()
        handler.handle(
            ProductOptionUnitsSoldSyncUpsertJob(
                unitsSoldRecords = listOf(
                    UnitsSoldRecord(
                        productOptionToken = productOptionToken,
                        unitsSold7d = 1L,
                        unitsSold30d = 2L,
                        unitsSold90d = 3L,
                    ),
                ),
            ),
        )

        handler.handle(
            ProductOptionUnitsSoldSyncUpsertJob(
                unitsSoldRecords = listOf(
                    UnitsSoldRecord(
                        productOptionToken = productOptionToken,
                        unitsSold7d = 10L,
                        unitsSold30d = 20L,
                        unitsSold90d = 30L,
                    ),
                ),
            ),
        )

        assertUnitsSoldInDb(productOptionToken, unitsSold7d = 10L, unitsSold30d = 20L, unitsSold90d = 30L)
    }

    @Test
    fun `findByToken returns entity with L7D, L30D, and L90D counts after upsert job`() {
        val productOptionToken = randomProductOptionToken()
        handler.handle(
            ProductOptionUnitsSoldSyncUpsertJob(
                unitsSoldRecords = listOf(
                    UnitsSoldRecord(
                        productOptionToken = productOptionToken,
                        unitsSold7d = 7L,
                        unitsSold30d = 30L,
                        unitsSold90d = 90L,
                    ),
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val row = ProductOptionUnitsSoldQueries.findByTokenOrNull(
                session = session,
                token = productOptionToken.toToken(),
            )!!
            assertThat(row.unitsSold7d).isEqualTo(7L)
            assertThat(row.unitsSold30d).isEqualTo(30L)
            assertThat(row.unitsSold90d).isEqualTo(90L)
        }
    }

    @Test
    fun `findByTokenOrNull returns null when no row exists`() {
        transactor.callPrimaryReadOnly { session ->
            assertThat(
                ProductOptionUnitsSoldQueries.findByTokenOrNull(
                    session = session,
                    token = randomProductOptionToken().toToken(),
                ),
            ).isNull()
        }
    }

    private fun randomProductOptionToken(): String {
        return Token.generate<PRODUCT_OPTION>().id
    }

    private fun assertUnitsSoldInDb(
        productOptionToken: String,
        unitsSold7d: Long,
        unitsSold30d: Long,
        unitsSold90d: Long,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val row = ProductOptionUnitsSoldQueries.findByTokenOrNull(
                session = session,
                token = productOptionToken.toToken(),
            )!!
            assertThat(row.unitsSold7d).isEqualTo(unitsSold7d)
            assertThat(row.unitsSold30d).isEqualTo(unitsSold30d)
            assertThat(row.unitsSold90d).isEqualTo(unitsSold90d)
        }
    }
}
