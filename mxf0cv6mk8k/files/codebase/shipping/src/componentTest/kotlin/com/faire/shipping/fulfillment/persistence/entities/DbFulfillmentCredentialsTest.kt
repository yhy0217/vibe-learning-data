package com.faire.shipping.fulfillment.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.ReadSession
import com.faire.persistence.SecretString
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCredentialsQueries
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class DbFulfillmentCredentialsTest {
    @get:Rule
    val rule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            TestCrdbDefaultCustomModuleAddOn,
            FulfillmentEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
        )
        .build()

    @Inject
    private lateinit var dbFulfillmentCredentialsFactory: DbFulfillmentCredentials.Factory

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `createOrUpdate creates a new DbFulfillmentCredentials if no matching entry is found`() {
        val now = clock.currentDateTime()
        val existing = transactor.callPrimary { session ->
            FulfillmentCredentialsQueries.singleOrNullByBrandToken(session, "b_abc123".toToken(), FulfillmentVendor.SHIPBOB)
        }
        assertThat(existing).isNull()

        transactor.callPrimary { session ->
            dbFulfillmentCredentialsFactory.createOrUpdate(
                session = session,
                brandToken = "b_abc123".toToken(),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("access_token"),
                refreshToken = SecretString("refresh_token"),
                accessTokenExpiresAt = now,
                refreshTokenExpiresAt = now,
                vendorChannelId = null,
            )
        }

        transactor.callPrimary { session ->
            with(singleCredentialInTable(session)) {
                assertThat(token).isNotNull()
                assertThat(brandToken.id).isEqualTo("b_abc123")
                assertThat(fulfillmentVendor).isEqualTo(FulfillmentVendor.SHIPBOB)
            }
        }
    }

    @Test
    fun `createOrUpdate updates an existing DbFulfillmentCredentials if a matching entry is found`() {
        val now = clock.currentDateTime()
        val original = transactor.callPrimary { session ->
            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = "b_abc123".toToken(),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("original_access_token"),
                refreshToken = SecretString("original_refresh_token"),
                accessTokenExpiresAt = now,
                refreshTokenExpiresAt = now,
            )
        }

        transactor.callPrimary { session ->
            dbFulfillmentCredentialsFactory.createOrUpdate(
                session = session,
                brandToken = "b_abc123".toToken(),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("updated_access_token"),
                refreshToken = SecretString("updated_refresh_token"),
                accessTokenExpiresAt = now,
                refreshTokenExpiresAt = now,
                vendorChannelId = null,
            )
        }

        transactor.callPrimary { session ->
            with(singleCredentialInTable(session)) {
                assertThat(token).isEqualTo(original.token)
                assertThat(brandToken.id).isEqualTo("b_abc123")
                assertThat(fulfillmentVendor).isEqualTo(FulfillmentVendor.SHIPBOB)
                assertThat(accessToken!!.value).isEqualTo("updated_access_token")
                assertThat(refreshToken!!.value).isEqualTo("updated_refresh_token")
            }
        }
    }

    @Test
    fun `listBrandTokensWithValidAuth uses refresh token expiry and filters by vendor`() {
        val now = clock.currentDateTime()
        val validRefreshBrand: Token<BRAND> = "b_valid_refresh".toToken()
        val noExpiryBrand: Token<BRAND> = "b_no_expiry".toToken()

        transactor.callPrimary { session ->
            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = validRefreshBrand,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("access_token"),
                refreshToken = SecretString("refresh_token"),
                accessTokenExpiresAt = now.minusHours(1),
                refreshTokenExpiresAt = now.plusDays(29),
            )
        }
        transactor.callPrimary { session ->
            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = "b_expired_refresh".toToken(),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("access_token"),
                refreshToken = SecretString("refresh_token"),
                accessTokenExpiresAt = now.minusHours(1),
                refreshTokenExpiresAt = now.minusDays(1),
            )
        }
        transactor.callPrimary { session ->
            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = noExpiryBrand,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("access_token"),
                refreshToken = null,
                accessTokenExpiresAt = now.minusHours(1),
                refreshTokenExpiresAt = null,
            )
            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = Token.generate<BRAND>(),
                fulfillmentVendor = FulfillmentVendor.FULFILLMENT_VENDOR_UNKNOWN,
                accessToken = SecretString("access_token"),
                refreshToken = null,
                accessTokenExpiresAt = now.minusHours(1),
                refreshTokenExpiresAt = null,
            )
        }

        val result = transactor.callReplicaReadOnly { session ->
            FulfillmentCredentialsQueries.listBrandTokensWithValidAuth(
                session = session,
                now = now,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
        }

        assertThat(result).containsExactlyInAnyOrder(validRefreshBrand, noExpiryBrand)
    }

    @Test
    fun `existsByBrandTokensWithValidAuth uses refresh token expiry`() {
        val now = clock.currentDateTime()
        val validRefreshBrand: Token<BRAND> = "b_valid".toToken()
        val expiredRefreshBrand: Token<BRAND> = "b_expired".toToken()
        val notQueriedBrand: Token<BRAND> = "b_not_queried".toToken()

        transactor.callPrimary { session ->
            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = validRefreshBrand,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("access_token"),
                refreshToken = SecretString("refresh_token"),
                accessTokenExpiresAt = now.minusHours(1),
                refreshTokenExpiresAt = now.plusDays(29),
            )
        }
        transactor.callPrimary { session ->
            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = expiredRefreshBrand,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("access_token"),
                refreshToken = SecretString("refresh_token"),
                accessTokenExpiresAt = now.minusHours(1),
                refreshTokenExpiresAt = now.minusDays(1),
            )
        }
        transactor.callPrimary { session ->
            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = notQueriedBrand,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("access_token"),
                refreshToken = SecretString("refresh_token"),
                accessTokenExpiresAt = now.plusHours(1),
                refreshTokenExpiresAt = now.plusDays(29),
            )
        }

        val result = transactor.callReplicaReadOnly { session ->
            FulfillmentCredentialsQueries.existsByBrandTokensWithValidAuth(
                session = session,
                brandTokens = setOf(validRefreshBrand, expiredRefreshBrand),
                now = now,
            )
        }

        assertThat(result).containsExactly(validRefreshBrand)
    }

    @Test
    fun `findLinkedBrandTokens returns active and expired credentials and excludes unlinked and unknown vendor`() {
        val now = clock.currentDateTime()
        val activeBrand = Token.generate<BRAND>()
        val expiredBrand = Token.generate<BRAND>()
        val unlinkedBrand = Token.generate<BRAND>()
        val unknownVendorBrand = Token.generate<BRAND>()
        val noCredentialsBrand = Token.generate<BRAND>()
        val notQueriedBrand = Token.generate<BRAND>()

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
                brandToken = expiredBrand,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("access_token"),
                refreshToken = SecretString("refresh_token"),
                accessTokenExpiresAt = now.minusHours(1),
                refreshTokenExpiresAt = now.minusDays(1),
            )
            val unlinked = dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = unlinkedBrand,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("access_token"),
                refreshToken = SecretString("refresh_token"),
                accessTokenExpiresAt = now.plusHours(1),
                refreshTokenExpiresAt = now.plusDays(29),
            )
            unlinked.unlink(now)
            session.update(unlinked)
            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = unknownVendorBrand,
                fulfillmentVendor = FulfillmentVendor.FULFILLMENT_VENDOR_UNKNOWN,
                accessToken = SecretString("access_token"),
                refreshToken = null,
                accessTokenExpiresAt = now.plusHours(1),
                refreshTokenExpiresAt = null,
            )
            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = notQueriedBrand,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("access_token"),
                refreshToken = SecretString("refresh_token"),
                accessTokenExpiresAt = now.plusHours(1),
                refreshTokenExpiresAt = now.plusDays(29),
            )
        }

        val result = transactor.callReplicaReadOnly { session ->
            FulfillmentCredentialsQueries.findLinkedBrandTokens(
                session = session,
                brandTokens = setOf(activeBrand, expiredBrand, unlinkedBrand, unknownVendorBrand, noCredentialsBrand),
            )
        }
        val emptyResult = transactor.callReplicaReadOnly { session ->
            FulfillmentCredentialsQueries.findLinkedBrandTokens(
                session = session,
                brandTokens = setOf(),
            )
        }

        assertThat(result).containsExactlyInAnyOrder(activeBrand, expiredBrand)
        assertThat(emptyResult).isEmpty()
    }

    @Test
    fun `findLinkedBrandTokens returns linked brands across multiple IN-clause chunks`() {
        val now = clock.currentDateTime()
        val allBrandTokens = List(FulfillmentCredentialsQueries.IN_CLAUSE_CHUNK_SIZE + 1) { Token.generate<BRAND>() }
        val firstChunkBrand = allBrandTokens.first()
        val secondChunkBrand = allBrandTokens.last()

        transactor.callPrimary { session ->
            listOf(firstChunkBrand, secondChunkBrand).forEach { brandToken ->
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
        }

        val result = transactor.callReplicaReadOnly { session ->
            FulfillmentCredentialsQueries.findLinkedBrandTokens(
                session = session,
                brandTokens = allBrandTokens.toSet(),
            )
        }

        assertThat(result).containsExactlyInAnyOrder(firstChunkBrand, secondChunkBrand)
    }
}

private fun singleCredentialInTable(session: ReadSession): DbFulfillmentCredentials {
    return session.withoutIndexChecking {
        session.createYawnCriteria(DbFulfillmentCredentialsTable) {}.uniqueResult()!!
    }
}
