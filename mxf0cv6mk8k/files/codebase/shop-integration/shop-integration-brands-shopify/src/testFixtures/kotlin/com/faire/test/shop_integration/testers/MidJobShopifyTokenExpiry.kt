package com.faire.test.shop_integration.testers

import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.clients.shopify.FakeShopifyAccessTokenExpiries
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import jakarta.inject.Inject
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

private const val MINUTES_UNTIL_EXPIRY_WHEN_NOT_DUE = 11L
private const val MINUTES_TO_BECOME_DUE = 2L
private const val MINUTES_UNTIL_EXPIRY_WHEN_DUE = 5L

/**
 * Gives a brand link an expiring Shopify token that becomes due for refresh during a job, so a test can check how the
 * job copes with the refresh. A token is due once it is within the Shopify refresh window (10 minutes in tests) of
 * expiring; jobs hold their lock for 10 minutes, so the clock is never moved further than that.
 */
internal class MidJobShopifyTokenExpiry @Inject internal constructor(
    private val transactor: Transactor,
    private val clock: TestClock,
    private val shopifyClient: FakeShopifyClient,
    private val accessTokenExpiries: FakeShopifyAccessTokenExpiries,
    private val brandLinkScoping: BrandLinkScoping,
) {
    /** The token is not yet due; it becomes due as soon as Shopify accepts the job's first call. */
    fun makeTokenDueAfterFirstCall(brandsPosTester: BrandsPosTester): ExpiringToken {
        return setTokenExpiry(
            brandsPosTester = brandsPosTester,
            expiresAt = clock.currentInstant().plus(MINUTES_UNTIL_EXPIRY_WHEN_NOT_DUE, ChronoUnit.MINUTES),
            advanceClockAfterFirstCall = true,
        )
    }

    /** The token is already due when the job starts, so the job's first call refreshes it. */
    fun makeTokenDueAtStart(brandsPosTester: BrandsPosTester): ExpiringToken {
        return setTokenExpiry(
            brandsPosTester = brandsPosTester,
            expiresAt = clock.currentInstant().plus(MINUTES_UNTIL_EXPIRY_WHEN_DUE, ChronoUnit.MINUTES),
            advanceClockAfterFirstCall = false,
        )
    }

    fun loadAccessToken(brandsPosTester: BrandsPosTester): String {
        return transactor.callPrimaryReadOnly { session ->
            session.load(brandsPosTester.posLinkId!!).accessTokenOrThrow()
        }
    }

    /**
     * Keeps the link's access token but gives it [expiresAt] and a refresh token. Returns the original access token and
     * the access token the brand link scope held on every accepted call made inside that scope.
     */
    private fun setTokenExpiry(
        brandsPosTester: BrandsPosTester,
        expiresAt: Instant,
        advanceClockAfterFirstCall: Boolean,
    ): ExpiringToken {
        val accessToken = transactor.callPrimary { session ->
            val dbPosLink = session.load(brandsPosTester.posLinkId!!)
            val accessToken = dbPosLink.accessTokenOrThrow()
            dbPosLink.updatePosAccessToken(accessToken = accessToken, expiresAt = expiresAt)
            dbPosLink.updatePosRefreshToken(
                refreshToken = "${FakeShopifyClient.REFRESH_TOKEN_PREFIX}$accessToken",
                expiresAt = clock.currentInstant().plus(FakeShopifyClient.EXPIRING_REFRESH_TOKEN_LIFETIME),
            )
            session.save(dbPosLink)
            accessToken
        }
        accessTokenExpiries.setExpiresAt(accessToken, expiresAt)

        val scopedAccessTokens = CopyOnWriteArrayList<String>()
        shopifyClient.acceptedCalls.clear()
        shopifyClient.refreshAccessTokenCalls.clear()
        shopifyClient.onAcceptedCall = {
            if (brandLinkScoping.isInScope()) scopedAccessTokens.add(brandLinkScoping.posCredentials!!.accessToken)
            if (advanceClockAfterFirstCall && shopifyClient.acceptedCalls.size == 1) {
                clock.advance(MINUTES_TO_BECOME_DUE, TimeUnit.MINUTES)
            }
        }
        return ExpiringToken(originalAccessToken = accessToken, scopedAccessTokens = scopedAccessTokens)
    }

    /**
     * The link's access token before any refresh ([originalAccessToken]), and the access token the brand link scope held
     * on each accepted Shopify call, in call order ([scopedAccessTokens]).
     */
    data class ExpiringToken(
        val originalAccessToken: String,
        val scopedAccessTokens: List<String>,
    )
}
