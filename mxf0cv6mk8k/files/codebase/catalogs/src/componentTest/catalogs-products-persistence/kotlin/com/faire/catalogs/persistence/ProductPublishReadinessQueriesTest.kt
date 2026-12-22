package com.faire.catalogs.persistence

import com.faire.catalogs.CatalogsAppConfig
import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.catalogs.CatalogsProductsPersistenceModule
import com.faire.catalogs.CatalogsSchemaValidatorModule
import com.faire.catalogs.persistence.entities.DbCatalogProductPublishReadiness
import com.faire.catalogs.persistence.queries.ProductPublishReadinessQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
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
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class ProductPublishReadinessQueriesTest {
    @MiskTestModule
    private val module = productPublishReadinessQueriesTestModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var publishReadinessFactory: DbCatalogProductPublishReadiness.Factory

    @Test
    fun `a saved publish readiness is read back by token and reflects later updates`() {
        val readyDraft = Token.generate<PRODUCT>()
        val draftMissingInfo = Token.generate<PRODUCT>()
        val firstComputedAt = DateTime(2026, 1, 1, 0, 0)
        val recomputedAt = DateTime(2026, 1, 2, 0, 0)
        transactor.callPrimary { session ->
            publishReadinessFactory.create(session, readyDraft, isReadyToPublish = true, computedAt = firstComputedAt)
            publishReadinessFactory.create(
                session,
                draftMissingInfo,
                isReadyToPublish = false,
                computedAt = firstComputedAt,
            )
        }
        transactor.callPrimary { session ->
            ProductPublishReadinessQueries.findByToken(session, draftMissingInfo)
                .update(isReadyToPublish = true, computedAt = recomputedAt)
        }

        val readinessByToken = transactor.callPrimaryReadOnly { session ->
            ProductPublishReadinessQueries.findByTokens(session, listOf(readyDraft, draftMissingInfo))
                .associate { it.token to (it.isReadyToPublish to it.computedAt) }
        }

        assertThat(readinessByToken).containsExactlyInAnyOrderEntriesOf(
            mapOf(readyDraft to (true to firstComputedAt), draftMissingInfo to (true to recomputedAt)),
        )
    }

    @Test
    fun `findByTokens returns nothing for a product whose readiness was never computed`() {
        val results = transactor.callPrimaryReadOnly { session ->
            ProductPublishReadinessQueries.findByTokens(session, listOf(Token.generate<PRODUCT>()))
        }

        assertThat(results).isEmpty()
    }
}

private fun productPublishReadinessQueriesTestModule(): KAbstractModule {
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
