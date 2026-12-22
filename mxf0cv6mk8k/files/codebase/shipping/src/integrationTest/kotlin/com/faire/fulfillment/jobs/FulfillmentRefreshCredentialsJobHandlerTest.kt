package com.faire.fulfillment.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.SecretString
import com.faire.persistence.Transactor
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.jobs.FulfillmentRefreshCredentialsJob
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCredentials
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCredentialsQueries
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.vendor.shipbob.FakeShipbobOauthServiceApi
import com.faire.vendor.shipbob.oauth.ShipbobTokenRefreshResponse
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentRefreshCredentialsJobHandlerTest {
    @MiskTestModule
    private val module = TestShippingCrdbAppModule()

    @Inject
    lateinit var fulfillmentRefreshCredentialsJobHandler: FulfillmentRefreshCredentialsJobHandler

    @Inject
    lateinit var dbFulfillmentCredentialsFactory: DbFulfillmentCredentials.Factory

    @Inject
    lateinit var shipbobOauthServiceApi: FakeShipbobOauthServiceApi

    @Inject
    @CrdbDefaultCustom
    lateinit var transactor: Transactor

    @Inject
    lateinit var clock: TestClock

    @Inject
    lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        brandToken = Token.generate<BRAND>()

        shipbobOauthServiceApi.setRefreshTokenResponse(
            ShipbobTokenRefreshResponse(
                accessToken = "new_access_token",
                tokenType = "Bearer",
                expiresIn = 3600,
                refreshToken = "new_refresh_token",
                scope = "read write",
            ),
        )
    }

    @Test
    fun `successfully refreshes tokens and updates database`() {
        // Given - A brand with existing credentials
        createInitialCredentials()

        // When - The refresh job is executed
        val job = FulfillmentRefreshCredentialsJob(brandToken, FulfillmentVendor.SHIPBOB)
        val result = actionScopedRequestInformationProvider.enteringActionScope {
            fulfillmentRefreshCredentialsJobHandler.handle(job)
        }

        // Then - The job completes successfully and the DB is updated
        assertThat(result.state).isEqualTo(RunState.DONE)
        transactor.callReplicaReadOnly { session ->
            val dbCredentials = FulfillmentCredentialsQueries.singleOrNullByBrandToken(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )!!

            val now = clock.currentDateTime()
            assertThat(dbCredentials.accessToken?.value).isEqualTo("new_access_token")
            assertThat(dbCredentials.refreshToken?.value).isEqualTo("new_refresh_token")
            assertThat(dbCredentials.accessTokenExpiresAt).isEqualTo((now.plusSeconds(3600)))
            assertThat(dbCredentials.refreshTokenExpiresAt).isGreaterThan((now.plusDays(29))) // SB client slightly reduces refresh expiry
            assertThat(dbCredentials.lastRefreshCompletedAt).isEqualTo(now)
            assertThat(dbCredentials.lastRefreshFailedAt).isNull()
        }
    }

    @Test
    fun `clears failure timestamp on successful refresh after previous failure`() {
        // Given - A brand with existing credentials that previously failed to refresh
        createInitialCredentials(simulateRefreshFailure = true)

        // When - The refresh job is executed
        val job = FulfillmentRefreshCredentialsJob(brandToken, FulfillmentVendor.SHIPBOB)
        val result = actionScopedRequestInformationProvider.enteringActionScope {
            fulfillmentRefreshCredentialsJobHandler.handle(job)
        }

        // Then - The job completes successfully, the DB is updated, and failure timestamp is cleared
        assertThat(result.state).isEqualTo(RunState.DONE)
        transactor.callReplicaReadOnly { session ->
            val dbCredentials = FulfillmentCredentialsQueries.singleOrNullByBrandToken(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )!!

            assertThat(dbCredentials.lastRefreshFailedAt).isNull()
            assertThat(dbCredentials.lastRefreshCompletedAt).isEqualTo(clock.currentDateTime())
            assertThat(dbCredentials.accessToken?.value).isEqualTo("new_access_token")
        }
    }

    @Test
    fun `skips refresh when no refresh token exists`() {
        // Given - A brand with existing credentials but no refresh token
        createInitialCredentials(refreshToken = null)

        // When - The refresh job is executed
        val job = FulfillmentRefreshCredentialsJob(brandToken, FulfillmentVendor.SHIPBOB)
        val result = actionScopedRequestInformationProvider.enteringActionScope {
            fulfillmentRefreshCredentialsJobHandler.handle(job)
        }

        // Then - The job is skipped
        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(result.message).isEqualTo("No refresh token found")
    }

    @Test
    fun `skips refresh when credentials do not exist`() {
        // When - The refresh job is executed without existing credentials for the brand
        val job = FulfillmentRefreshCredentialsJob(brandToken, FulfillmentVendor.SHIPBOB)
        val result = actionScopedRequestInformationProvider.enteringActionScope {
            fulfillmentRefreshCredentialsJobHandler.handle(job)
        }

        // Then - The job is skipped
        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(result.message).isEqualTo("No refresh token found")
    }

    @Test
    fun `skips refresh when credentials are unlinked`() {
        createInitialCredentials()
        transactor.callPrimary { session ->
            val dbCredentials = FulfillmentCredentialsQueries.singleOrNullByBrandToken(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )!!
            dbCredentials.unlink(clock.currentDateTime())
            session.update(dbCredentials)
        }

        val job = FulfillmentRefreshCredentialsJob(brandToken, FulfillmentVendor.SHIPBOB)
        val result = actionScopedRequestInformationProvider.enteringActionScope {
            fulfillmentRefreshCredentialsJobHandler.handle(job)
        }

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(result.message).isEqualTo("Fulfillment credentials are unlinked")
    }

    private fun createInitialCredentials(
        refreshToken: String? = "initial_refresh_token",
        simulateRefreshFailure: Boolean = false,
    ) {
        transactor.callPrimary { session ->
            val dbCredentials = dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("initial_access_token"),
                refreshToken = refreshToken?.let { SecretString(it) },
                accessTokenExpiresAt = clock.currentDateTime().plusHours(1),
                refreshTokenExpiresAt = clock.currentDateTime().plusDays(30),
            )

            if (simulateRefreshFailure) {
                dbCredentials.recordRefreshFailure(clock.currentDateTime().minusMinutes(10))
                session.update(dbCredentials)
            }
        }
    }
}
