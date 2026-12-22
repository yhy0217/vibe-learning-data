package com.faire.catalogs.persistence

import com.faire.catalogs.CatalogsAppConfig
import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.catalogs.CatalogsProductsPersistenceModule
import com.faire.catalogs.CatalogsSchemaValidatorModule
import com.faire.catalogs.persistence.entities.DbProductLeadTime
import com.faire.catalogs.persistence.queries.ProductLeadTimeQueries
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
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.exception.ConstraintViolationException
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING
import javax.persistence.PersistenceException

private fun dbProductLeadTimePersistenceTestModule(): KAbstractModule {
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

@MiskTest(startService = false)
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class DbProductLeadTimePersistenceTest {
    @MiskTestModule
    private val module = dbProductLeadTimePersistenceTestModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var factory: DbProductLeadTime.Factory

    @Test
    fun `findByProductToken returns lead time bounds`() {
        val productToken = Token.generate<PRODUCT>()

        transactor.callPrimary { session ->
            factory.create(
                session = session,
                productToken = productToken,
                lowerBoundLeadTimeDays = 3L,
                upperBoundLeadTimeDays = 7L,
            )
        }

        transactor.callPrimary { session ->
            val loaded = ProductLeadTimeQueries.findByProductToken(session, productToken)!!
            assertThat(loaded.lowerBoundLeadTimeDays).isEqualTo(3L)
            assertThat(loaded.upperBoundLeadTimeDays).isEqualTo(7L)
        }
    }

    @Test
    fun `findByProductToken excludes soft-deleted rows by default`() {
        val productToken = Token.generate<PRODUCT>()

        transactor.callPrimary { session ->
            val dbProductLeadTime = factory.create(
                session = session,
                productToken = productToken,
                lowerBoundLeadTimeDays = 3L,
                upperBoundLeadTimeDays = 7L,
            )
            dbProductLeadTime.delete()
            session.update(dbProductLeadTime)
        }

        transactor.callPrimaryReadOnly { session ->
            assertThat(ProductLeadTimeQueries.findByProductToken(session, productToken)).isNull()

            val deletedLeadTime = ProductLeadTimeQueries.findByProductToken(
                session = session,
                productToken = productToken,
                includeDeleted = true,
            )!!
            assertThat(deletedLeadTime.deleted).isTrue()
            assertThat(deletedLeadTime.lowerBoundLeadTimeDays).isEqualTo(3L)
            assertThat(deletedLeadTime.upperBoundLeadTimeDays).isEqualTo(7L)
        }
    }

    @Test
    fun `updateBounds after undelete persists through the session`() {
        val productToken = Token.generate<PRODUCT>()

        transactor.callPrimary { session ->
            val dbProductLeadTime = factory.create(
                session = session,
                productToken = productToken,
                lowerBoundLeadTimeDays = 3L,
                upperBoundLeadTimeDays = 7L,
            )
            dbProductLeadTime.delete()
            dbProductLeadTime.undelete()
            dbProductLeadTime.updateBounds(lowerBoundLeadTimeDays = 5L, upperBoundLeadTimeDays = 10L)
            session.update(dbProductLeadTime)
        }

        transactor.callPrimaryReadOnly { session ->
            val loaded = ProductLeadTimeQueries.findByProductToken(session, productToken)!!
            assertThat(loaded.lowerBoundLeadTimeDays).isEqualTo(5L)
            assertThat(loaded.upperBoundLeadTimeDays).isEqualTo(10L)
            assertThat(loaded.deleted).isFalse()
        }
    }

    @Test
    fun `each row gets a distinct generated numeric id`() {
        val productToken1 = Token.generate<PRODUCT>()
        val productToken2 = Token.generate<PRODUCT>()

        transactor.callPrimary { session ->
            factory.create(session = session, productToken = productToken1, lowerBoundLeadTimeDays = 3L)
            factory.create(session = session, productToken = productToken2, lowerBoundLeadTimeDays = 4L)
        }

        transactor.callPrimary { session ->
            val first = ProductLeadTimeQueries.findByProductToken(session, productToken1)!!
            val second = ProductLeadTimeQueries.findByProductToken(session, productToken2)!!
            // A real, non-stubbed id is what lets @LoggedEntity key per-row history reliably.
            assertThat(first.id.longValue()).isNotEqualTo(0L)
            assertThat(second.id.longValue()).isNotEqualTo(0L)
            assertThat(first.id).isNotEqualTo(second.id)
        }
    }

    @Test
    fun `findByProductTokens returns map keyed by product token`() {
        val productToken1 = Token.generate<PRODUCT>()
        val productToken2 = Token.generate<PRODUCT>()
        val missingProductToken = Token.generate<PRODUCT>()

        transactor.callPrimary { session ->
            factory.create(
                session = session,
                productToken = productToken1,
                lowerBoundLeadTimeDays = 1L,
                upperBoundLeadTimeDays = null,
            )
            factory.create(
                session = session,
                productToken = productToken2,
                lowerBoundLeadTimeDays = null,
                upperBoundLeadTimeDays = 5L,
            )
        }

        transactor.callPrimary { session ->
            val loadedByToken = ProductLeadTimeQueries.findByProductTokens(
                session = session,
                productTokens = setOf(productToken1, productToken2, missingProductToken),
            )
            assertThat(loadedByToken).hasSize(2)
            assertThat(loadedByToken.getValue(productToken1).lowerBoundLeadTimeDays).isEqualTo(1L)
            assertThat(loadedByToken.getValue(productToken2).upperBoundLeadTimeDays).isEqualTo(5L)
            assertThat(loadedByToken).doesNotContainKey(missingProductToken)
        }
    }

    @Test
    fun `findByProductTokens excludes soft-deleted rows`() {
        val activeProductToken = Token.generate<PRODUCT>()
        val deletedProductToken = Token.generate<PRODUCT>()

        transactor.callPrimary { session ->
            factory.create(
                session = session,
                productToken = activeProductToken,
                lowerBoundLeadTimeDays = 1L,
                upperBoundLeadTimeDays = 3L,
            )
            val deletedLeadTime = factory.create(
                session = session,
                productToken = deletedProductToken,
                lowerBoundLeadTimeDays = 2L,
                upperBoundLeadTimeDays = 4L,
            )
            deletedLeadTime.delete()
            session.update(deletedLeadTime)
        }

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                ProductLeadTimeQueries.findByProductTokens(
                    session = session,
                    productTokens = setOf(activeProductToken, deletedProductToken),
                ),
            ).containsOnlyKeys(activeProductToken)
        }
    }

    @Test
    fun `findByProductTokens returns empty map for empty input`() {
        transactor.callPrimary { session ->
            assertThat(ProductLeadTimeQueries.findByProductTokens(session, productTokens = setOf())).isEmpty()
        }
    }

    @Test
    fun `duplicate product_token violates unique constraint`() {
        val productToken = Token.generate<PRODUCT>()
        transactor.callPrimary { session ->
            factory.create(
                session = session,
                productToken = productToken,
                lowerBoundLeadTimeDays = 1L,
            )
        }

        assertThatThrownBy {
            transactor.callPrimary { session ->
                factory.create(
                    session = session,
                    productToken = productToken,
                    upperBoundLeadTimeDays = 2L,
                )
            }
        }
            .isInstanceOf(PersistenceException::class.java)
            .hasCauseInstanceOf(ConstraintViolationException::class.java)
    }

    @Test
    fun `both-null bounds violate check constraint when written around app validation`() {
        val productToken = Token.generate<PRODUCT>()

        assertThatThrownBy {
            transactor.callPrimary { session ->
                session.hibernateSession()
                    .createNativeQuery(
                        """
                        INSERT INTO product_lead_time (
                          id,
                          product_token,
                          lower_bound_lead_time_days,
                          upper_bound_lead_time_days
                        ) VALUES (unique_rowid(), :productToken, NULL, NULL)
                        """.trimIndent(),
                    )
                    .setParameter("productToken", productToken.id)
                    .executeUpdate()
            }
        }
            .isInstanceOf(PersistenceException::class.java)
            .hasCauseInstanceOf(ConstraintViolationException::class.java)
    }

    @Test
    fun `negative bounds violate check constraints`() {
        val productToken = Token.generate<PRODUCT>()

        assertThatThrownBy {
            transactor.callPrimary { session ->
                factory.create(
                    session = session,
                    productToken = productToken,
                    lowerBoundLeadTimeDays = -1L,
                )
            }
        }
            .isInstanceOf(PersistenceException::class.java)
            .hasCauseInstanceOf(ConstraintViolationException::class.java)

        assertThatThrownBy {
            transactor.callPrimary { session ->
                factory.create(
                    session = session,
                    productToken = Token.generate(),
                    upperBoundLeadTimeDays = -1L,
                )
            }
        }
            .isInstanceOf(PersistenceException::class.java)
            .hasCauseInstanceOf(ConstraintViolationException::class.java)
    }

    @Test
    fun `lower bound greater than upper bound violates check constraint`() {
        assertThatThrownBy {
            transactor.callPrimary { session ->
                factory.create(
                    session = session,
                    productToken = Token.generate(),
                    lowerBoundLeadTimeDays = 10L,
                    upperBoundLeadTimeDays = 5L,
                )
            }
        }
            .isInstanceOf(PersistenceException::class.java)
            .hasCauseInstanceOf(ConstraintViolationException::class.java)
    }
}
