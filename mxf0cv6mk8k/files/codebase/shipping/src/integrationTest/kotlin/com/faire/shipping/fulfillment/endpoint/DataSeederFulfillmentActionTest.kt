package com.faire.shipping.fulfillment.endpoint

import com.faire.api.ApiException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.env.Env.Companion.PRERELEASE
import com.faire.core.env.Env.Companion.PRODUCTION
import com.faire.core.env.Env.Companion.STAGING2
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCredentialsQueries
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.shipping.proto.InsertFulfillmentCredentialsRequest
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class DataSeederFulfillmentActionTest {
    @MiskTestModule
    private val module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var dataSeederFulfillmentAction: DataSeederFulfillmentAction

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Test
    fun `insertCredentials inserts all fields into fulfillment_credentials`() {
        val brandToken = Token.generate<BRAND>()
        val accessTokenExpiresAt = clock.currentDateTime().plusHours(1).millis
        val refreshTokenExpiresAt = clock.currentDateTime().plusDays(30).millis

        env.of(STAGING2) {
            actionScopedRequestInformationProvider.enteringActionScope {
                dataSeederFulfillmentAction.insertCredentials(
                    InsertFulfillmentCredentialsRequest(
                        brandToken = brandToken.id,
                        fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                        accessToken = "test_access_token",
                        accessTokenExpiresAt = accessTokenExpiresAt,
                        refreshToken = "test_refresh_token",
                        refreshTokenExpiresAt = refreshTokenExpiresAt,
                    ),
                )
            }
        }

        val credentials = transactor.callPrimary { session ->
            FulfillmentCredentialsQueries.singleOrNullByBrandToken(session, brandToken, FulfillmentVendor.SHIPBOB)
        }

        assertThat(credentials).isNotNull()
        assertThat(credentials!!.brandToken).isEqualTo(brandToken)
        assertThat(credentials.fulfillmentVendor).isEqualTo(FulfillmentVendor.SHIPBOB)
        assertThat(credentials.accessToken!!.value).isEqualTo("test_access_token")
        assertThat(credentials.refreshToken!!.value).isEqualTo("test_refresh_token")
        assertThat(credentials.accessTokenExpiresAt!!.millis).isEqualTo(accessTokenExpiresAt)
        assertThat(credentials.refreshTokenExpiresAt!!.millis).isEqualTo(refreshTokenExpiresAt)
    }

    @Test
    fun `insertCredentials inserts credentials without optional refresh token fields`() {
        val brandToken = Token.generate<BRAND>()
        val accessTokenExpiresAt = clock.currentDateTime().plusHours(1).millis

        env.of(STAGING2) {
            actionScopedRequestInformationProvider.enteringActionScope {
                dataSeederFulfillmentAction.insertCredentials(
                    InsertFulfillmentCredentialsRequest(
                        brandToken = brandToken.id,
                        fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                        accessToken = "api_key_token",
                        accessTokenExpiresAt = accessTokenExpiresAt,
                    ),
                )
            }
        }

        val credentials = transactor.callPrimary { session ->
            FulfillmentCredentialsQueries.singleOrNullByBrandToken(session, brandToken, FulfillmentVendor.SHIPBOB)
        }

        assertThat(credentials).isNotNull()
        assertThat(credentials!!.accessToken!!.value).isEqualTo("api_key_token")
        assertThat(credentials.refreshToken).isNull()
        assertThat(credentials.refreshTokenExpiresAt).isNull()
    }

    @Test
    fun `insertCredentials rejects duplicate insert for same brand and vendor`() {
        val brandToken = Token.generate<BRAND>()
        val accessTokenExpiresAt = clock.currentDateTime().plusHours(1).millis

        env.of(STAGING2) {
            actionScopedRequestInformationProvider.enteringActionScope {
                dataSeederFulfillmentAction.insertCredentials(
                    InsertFulfillmentCredentialsRequest(
                        brandToken = brandToken.id,
                        fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                        accessToken = "original_token",
                        accessTokenExpiresAt = accessTokenExpiresAt,
                    ),
                )
            }

            assertThatThrownBy {
                actionScopedRequestInformationProvider.enteringActionScope {
                    dataSeederFulfillmentAction.insertCredentials(
                        InsertFulfillmentCredentialsRequest(
                            brandToken = brandToken.id,
                            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                            accessToken = "duplicate_token",
                            accessTokenExpiresAt = accessTokenExpiresAt,
                        ),
                    )
                }
            }.isInstanceOf(ApiException::class.java)
                .hasMessageContaining("already exist")
        }
    }

    @Test
    fun `insertCredentials rejects request when brandToken is missing`() {
        env.of(STAGING2) {
            assertThatThrownBy {
                dataSeederFulfillmentAction.insertCredentials(
                    InsertFulfillmentCredentialsRequest(
                        fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                        accessToken = "token",
                        accessTokenExpiresAt = clock.currentDateTime().plusHours(1).millis,
                    ),
                )
            }.isInstanceOf(ApiException::class.java)
                .hasMessageContaining("brandToken is required")
        }
    }

    @Test
    fun `insertCredentials rejects request when accessToken is missing`() {
        env.of(STAGING2) {
            assertThatThrownBy {
                dataSeederFulfillmentAction.insertCredentials(
                    InsertFulfillmentCredentialsRequest(
                        brandToken = Token.generate<BRAND>().id,
                        fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                        accessTokenExpiresAt = clock.currentDateTime().plusHours(1).millis,
                    ),
                )
            }.isInstanceOf(ApiException::class.java)
                .hasMessageContaining("accessToken is required")
        }
    }

    @Test
    fun `insertCredentials rejects request in production environment`() {
        env.of(PRODUCTION) {
            assertThatThrownBy {
                dataSeederFulfillmentAction.insertCredentials(
                    InsertFulfillmentCredentialsRequest(
                        brandToken = Token.generate<BRAND>().id,
                        fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                        accessToken = "token",
                        accessTokenExpiresAt = clock.currentDateTime().plusHours(1).millis,
                    ),
                )
            }.isInstanceOf(ApiException::class.java)
                .hasMessageContaining("only available in prerelease or staging environments")
        }
    }

    @Test
    fun `insertCredentials is available in prerelease environment`() {
        val brandToken = Token.generate<BRAND>()

        env.of(PRERELEASE) {
            actionScopedRequestInformationProvider.enteringActionScope {
                dataSeederFulfillmentAction.insertCredentials(
                    InsertFulfillmentCredentialsRequest(
                        brandToken = brandToken.id,
                        fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                        accessToken = "prerelease_token",
                        accessTokenExpiresAt = clock.currentDateTime().plusHours(1).millis,
                    ),
                )
            }
        }

        val credentials = transactor.callPrimary { session ->
            FulfillmentCredentialsQueries.singleOrNullByBrandToken(session, brandToken, FulfillmentVendor.SHIPBOB)
        }

        assertThat(credentials).isNotNull()
    }
}
