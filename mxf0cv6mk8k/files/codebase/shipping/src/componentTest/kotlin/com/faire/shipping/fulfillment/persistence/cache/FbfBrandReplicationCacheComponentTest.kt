package com.faire.shipping.fulfillment.persistence.cache

import com.faire.api.isIllegalStateException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.FakeRedisOnlyCacheProvider
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.SecretString
import com.faire.persistence.SqlStatementCountTestModule
import com.faire.persistence.SqlStatementCounter
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.persistence.Transactor
import com.faire.shipments.ShippingAppName.SHIPPING_APP_NAME
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.ShippingAppConfig
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCredentials
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCredentialsQueries
import com.faire.shipping.proto.FulfillmentVendor
import com.google.inject.multibindings.Multibinder
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FbfBrandReplicationCacheComponentTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            val config = MiskConfig.load<ShippingAppConfig>(SHIPPING_APP_NAME, TESTING)
            install(ConfigModule.create(SHIPPING_APP_NAME, config))
            install(
                Modules.override(
                    BaseFaireMiskTestModule(
                        serviceName = SHIPPING_APP_NAME,
                        webConfig = config.web,
                        installSettings = true,
                        installNoopStringTranslator = true,
                    ),
                ).with(
                    object : KAbstractModule() {
                        override fun configure() {
                            bind<RedisOnlyCacheProvider>().toInstance(FakeRedisOnlyCacheProvider())
                        }
                    },
                ),
            )
            install(TestCockroachDbModule(SHIPPING_APP_NAME, migrationResourcePath = SHIPPING_CRDB_MIGRATION_PATH))
            install(TestCrdbDefaultCustomModuleAddOn)
            install(SqlStatementCountTestModule)
            install(FulfillmentEntitiesModule)
            install(ShippingCrdbSchemaSuppressionsModule)
            install(FbfBrandReplicationCacheHibernateModule)
            Multibinder.newSetBinder(
                binder(),
                typeLiteral<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>>(),
            )
        }
    }

    @Inject
    private lateinit var cache: FbfBrandReplicationCache

    @Inject
    private lateinit var dbFulfillmentCredentialsFactory: DbFulfillmentCredentials.Factory

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var sqlStatementCounter: SqlStatementCounter

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `inserting fulfillment credentials invalidates negative cache entry after commit`() {
        val now = clock.currentDateTime()
        val brandToken = Token.generate<BRAND>()

        assertThat(cache.filterFbfBrands(listOf(brandToken))).isEmpty()

        transactor.callPrimary { session ->
            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("access_token"),
                refreshToken = SecretString("refresh_token"),
                accessTokenExpiresAt = now.plusHours(1),
                refreshTokenExpiresAt = now.plusDays(29),
            )
        }

        assertThat(cache.filterFbfBrands(listOf(brandToken))).containsExactly(brandToken)
    }

    @Test
    fun `unlinking fulfillment credentials invalidates positive cache entry after commit`() {
        val now = clock.currentDateTime()
        val brandToken = Token.generate<BRAND>()

        transactor.callPrimary { session ->
            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("access_token"),
                refreshToken = SecretString("refresh_token"),
                accessTokenExpiresAt = now.plusHours(1),
                refreshTokenExpiresAt = now.plusDays(29),
            )
        }

        assertThat(cache.filterFbfBrands(listOf(brandToken))).containsExactly(brandToken)

        transactor.callPrimary { session ->
            val credentials = FulfillmentCredentialsQueries.singleOrNullByBrandToken(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )!!
            credentials.unlink(now)
            session.update(credentials)
        }

        assertThat(cache.filterFbfBrands(listOf(brandToken))).isEmpty()
    }

    @Test
    fun `re-linking fulfillment credentials invalidates negative cache entry after commit`() {
        val now = clock.currentDateTime()
        val brandToken = Token.generate<BRAND>()

        transactor.callPrimary { session ->
            val credentials = dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("access_token"),
                refreshToken = SecretString("refresh_token"),
                accessTokenExpiresAt = now.plusHours(1),
                refreshTokenExpiresAt = now.plusDays(29),
            )
            credentials.unlink(now)
            session.update(credentials)
        }

        assertThat(cache.filterFbfBrands(listOf(brandToken))).isEmpty()

        transactor.callPrimary { session ->
            dbFulfillmentCredentialsFactory.createOrUpdate(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("new_access_token"),
                refreshToken = SecretString("new_refresh_token"),
                accessTokenExpiresAt = now.plusHours(2),
                refreshTokenExpiresAt = now.plusDays(30),
                vendorChannelId = null,
            )
        }

        assertThat(cache.filterFbfBrands(listOf(brandToken))).containsExactly(brandToken)
    }

    @Test
    fun `rolled back insert does not invalidate cached negative entry`() {
        val now = clock.currentDateTime()
        val brandToken = Token.generate<BRAND>()

        assertThat(cache.filterFbfBrands(listOf(brandToken))).isEmpty()

        assertThatThrownBy {
            transactor.callPrimary { session ->
                dbFulfillmentCredentialsFactory.create(
                    session = session,
                    brandToken = brandToken,
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                    accessToken = SecretString("access_token"),
                    refreshToken = SecretString("refresh_token"),
                    accessTokenExpiresAt = now.plusHours(1),
                    refreshTokenExpiresAt = now.plusDays(29),
                )
                error("force rollback")
            }
        }.isIllegalStateException("force rollback")

        val afterRollback = sqlStatementCounter.count {
            cache.filterFbfBrands(listOf(brandToken))
        }
        assertThat(afterRollback.result).isEmpty()
        assertThat(afterRollback.selects).isEqualTo(0)
    }

    @Test
    fun `filterFbfBrands skips database on positive and negative cache hits and loads only uncached brands`() {
        val now = clock.currentDateTime()
        val activeBrand = Token.generate<BRAND>()
        val nonFbfBrand = Token.generate<BRAND>()
        val uncachedActiveBrand = Token.generate<BRAND>()

        transactor.callPrimary { session ->
            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = activeBrand,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("access_token"),
                refreshToken = SecretString("refresh_token"),
                accessTokenExpiresAt = now.plusHours(1),
                refreshTokenExpiresAt = now.plusDays(29),
            )
            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = uncachedActiveBrand,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("access_token"),
                refreshToken = SecretString("refresh_token"),
                accessTokenExpiresAt = now.plusHours(1),
                refreshTokenExpiresAt = now.plusDays(29),
            )
        }

        val emptyInput = sqlStatementCounter.count {
            cache.filterFbfBrands(listOf())
        }
        assertThat(emptyInput.result).isEmpty()
        assertThat(emptyInput.selects).isEqualTo(0)

        val coldLoad = sqlStatementCounter.count {
            cache.filterFbfBrands(listOf(activeBrand, activeBrand, nonFbfBrand))
        }
        assertThat(coldLoad.result).containsExactly(activeBrand)
        assertThat(coldLoad.selects).isEqualTo(1)

        val cacheHit = sqlStatementCounter.count {
            cache.filterFbfBrands(listOf(activeBrand, nonFbfBrand))
        }
        assertThat(cacheHit.result).containsExactly(activeBrand)
        assertThat(cacheHit.selects).isEqualTo(0)

        val partialMiss = sqlStatementCounter.count {
            cache.filterFbfBrands(listOf(activeBrand, nonFbfBrand, uncachedActiveBrand))
        }
        assertThat(partialMiss.result).containsExactlyInAnyOrder(activeBrand, uncachedActiveBrand)
        assertThat(partialMiss.selects).isEqualTo(1)
    }

    @Test
    fun `updating non-unlinkedAt fields on fulfillment credentials does not invalidate cached positive entry`() {
        val now = clock.currentDateTime()
        val brandToken = Token.generate<BRAND>()

        transactor.callPrimary { session ->
            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("access_token"),
                refreshToken = SecretString("refresh_token"),
                accessTokenExpiresAt = now.plusHours(1),
                refreshTokenExpiresAt = now.plusDays(29),
            )
        }

        assertThat(cache.filterFbfBrands(listOf(brandToken))).containsExactly(brandToken)

        transactor.callPrimary { session ->
            val credentials = FulfillmentCredentialsQueries.singleOrNullByBrandToken(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )!!
            credentials.setCredentials(
                newAccessToken = SecretString("refreshed_access_token"),
                newRefreshToken = SecretString("refreshed_refresh_token"),
                newAccessTokenExpiresAt = now.plusHours(2),
                newRefreshTokenExpiresAt = now.plusDays(30),
                refreshTime = now,
            )
            session.update(credentials)
        }

        val afterRefresh = sqlStatementCounter.count {
            cache.filterFbfBrands(listOf(brandToken))
        }
        assertThat(afterRefresh.result).containsExactly(brandToken)
        assertThat(afterRefresh.selects).isEqualTo(0)
    }

    @Test
    fun `inserting unknown vendor credentials does not invalidate cached negative entry`() {
        val now = clock.currentDateTime()
        val brandToken = Token.generate<BRAND>()

        assertThat(cache.filterFbfBrands(listOf(brandToken))).isEmpty()

        transactor.callPrimary { session ->
            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.FULFILLMENT_VENDOR_UNKNOWN,
                accessToken = SecretString("access_token"),
                refreshToken = null,
                accessTokenExpiresAt = now.plusHours(1),
                refreshTokenExpiresAt = null,
            )
        }

        val afterInsert = sqlStatementCounter.count {
            cache.filterFbfBrands(listOf(brandToken))
        }
        assertThat(afterInsert.result).isEmpty()
        assertThat(afterInsert.selects).isEqualTo(0)
    }

    @Test
    fun `deleting fulfillment credentials invalidates positive cache entry after commit`() {
        val now = clock.currentDateTime()
        val brandToken = Token.generate<BRAND>()

        transactor.callPrimary { session ->
            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("access_token"),
                refreshToken = SecretString("refresh_token"),
                accessTokenExpiresAt = now.plusHours(1),
                refreshTokenExpiresAt = now.plusDays(29),
            )
        }

        assertThat(cache.filterFbfBrands(listOf(brandToken))).containsExactly(brandToken)

        transactor.callPrimary { session ->
            val credentials = FulfillmentCredentialsQueries.singleOrNullByBrandToken(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )!!
            session.delete(credentials)
        }

        val afterDelete = sqlStatementCounter.count {
            cache.filterFbfBrands(listOf(brandToken))
        }
        assertThat(afterDelete.result).isEmpty()
        assertThat(afterDelete.selects).isEqualTo(1)
    }
}
