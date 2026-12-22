package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.applyIfNotNull
import com.faire.core.session.SessionToken
import com.faire.direct.FaireDirectRelationshipFetcher
import com.faire.direct.NonExpiringBrandRelationshipReasons
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.BrandRelationship
import com.faire.proto.data.BrandRelationship.Reason.BRAND_ATTESTED_EXISTING_CUSTOMER
import com.faire.proto.data.BrandRelationship.Reason.ELEVATE
import com.faire.proto.data.BrandRelationship.Reason.PRE_EXISTING
import com.faire.proto.data.BrandRelationship.Reason.TRADE_SHOW
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.query.YawnRestrictions.ge
import com.faire.yawn.query.YawnRestrictions.`in`
import com.faire.yawn.query.YawnRestrictions.isNotNull
import com.faire.yawn.query.YawnRestrictions.isNull
import org.joda.time.DateTime

internal object BrandRelationshipQueries : EntityQueries<DbBrandRelationship>(DbBrandRelationship::class.java) {
    fun filterBrandsWithFaireDirectRelationships(
        session: ReadSession,
        brandTokens: Collection<Token<BRAND>>,
        retailerToken: Token<RETAILER>,
        now: DateTime,
        reasons: Collection<BrandRelationship.Reason> = setOf(ELEVATE, TRADE_SHOW, PRE_EXISTING, BRAND_ATTESTED_EXISTING_CUSTOMER),
    ): Set<Token<BRAND>> {
        return brandTokens.asSequence()
            .chunked(BrandQueries.maxNumbersOfTokensPerQuery())
            .flatMap { brandTokensChunk ->
                session.baseFaireDirectCriteria(
                    retailerToken = retailerToken,
                    reasons = reasons,
                    now = now,
                )
                    .applyFilter { brandRelationships ->
                        addIn(brandRelationships.cid.brandToken, brandTokensChunk)
                    }
                    .applyProjection { brandRelationships ->
                        project(brandRelationships.cid.brandToken)
                    }
                    .set()
            }
            .toSet()
    }

    fun findConfirmedElevateRelationships(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>? = null,
    ): Set<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbBrandRelationshipTable) { brandRelationships ->
            addIn(brandRelationships.cid.reason, setOf(ELEVATE))
            addEq(brandRelationships.cid.retailerToken, retailerToken)
            addEq(brandRelationships.deleted, false)

            addIsNotNull(brandRelationships.confirmedAt)
            if (brandTokens != null) addIn(brandRelationships.cid.brandToken, brandTokens)
            project(brandRelationships.cid.brandToken)
        }.set()
    }

    @YawnProjection
    data class BrandTokenAndConfirmedAt(
        val brandToken: Token<BRAND>,
        val confirmedAt: DateTime?,
    )

    fun findFaireDirectRelationships(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        now: DateTime?,
    ): List<FaireDirectRelationshipFetcher.BrandRelationshipInformation> {
        return session.baseFaireDirectCriteria(
            retailerToken = retailerToken,
            reasons = setOf(ELEVATE, TRADE_SHOW, PRE_EXISTING, BRAND_ATTESTED_EXISTING_CUSTOMER),
            now = now,
        )
            .applyProjection { brandRelationship ->
                project(
                    BrandRelationshipQueries_BrandTokenAndConfirmedAtProjection.create(
                        brandToken = brandRelationship.cid.brandToken,
                        confirmedAt = brandRelationship.confirmedAt,
                    ),
                )
            }
            .list()
            .map { brandTokenAndConfirmedAt ->
                FaireDirectRelationshipFetcher.BrandRelationshipInformation(
                    brandToken = brandTokenAndConfirmedAt.brandToken,
                    isConfirmed = brandTokenAndConfirmedAt.confirmedAt != null,
                )
            }
    }

    private fun ReadSession.baseFaireDirectCriteria(
        retailerToken: Token<RETAILER>,
        reasons: Collection<BrandRelationship.Reason>,
        now: DateTime?,
    ): EntityYawnQueryBuilder<DbBrandRelationship, DbBrandRelationshipTableDefType> {
        return this.createYawnCriteria(DbBrandRelationshipTable) { brandRelationship ->
            addIn(brandRelationship.cid.reason, reasons)
            addEq(brandRelationship.cid.retailerToken, retailerToken)
            addEq(brandRelationship.deleted, false)

            if (now != null) {
                addOr(
                    isNotNull(brandRelationship.confirmedAt),
                    isNull(brandRelationship.expiresAt),
                    ge(brandRelationship.expiresAt, now),
                    `in`(brandRelationship.cid.reason, NonExpiringBrandRelationshipReasons.reasons),
                )
            }
        }
    }

    fun hasNonExpiredOrConfirmedByRetailer(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        now: DateTime,
        reasons: Collection<BrandRelationship.Reason>? = null,
        brandToken: Token<BRAND>? = null,
    ): Boolean {
        return session.createYawnCriteria(DbBrandRelationshipTable) { brandRelationship ->
            addEq(brandRelationship.cid.retailerToken, retailerToken)
            if (reasons != null) addIn(brandRelationship.cid.reason, reasons)
            addOr(
                isNotNull(brandRelationship.confirmedAt),
                isNull(brandRelationship.expiresAt),
                ge(brandRelationship.expiresAt, now),
                `in`(brandRelationship.cid.reason, NonExpiringBrandRelationshipReasons.reasons),
            )
            addEq(brandRelationship.deleted, false)
            if (brandToken != null) addEq(brandRelationship.cid.brandToken, brandToken)
        }.exists()
    }

    fun hasAnyFaireDirectRelationshipsForRetailer(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>? = null,
        reasons: List<BrandRelationship.Reason> = listOf(ELEVATE),
    ): Boolean {
        return session.createYawnCriteria(DbBrandRelationshipTable) { brandRelationship ->
            addEq(brandRelationship.cid.retailerToken, retailerToken)
            applyIfNotNull(brandToken) { addEq(brandRelationship.cid.brandToken, it) }
            addIn(brandRelationship.cid.reason, reasons)
            addEq(brandRelationship.deleted, false)
        }.exists()
    }

    /**
     * Finds all valid relationships for a user session by session token.
     */
    fun findNonExpiredByUserSessionBySessionToken(
        session: ReadSession,
        userSessionToken: SessionToken?,
        brandToken: Token<BRAND>?,
        reasons: Collection<BrandRelationship.Reason>,
        now: DateTime,
    ): List<DbBrandRelationship> {
        if (userSessionToken == null) {
            return listOf()
        }

        return session.createYawnCriteria(DbBrandRelationshipTable) { brandRelationship ->
            addEq(brandRelationship.userSessionToken, userSessionToken)
            applyIfNotNull(brandToken) { addEq(brandRelationship.cid.brandToken, it) }
            addIn(brandRelationship.cid.reason, reasons)
            addIsNull(brandRelationship.confirmedAt)
            addEq(brandRelationship.deleted, false)
            addOr(
                isNull(brandRelationship.expiresAt),
                ge(brandRelationship.expiresAt, now),
                `in`(brandRelationship.cid.reason, NonExpiringBrandRelationshipReasons.reasons),
            )
        }.list()
    }
}
