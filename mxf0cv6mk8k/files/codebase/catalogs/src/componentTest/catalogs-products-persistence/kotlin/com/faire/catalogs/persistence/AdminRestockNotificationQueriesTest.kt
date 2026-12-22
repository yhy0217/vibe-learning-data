package com.faire.catalogs.persistence

import com.faire.catalogs.CatalogsAppConfig
import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.catalogs.CatalogsProductsPersistenceModule
import com.faire.catalogs.CatalogsSchemaValidatorModule
import com.faire.catalogs.persistence.restock.entities.DbAdminRestockNotification
import com.faire.catalogs.persistence.restock.queries.AdminRestockNotificationQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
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
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING
import javax.persistence.PersistenceException

private fun adminRestockNotificationQueriesTestModule(): KAbstractModule {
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

@MiskTest(startService = true)
@TagProductArea(ProductArea.UPMARKET_PLUS)
internal class AdminRestockNotificationQueriesTest {
    @MiskTestModule
    private val module = adminRestockNotificationQueriesTestModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var adminRestockNotificationFactory: DbAdminRestockNotification.Factory

    @Test
    fun `create persists all fields as an active subscription`() {
        val adminUserToken = Token.generate<USER>()
        val retailerToken = Token.generate<RETAILER>()
        val optionToken = Token.generate<PRODUCT_OPTION>()

        transactor.callPrimary { session ->
            adminRestockNotificationFactory.create(
                session = session,
                adminUserToken = adminUserToken,
                slackUserId = "U123",
                retailerToken = retailerToken,
                productOptionToken = optionToken,
            )
        }

        val found = transactor.callPrimaryReadOnly { session ->
            AdminRestockNotificationQueries.findActiveByProductOptionTokens(session, listOf(optionToken))
        }
        assertThat(found).hasSize(1)
        assertThat(found.single().adminUserToken).isEqualTo(adminUserToken)
        assertThat(found.single().slackUserId).isEqualTo("U123")
        assertThat(found.single().retailerToken).isEqualTo(retailerToken)
        assertThat(found.single().completedAt).isNull()
        assertThat(found.single().createdAt).isNotNull()
    }

    @Test
    fun `findActiveByProductOptionTokens returns only active rows of the requested options`() {
        val requested = Token.generate<PRODUCT_OPTION>()
        val completed = Token.generate<PRODUCT_OPTION>()
        val unrequested = Token.generate<PRODUCT_OPTION>()

        transactor.callPrimary { session ->
            adminRestockNotificationFactory.create(
                session = session,
                adminUserToken = Token.generate(),
                slackUserId = "U1",
                retailerToken = Token.generate(),
                productOptionToken = requested,
            )
            adminRestockNotificationFactory.create(
                session = session,
                adminUserToken = Token.generate(),
                slackUserId = "U1",
                retailerToken = Token.generate(),
                productOptionToken = completed,
            )
            adminRestockNotificationFactory.create(
                session = session,
                adminUserToken = Token.generate(),
                slackUserId = "U1",
                retailerToken = Token.generate(),
                productOptionToken = unrequested,
            )
        }
        transactor.callPrimary { session ->
            val subscriptions = AdminRestockNotificationQueries.findActiveByProductOptionTokens(session, listOf(completed))
            AdminRestockNotificationQueries.markComplete(session, subscriptions, DateTime(2026, 12, 1, 10, 0))
        }

        val found = transactor.callPrimaryReadOnly { session ->
            AdminRestockNotificationQueries.findActiveByProductOptionTokens(session, listOf(requested, completed))
        }
        assertThat(found.map { it.productOptionToken }).containsExactly(requested)
    }

    @Test
    fun `markComplete sets completedAt and excludes the subscription from active results`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val completedAt = DateTime(2026, 12, 1, 10, 0)
        transactor.callPrimary { session ->
            adminRestockNotificationFactory.create(
                session = session,
                adminUserToken = Token.generate(),
                slackUserId = "U1",
                retailerToken = Token.generate(),
                productOptionToken = optionToken,
            )
            adminRestockNotificationFactory.create(
                session = session,
                adminUserToken = Token.generate(),
                slackUserId = "U2",
                retailerToken = Token.generate(),
                productOptionToken = optionToken,
            )
        }

        transactor.callPrimary { session ->
            val active = AdminRestockNotificationQueries.findActiveByProductOptionTokens(session, listOf(optionToken))
            AdminRestockNotificationQueries.markComplete(session, active.filter { it.slackUserId == "U1" }, completedAt)
        }

        val remaining = transactor.callPrimaryReadOnly { session ->
            AdminRestockNotificationQueries.findActiveByProductOptionTokens(session, listOf(optionToken))
        }
        assertThat(remaining.map { it.slackUserId }).containsExactly("U2")
    }

    @Test
    fun `findActiveForUpdate returns the admin's active subscriptions to the option across retailers`() {
        val adminUserToken = Token.generate<USER>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val firstRetailer = Token.generate<RETAILER>()
        val secondRetailer = Token.generate<RETAILER>()
        val completedRetailer = Token.generate<RETAILER>()
        transactor.callPrimary { session ->
            for (retailerToken in listOf(firstRetailer, secondRetailer, completedRetailer)) {
                adminRestockNotificationFactory.create(
                    session = session,
                    adminUserToken = adminUserToken,
                    slackUserId = "U1",
                    retailerToken = retailerToken,
                    productOptionToken = optionToken,
                )
            }
            adminRestockNotificationFactory.create(
                session = session,
                adminUserToken = Token.generate(),
                slackUserId = "U2",
                retailerToken = firstRetailer,
                productOptionToken = optionToken,
            )
            adminRestockNotificationFactory.create(
                session = session,
                adminUserToken = adminUserToken,
                slackUserId = "U1",
                retailerToken = firstRetailer,
                productOptionToken = Token.generate(),
            )
        }
        transactor.callPrimary { session ->
            val completed = AdminRestockNotificationQueries.findActive(
                session = session,
                adminUserToken = adminUserToken,
                retailerToken = completedRetailer,
                productOptionToken = optionToken,
            )
            AdminRestockNotificationQueries.markComplete(session, listOfNotNull(completed), DateTime(2026, 12, 1, 10, 0))
        }

        val found = transactor.callPrimary { session ->
            AdminRestockNotificationQueries.findActiveForUpdate(session, adminUserToken, optionToken)
        }

        assertThat(found.map { it.retailerToken }).containsExactlyInAnyOrder(firstRetailer, secondRetailer)
    }

    @Test
    fun `a user can subscribe again for the same retailer and option once the previous subscription completed`() {
        val adminUserToken = Token.generate<USER>()
        val retailerToken = Token.generate<RETAILER>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        transactor.callPrimary { session ->
            adminRestockNotificationFactory.create(
                session = session,
                adminUserToken = adminUserToken,
                slackUserId = "U1",
                retailerToken = retailerToken,
                productOptionToken = optionToken,
            )
        }
        transactor.callPrimary { session ->
            val active = AdminRestockNotificationQueries.findActiveByProductOptionTokens(session, listOf(optionToken))
            AdminRestockNotificationQueries.markComplete(session, active, DateTime(2026, 12, 1, 10, 0))
        }

        transactor.callPrimary { session ->
            adminRestockNotificationFactory.create(
                session = session,
                adminUserToken = adminUserToken,
                slackUserId = "U1",
                retailerToken = retailerToken,
                productOptionToken = optionToken,
            )
        }

        val active = transactor.callPrimaryReadOnly { session ->
            AdminRestockNotificationQueries.findActiveByProductOptionTokens(session, listOf(optionToken))
        }
        assertThat(active).hasSize(1)
        assertThat(active.single().completedAt).isNull()
    }

    @Test
    fun `a user cannot subscribe twice for the same retailer and option while one is active`() {
        val adminUserToken = Token.generate<USER>()
        val retailerToken = Token.generate<RETAILER>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        transactor.callPrimary { session ->
            adminRestockNotificationFactory.create(
                session = session,
                adminUserToken = adminUserToken,
                slackUserId = "U1",
                retailerToken = retailerToken,
                productOptionToken = optionToken,
            )
        }

        assertThatThrownBy {
            transactor.callPrimary { session ->
                adminRestockNotificationFactory.create(
                    session = session,
                    adminUserToken = adminUserToken,
                    slackUserId = "U1",
                    retailerToken = retailerToken,
                    productOptionToken = optionToken,
                )
            }
        }.isInstanceOfAny(ConstraintViolationException::class.java, PersistenceException::class.java)
    }
}
