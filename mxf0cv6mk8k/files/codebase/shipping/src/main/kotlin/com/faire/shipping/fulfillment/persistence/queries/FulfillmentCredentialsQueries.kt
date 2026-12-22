package com.faire.shipping.fulfillment.persistence.queries

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_CREDENTIALS
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCredentials
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCredentialsTable
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnRestrictions
import org.joda.time.DateTime

object FulfillmentCredentialsQueries :
    EntityWithTokenQueries<DbFulfillmentCredentials, FULFILLMENT_CREDENTIALS>(DbFulfillmentCredentials::class.java) {
    internal const val IN_CLAUSE_CHUNK_SIZE = 250

    fun singleOrNullByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        fulfillmentVendor: FulfillmentVendor,
    ): DbFulfillmentCredentials? {
        return session.createYawnCriteria(DbFulfillmentCredentialsTable) { fulfillmentCredentials ->
            addEq(fulfillmentCredentials.fulfillmentVendor, fulfillmentVendor)
            addEq(fulfillmentCredentials.brandToken, brandToken)
        }.uniqueResult()
    }

    /**
     * Builds (but does not execute) a criteria over `DbFulfillmentCredentials` matching the given
     * brand tokens and vendor. Intended for Backfila backfills that hand the criteria to the
     * framework for partitioning; prefer `singleOrNullByBrandToken` for normal read paths.
     */
    fun criteriaByBrandTokensAndVendor(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
        fulfillmentVendor: FulfillmentVendor,
    ): EntityYawnQueryBuilder<DbFulfillmentCredentials, *> {
        return session.createYawnCriteria(DbFulfillmentCredentialsTable) { fulfillmentCredentials ->
            addEq(fulfillmentCredentials.fulfillmentVendor, fulfillmentVendor)
            addIn(fulfillmentCredentials.brandToken, brandTokens)
        }
    }

    fun criteriaByVendorWithValidAuth(
        session: ReadSession,
        fulfillmentVendor: FulfillmentVendor,
        now: DateTime,
        brandTokens: Set<Token<BRAND>>,
    ): EntityYawnQueryBuilder<DbFulfillmentCredentials, *> {
        return session.createYawnCriteria(DbFulfillmentCredentialsTable) { fulfillmentCredentials ->
            addEq(fulfillmentCredentials.fulfillmentVendor, fulfillmentVendor)
            addIsNull(fulfillmentCredentials.unlinkedAt)
            addOr(
                YawnRestrictions.ge(fulfillmentCredentials.refreshTokenExpiresAt, now),
                YawnRestrictions.isNull(fulfillmentCredentials.refreshTokenExpiresAt),
            )
            if (brandTokens.isNotEmpty()) {
                addIn(fulfillmentCredentials.brandToken, brandTokens)
            }
        }
    }

    fun listLinkedBrandTokensByVendorChannelId(
        session: ReadSession,
        fulfillmentVendor: FulfillmentVendor,
        vendorChannelId: String,
    ): Set<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbFulfillmentCredentialsTable) { fulfillmentCredentials ->
            addEq(fulfillmentCredentials.fulfillmentVendor, fulfillmentVendor)
            addEq(fulfillmentCredentials.vendorChannelId, vendorChannelId)
            addIsNull(fulfillmentCredentials.unlinkedAt)
            project(fulfillmentCredentials.brandToken)
        }.set()
    }

    fun listBrandAndVendorByTokens(
        session: ReadSession,
        tokens: Set<Token<FULFILLMENT_CREDENTIALS>>,
    ): List<Pair<Token<BRAND>, FulfillmentVendor>> {
        if (tokens.isEmpty()) return listOf()
        return session.createYawnProjectedCriteria(DbFulfillmentCredentialsTable) { fulfillmentCredentials ->
            addIn(fulfillmentCredentials.token, tokens)
            project(YawnProjections.pair(fulfillmentCredentials.brandToken, fulfillmentCredentials.fulfillmentVendor))
        }.list()
    }

    /**
     * Returns the subset of [brandTokens] for which fulfillment credentials exist.
     *
     * Can be used to check which brands have onboarded onto Faire's fulfillment integration.
     */
    fun existsByBrandTokensWithValidAuth(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
        now: DateTime,
    ): Set<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbFulfillmentCredentialsTable) { fulfillmentCredentials ->
            addIn(fulfillmentCredentials.brandToken, brandTokens)
            addIsNull(fulfillmentCredentials.unlinkedAt)
            // Check refresh token validity - access tokens are auto-refreshed on-demand for valid API calls
            // Some vendors may have tokens that don't expire (refreshTokenExpiresAt = null)
            addOr(
                YawnRestrictions.ge(fulfillmentCredentials.refreshTokenExpiresAt, now),
                YawnRestrictions.isNull(fulfillmentCredentials.refreshTokenExpiresAt),
            )
            project(fulfillmentCredentials.brandToken)
        }.set()
    }

    /**
     * Returns fulfillment credentials that have refresh tokens expiring before the given datetime.
     *
     * This is used to proactively refresh OAuth tokens before they expire to avoid authentication failures.
     */
    fun listCredentialsWithRefreshTokensExpiringBefore(
        session: ReadSession,
        expirationThreshold: DateTime,
    ): List<Pair<Token<BRAND>, FulfillmentVendor>> {
        return session.createYawnProjectedCriteria(DbFulfillmentCredentialsTable) { fulfillmentCredentials ->
            addIsNotNull(fulfillmentCredentials.refreshToken)
            addIsNotNull(fulfillmentCredentials.refreshTokenExpiresAt)
            addIsNull(fulfillmentCredentials.unlinkedAt)
            addLe(fulfillmentCredentials.refreshTokenExpiresAt, expirationThreshold)
            project(YawnProjections.pair(fulfillmentCredentials.brandToken, fulfillmentCredentials.fulfillmentVendor))
        }.list()
    }

    /**
     * Returns brand tokens that have valid authentication for the given fulfillment vendor.
     *
     * A brand has valid auth if its refresh token hasn't expired (or doesn't expire).
     * We check refresh token instead of access token because access tokens are short-lived
     * but are automatically refreshed on-demand when making API calls.
     */
    fun listBrandTokensWithValidAuth(
        session: ReadSession,
        now: DateTime,
        fulfillmentVendor: FulfillmentVendor,
    ): List<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbFulfillmentCredentialsTable) { fulfillmentCredentials ->
            addEq(fulfillmentCredentials.fulfillmentVendor, fulfillmentVendor)
            addIsNull(fulfillmentCredentials.unlinkedAt)
            // Some vendors may have tokens that don't expire (refreshTokenExpiresAt = null)
            addOr(
                YawnRestrictions.ge(fulfillmentCredentials.refreshTokenExpiresAt, now),
                YawnRestrictions.isNull(fulfillmentCredentials.refreshTokenExpiresAt),
            )
            project(fulfillmentCredentials.brandToken)
        }.list()
    }

    fun findLinkedBrandTokens(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        if (brandTokens.isEmpty()) return setOf()

        return brandTokens.chunked(IN_CLAUSE_CHUNK_SIZE).flatMapTo(mutableSetOf()) { batch ->
            session.createYawnProjectedCriteria(DbFulfillmentCredentialsTable) { fulfillmentCredentials ->
                addIsNull(fulfillmentCredentials.unlinkedAt)
                addNotEq(fulfillmentCredentials.fulfillmentVendor, FulfillmentVendor.FULFILLMENT_VENDOR_UNKNOWN)
                addIn(fulfillmentCredentials.brandToken, batch)
                project(fulfillmentCredentials.brandToken)
            }.list()
        }
    }
}
