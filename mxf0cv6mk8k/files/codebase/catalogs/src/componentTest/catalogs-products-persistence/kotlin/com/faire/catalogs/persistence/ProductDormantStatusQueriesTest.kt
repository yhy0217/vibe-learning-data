package com.faire.catalogs.persistence

import com.faire.catalogs.CatalogsAppConfig
import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.catalogs.CatalogsProductsPersistenceModule
import com.faire.catalogs.CatalogsSchemaValidatorModule
import com.faire.catalogs.persistence.entities.DbCatalogProductDormantStatus
import com.faire.catalogs.persistence.queries.ProductDormantStatusQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.NoOpWireCacheUpdater
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCacheLocaleSpecificUpdater
import com.faire.core.dataimport.ImportedEntityWriteEnforcer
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
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class ProductDormantStatusQueriesTest {
    @MiskTestModule
    private val module = productDormantStatusQueriesTestModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var writeEnforcer: ImportedEntityWriteEnforcer

    @Test
    fun `findByTokens returns only the requested subset of seeded rows`() {
        val eligibleToken = Token.generate<PRODUCT>()
        val ineligibleToken = Token.generate<PRODUCT>()
        val unrequestedToken = Token.generate<PRODUCT>()
        val computedAt = DateTime(2026, 1, 1, 0, 0)

        writeEnforcer.allowImportedEntityWrites {
            transactor.callPrimary { session ->
                session.save(
                    DbCatalogProductDormantStatus(
                        productToken = eligibleToken,
                        isDormantEligible = true,
                        computedAt = computedAt,
                    ),
                )
                session.save(
                    DbCatalogProductDormantStatus(
                        productToken = ineligibleToken,
                        isDormantEligible = false,
                        computedAt = computedAt,
                    ),
                )
                session.save(
                    DbCatalogProductDormantStatus(
                        productToken = unrequestedToken,
                        isDormantEligible = true,
                        computedAt = computedAt,
                    ),
                )
            }
        }

        val results = transactor.callPrimaryReadOnly { session ->
            ProductDormantStatusQueries.findByTokens(session, listOf(eligibleToken, ineligibleToken))
        }

        assertThat(results.map { it.token }).containsExactlyInAnyOrder(eligibleToken, ineligibleToken)
        assertThat(results.first { it.token == eligibleToken }.isDormantEligible).isTrue()
        assertThat(results.first { it.token == ineligibleToken }.isDormantEligible).isFalse()
        assertThat(results).allSatisfy { result ->
            assertThat(result.computedAt).isEqualTo(computedAt)
        }
    }

    @Test
    fun `findByTokens returns nothing for a product that has not been synced`() {
        val neverSyncedToken = Token.generate<PRODUCT>()

        val results = transactor.callPrimaryReadOnly { session ->
            ProductDormantStatusQueries.findByTokens(session, listOf(neverSyncedToken))
        }

        assertThat(results).isEmpty()
    }
}

private fun productDormantStatusQueriesTestModule(): KAbstractModule {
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

            bind<WireAdapter>().to<UncachedWireAdapter>()
            bind<WireCacheLocaleSpecificUpdater>().to<NoOpWireCacheUpdater>()
            bind<ImageUpdater>().toInstance(NoopImageUpdater)
        }
    }
}
