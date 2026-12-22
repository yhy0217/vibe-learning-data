package com.faire.carts.persistence

import com.faire.carts.ProductCertificationQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.direct.NonExpiringBrandRelationshipReasons
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.BrandRelationship
import com.faire.proto.data.BrandRelationship.Reason.BRAND_ATTESTED_EXISTING_CUSTOMER
import com.faire.proto.data.BrandRelationship.Reason.ELEVATE
import com.faire.proto.data.BrandRelationship.Reason.PRE_EXISTING
import com.faire.proto.data.BrandRelationship.Reason.TRADE_SHOW
import com.faire.yawn.query.YawnRestrictions
import org.joda.time.DateTime

internal object BrandRelationshipQueries {
    fun filterBrandsWithFaireDirectRelationships(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
        retailerToken: Token<RETAILER>,
        now: DateTime,
        reasons: Collection<BrandRelationship.Reason> = setOf(ELEVATE, TRADE_SHOW, PRE_EXISTING, BRAND_ATTESTED_EXISTING_CUSTOMER),
    ): Set<Token<BRAND>> {
        return brandTokens.asSequence()
            .chunked(ProductCertificationQueries.maxNumbersOfTokensPerQuery()) {
                session.createYawnProjectedCriteria(DbBrandRelationshipTable) { brandRelationships ->
                    addIn(brandRelationships.reason, reasons)
                    addEq(brandRelationships.cid.retailerToken, retailerToken)
                    addEq(brandRelationships.deleted, false)
                    addIn(brandRelationships.brandToken, brandTokens)
                    addOr(
                        YawnRestrictions.isNotNull(brandRelationships.confirmedAt),
                        YawnRestrictions.isNull(brandRelationships.expiresAt),
                        YawnRestrictions.ge(brandRelationships.expiresAt, now),
                        YawnRestrictions.`in`(brandRelationships.reason, NonExpiringBrandRelationshipReasons.reasons),
                    )
                    project(brandRelationships.brandToken)
                }.set()
            }
            .flatten()
            .toSet()
    }

    fun hasConfirmedRelationships(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        reasons: List<BrandRelationship.Reason>,
        confirmationReasons: List<BrandRelationship.ConfirmationReason>? = null,
    ): Boolean {
        return session.createYawnCriteria(DbBrandRelationshipTable) { brandRelationships ->
            baseGetConfirmedRelationships(brandRelationships, retailerToken, brandToken, reasons)
            if (confirmationReasons != null) {
                addIn(brandRelationships.confirmationReason, confirmationReasons)
            }
        }.exists()
    }

    fun getFirstConfirmedRelationshipReason(
        session: ReadSession,
        brandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>,
        reasons: List<BrandRelationship.Reason>,
    ): BrandRelationship.Reason? {
        return session.createYawnCriteria(DbBrandRelationshipTable) { brandRelationships ->
            baseGetConfirmedRelationships(brandRelationships, retailerToken, brandToken, reasons)
        }.first()
            ?.reason
    }

    fun getBrandTokensWithConfirmedOrUnexpiredRelationships(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        now: DateTime,
    ): Set<DbBrandRelationship> {
        return session.createYawnCriteria(DbBrandRelationshipTable) { brandRelationships ->
            addEq(brandRelationships.cid.retailerToken, retailerToken)
            addEq(brandRelationships.deleted, false)
            addOr(
                YawnRestrictions.isNotNull(brandRelationships.confirmedAt),
                YawnRestrictions.isNull(brandRelationships.expiresAt),
                YawnRestrictions.ge(brandRelationships.expiresAt, now),
                YawnRestrictions.`in`(brandRelationships.reason, NonExpiringBrandRelationshipReasons.reasons),
            )
        }.set()
    }

    private fun DbBrandRelationshipEntityQueryScope.baseGetConfirmedRelationships(
        brandRelationships: DbBrandRelationshipTableDefType,
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        reasons: List<BrandRelationship.Reason>,
    ) {
        addEq(brandRelationships.cid.retailerToken, retailerToken)
        addEq(brandRelationships.brandToken, brandToken)
        addEq(brandRelationships.deleted, false)
        addIn(brandRelationships.reason, reasons)
        addIsNotNull(brandRelationships.confirmedAt)
    }
}
