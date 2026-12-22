package com.faire.shop_integration.syncpos.shopify

import com.faire.api.isInstanceOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopifyOAuthSetting.ENABLE_SHOPIFY_EXPIRING_TOKENS_BRAND_261120
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState
import com.faire.shop_integration.syncpos.CannotRenewAccessTokenException
import com.faire.shop_integration.syncpos.PosCredentials
import com.faire.shop_integration.syncpos.common.AbstractPosTokenRefresher
import com.faire.shop_integration.syncpos.common.UnlinkReason
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.shopify.client.FakeClientException
import com.faire.shop_integration.syncpos.shopify.client.ShopifyClient.Companion.NON_EXPIRING_TOKEN_REJECTED_ERROR
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGraphQLClient
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeGraphQLKtorClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import com.graphql.client.shopify.generated.DummyRequest
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class BrandShopifyTokenRefresherTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifyTokenRefresher: ShopifyTokenRefresher

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var brandLinkScoping: BrandLinkScoping

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyGraphQLClient: ShopifyGraphQLClient

    @Inject
    private lateinit var graphQLKtorClient: FakeGraphQLKtorClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Test
    fun `refresh inside a brand link scope swaps the new pair into the scope`() {
        val brandsPosTester = linkBrandStore()

        brandLinkScoping.inTokenScopedContext(brandsPosTester.brandLinkToken!!, useReplica = false) {
            val refreshed = shopifyTokenRefresher.refreshTokenIfNeeded(brandLinkScoping.posCredentials!!)

            assertThat(refreshed.accessToken).isNotEqualTo(ACCESS_TOKEN)
            assertThat(brandLinkScoping.posCredentials).isEqualTo(refreshed)
        }
    }

    @Test
    fun `brand link with an expired refresh token is unlinked with its brand link`() {
        val brandsPosTester = linkBrandStore()
        val brandLinkId = brandsPosTester.getBrandLinkId()
        expireAccessAndRefreshTokens(brandsPosTester.posLinkId!!)

        assertThatThrownBy { shopifyTokenRefresher.refreshTokenIfNeeded(loadCredentials(brandsPosTester.posLinkId!!)) }
            .isInstanceOf<CannotRenewAccessTokenException>()

        assertThat(shopifyClient.refreshAccessTokenCalls).isEmpty()
        assertThat(loadPosLink(brandsPosTester.posLinkId!!)).isEqualTo(
            PosLinkSnapshot(
                linkState = PosLinkState.UNLINKED,
                unlinkReason = UnlinkReason.AUTHENTICATION_FAILURE,
                relinkRequired = true,
                posOauthTokenRenewalAttempts = 0,
            ),
        )
        assertThat(loadAttemptAutoRelink(brandsPosTester.posLinkId!!)).isFalse()
        assertThat(loadCredentials(brandsPosTester.posLinkId!!).refreshToken).isEqualTo(REFRESH_TOKEN)
        assertThat(loadBrandLinkState(brandLinkId)).isEqualTo(BrandLinkState.UNLINKED)
    }

    @Test
    fun `brand link at max refresh attempts is unlinked with its brand link`() {
        val brandsPosTester = linkBrandStore()
        val brandLinkId = brandsPosTester.getBrandLinkId()
        updatePosLink(brandsPosTester.posLinkId!!) { posOauthTokenRenewalAttempts = MAX_OAUTH_REFRESH_ATTEMPTS }

        shopifyTokenRefresher.refreshTokenIfNeeded(loadCredentials(brandsPosTester.posLinkId!!))

        assertThat(shopifyClient.refreshAccessTokenCalls).isEmpty()
        assertThat(loadPosLink(brandsPosTester.posLinkId!!)).isEqualTo(
            PosLinkSnapshot(
                linkState = PosLinkState.UNLINKED,
                unlinkReason = UnlinkReason.AUTHENTICATION_FAILURE,
                relinkRequired = true,
                posOauthTokenRenewalAttempts = MAX_OAUTH_REFRESH_ATTEMPTS,
            ),
        )
        assertThat(loadBrandLinkState(brandLinkId)).isEqualTo(BrandLinkState.UNLINKED)
    }

    @Test
    fun `auto relink of an unlinked brand link with an expired refresh token leaves the link as it is`() {
        val brandsPosTester = linkBrandStore()
        val posLinkId = brandsPosTester.posLinkId!!
        expireAccessAndRefreshTokens(posLinkId)
        updatePosLink(posLinkId) {
            unlink(
                now = clock.currentInstant(),
                reason = UnlinkReason.TEMPORARY_AUTHENTICATION_FAILURE,
                invalidateCredentials = false,
            )
            attemptAutoRelink = true
        }
        val posLinkToken = transactor.callPrimaryReadOnly { session -> session.load(posLinkId).token }

        assertThatThrownBy {
            shopifyTokenRefresher.refreshTokenIfNeeded(loadCredentials(posLinkId), unlinkedPosLinkToken = posLinkToken)
        }.isInstanceOf<CannotRenewAccessTokenException>()

        assertThat(shopifyClient.refreshAccessTokenCalls).isEmpty()
        assertThat(loadPosLink(posLinkId)).isEqualTo(
            PosLinkSnapshot(
                linkState = PosLinkState.UNLINKED,
                unlinkReason = UnlinkReason.TEMPORARY_AUTHENTICATION_FAILURE,
                relinkRequired = false,
                posOauthTokenRenewalAttempts = 0,
            ),
        )
        assertThat(loadAttemptAutoRelink(posLinkId)).isTrue()
    }

    @Test
    fun `rejected refresh of a brand link waits four times longer after each further rejection`() {
        val brandsPosTester = linkBrandStore()
        val posLinkId = brandsPosTester.posLinkId!!
        setTokens(posLinkId, accessToken = ACCESS_TOKEN, expiresAt = clock.currentInstant().plus(9, ChronoUnit.MINUTES))
        shopifyClient.revokeRefreshToken(REFRESH_TOKEN)

        shopifyTokenRefresher.refreshTokenIfNeeded(loadCredentials(posLinkId))
        clock.advance(1, TimeUnit.MINUTES)
        shopifyTokenRefresher.refreshTokenIfNeeded(loadCredentials(posLinkId))
        clock.advance(3, TimeUnit.MINUTES)
        shopifyTokenRefresher.refreshTokenIfNeeded(loadCredentials(posLinkId))

        assertThat(shopifyClient.refreshAccessTokenCalls).hasSize(2)
        assertThat(loadPosLink(posLinkId).posOauthTokenRenewalAttempts).isEqualTo(2)

        clock.advance(1, TimeUnit.MINUTES)
        shopifyTokenRefresher.refreshTokenIfNeeded(loadCredentials(posLinkId))

        assertThat(shopifyClient.refreshAccessTokenCalls).hasSize(3)
        assertThat(loadPosLink(posLinkId)).isEqualTo(
            PosLinkSnapshot(
                linkState = PosLinkState.LINKED,
                unlinkReason = null,
                relinkRequired = false,
                posOauthTokenRenewalAttempts = 3,
            ),
        )
    }

    @Test
    fun `rejected refreshes of a brand link up to the attempt limit unlink it on the next refresh`() {
        val brandsPosTester = linkBrandStore()
        val brandLinkId = brandsPosTester.getBrandLinkId()
        shopifyClient.revokeRefreshToken(REFRESH_TOKEN)

        repeat(MAX_OAUTH_REFRESH_ATTEMPTS) {
            shopifyTokenRefresher.refreshTokenIfNeeded(loadCredentials(brandsPosTester.posLinkId!!))
            assertThat(loadPosLink(brandsPosTester.posLinkId!!).linkState).isEqualTo(PosLinkState.LINKED)
            updatePosLink(brandsPosTester.posLinkId!!) { posOauthTokenRenewalAttemptedAt = null }
        }
        shopifyTokenRefresher.refreshTokenIfNeeded(loadCredentials(brandsPosTester.posLinkId!!))

        assertThat(shopifyClient.refreshAccessTokenCalls).hasSize(MAX_OAUTH_REFRESH_ATTEMPTS)
        assertThat(loadPosLink(brandsPosTester.posLinkId!!).linkState).isEqualTo(PosLinkState.UNLINKED)
        assertThat(loadBrandLinkState(brandLinkId)).isEqualTo(BrandLinkState.UNLINKED)
    }

    @Test
    fun `brand link is unlinked after one 403 rejecting its non-expiring access token`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_EXPIRING_TOKENS_BRAND_261120, true)
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .shopifyStoreId(BRAND_SHOPIFY_STORE_ID)
            .buildBrandTester()
        val brandLinkId = brandsPosTester.getBrandLinkId()
        graphQLKtorClient.throwOnDummyRequest = FakeClientException(
            ApiFailureException(
                ApiFailure(
                    requestMethod = "POST",
                    requestUrl = "https://$BRAND_SHOPIFY_STORE_ID.myshopify.com/admin/api/graphql.json",
                    reason = ApiFailureReason.NOT_FOUND,
                    httpCode = 403,
                    httpBody = """{"errors":"[API] $NON_EXPIRING_TOKEN_REJECTED_ERROR."}""",
                ),
            ),
        )

        assertThatThrownBy {
            shopifyGraphQLClient.execute(
                posCredentials = loadCredentials(brandsPosTester.posLinkId!!),
                query = DummyRequest(),
            )
        }.isInstanceOf<ApiFailureException>()

        assertThat(loadPosLink(brandsPosTester.posLinkId!!)).isEqualTo(
            PosLinkSnapshot(
                linkState = PosLinkState.UNLINKED,
                unlinkReason = UnlinkReason.AUTHENTICATION_FAILURE,
                relinkRequired = true,
                posOauthTokenRenewalAttempts = 0,
            ),
        )
        assertThat(loadBrandLinkState(brandLinkId)).isEqualTo(BrandLinkState.UNLINKED)
    }

    private fun linkBrandStore(shopifyStoreId: String = BRAND_SHOPIFY_STORE_ID): BrandsPosTester {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .shopifyStoreId(shopifyStoreId)
            .buildBrandTester()
        setTokens(brandsPosTester.posLinkId!!, accessToken = ACCESS_TOKEN, expiresAt = expiringSoon())
        return brandsPosTester
    }

    private fun expiringSoon(): Instant = clock.currentInstant().plus(5, ChronoUnit.MINUTES)

    private fun setTokens(posLinkId: Id<DbPosLink>, accessToken: String, expiresAt: Instant?) {
        updatePosLink(posLinkId) {
            updatePosAccessToken(accessToken = accessToken, expiresAt = expiresAt)
            updatePosRefreshToken(
                refreshToken = REFRESH_TOKEN,
                expiresAt = clock.currentInstant().plus(90, ChronoUnit.DAYS),
            )
            posOauthTokenRenewalAttempts = 0
            posOauthTokenRenewalAttemptedAt = null
        }
    }

    private fun updatePosLink(posLinkId: Id<DbPosLink>, update: DbPosLink.() -> Unit) {
        transactor.callPrimary { session ->
            val dbPosLink = session.load(posLinkId)
            dbPosLink.update()
            session.save(dbPosLink)
        }
    }

    private fun expireAccessAndRefreshTokens(posLinkId: Id<DbPosLink>) {
        updatePosLink(posLinkId) {
            updatePosAccessToken(
                accessToken = ACCESS_TOKEN,
                expiresAt = clock.currentInstant().minus(1, ChronoUnit.HOURS),
            )
            updatePosRefreshToken(refreshToken = REFRESH_TOKEN, expiresAt = clock.currentInstant().minusSeconds(1))
        }
    }

    private fun loadCredentials(posLinkId: Id<DbPosLink>): PosCredentials {
        return transactor.callPrimaryReadOnly { session -> session.load(posLinkId).credentialsOrThrow() }
    }

    private fun loadAttemptAutoRelink(posLinkId: Id<DbPosLink>): Boolean {
        return transactor.callPrimaryReadOnly { session -> session.load(posLinkId).attemptAutoRelink == true }
    }

    private fun loadBrandLinkState(brandLinkId: Id<DbBrandLink>): BrandLinkState {
        return transactor.callPrimaryReadOnly { session -> session.load(brandLinkId).linkState }
    }

    private fun loadPosLink(posLinkId: Id<DbPosLink>): PosLinkSnapshot {
        return transactor.callPrimaryReadOnly { session ->
            val dbPosLink = session.load(posLinkId)
            PosLinkSnapshot(
                linkState = dbPosLink.linkState,
                unlinkReason = dbPosLink.unlinkReason,
                relinkRequired = dbPosLink.relinkRequired,
                posOauthTokenRenewalAttempts = dbPosLink.posOauthTokenRenewalAttempts,
            )
        }
    }

    private data class PosLinkSnapshot(
        val linkState: PosLinkState,
        val unlinkReason: UnlinkReason?,
        val relinkRequired: Boolean,
        val posOauthTokenRenewalAttempts: Int,
    )
}

private const val ACCESS_TOKEN = "expiring-access-token"
private const val REFRESH_TOKEN = "expiring-refresh-token"
private const val BRAND_SHOPIFY_STORE_ID = "brand-shopify-store-id"
private const val MAX_OAUTH_REFRESH_ATTEMPTS = AbstractPosTokenRefresher.MAX_OAUTH_REFRESH_ATTEMPTS
