package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.THIRD_PARTY_BILLING_PROFILE
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.shipping.ThirdPartyBillingProfileState
import com.faire.shipments.DbThirdPartyBillingProfile.Companion.thirdPartyBillingProfileComparator
import com.faire.yawn.query.YawnRestrictions.eq

object ThirdPartyBillingProfileQueries {
    fun findActiveAndInactiveProfilesByBrandToken(
        session: ReadSession,
        brandToken: Token<TokenType.BRAND>,
    ): List<DbThirdPartyBillingProfile> {
        val profileCriteria = session.createYawnCriteria(DbThirdPartyBillingProfileTable) { profile ->
            addEq(profile.brandToken, brandToken)
            addOr(
                eq(profile.state, ThirdPartyBillingProfileState.ACTIVE),
                eq(profile.state, ThirdPartyBillingProfileState.INACTIVE),
            )
        }
        return profileCriteria
            .list()
            .sortedWith(thirdPartyBillingProfileComparator)
    }

    fun findActiveOrInactiveProfileByThirdPartyBillingProfileToken(
        session: ReadSession,
        brandToken: Token<TokenType.BRAND>,
        thirdPartyBillingProfileToken: Token<THIRD_PARTY_BILLING_PROFILE>,
    ): DbThirdPartyBillingProfile? {
        return session.createYawnCriteria(DbThirdPartyBillingProfileTable) { profile ->
            addEq(profile.brandToken, brandToken)
            addEq(profile.token, thirdPartyBillingProfileToken)
            addOr(
                eq(profile.state, ThirdPartyBillingProfileState.ACTIVE),
                eq(profile.state, ThirdPartyBillingProfileState.INACTIVE),
            )
        }.uniqueResult()
    }

    fun findActiveAndInactiveProfilesByBrandTokenAndCarrier(
        session: ReadSession,
        brandToken: Token<TokenType.BRAND>,
        shipmentCarrier: ShipmentCarrier,
    ): List<DbThirdPartyBillingProfile> {
        return session.createYawnCriteria(DbThirdPartyBillingProfileTable) { profile ->
            addEq(profile.brandToken, brandToken)
            addEq(profile.shipmentCarrier, shipmentCarrier)
            addOr(
                eq(profile.state, ThirdPartyBillingProfileState.ACTIVE),
                eq(profile.state, ThirdPartyBillingProfileState.INACTIVE),
            )
        }.list()
    }

    fun hasActiveProfileByThirdPartyBillingProfileToken(
        session: ReadSession,
        brandToken: Token<TokenType.BRAND>,
        thirdPartyBillingProfileToken: Token<THIRD_PARTY_BILLING_PROFILE>,
    ): Boolean {
        return session.createYawnCriteria(DbThirdPartyBillingProfileTable) { profile ->
            addEq(profile.brandToken, brandToken)
            addEq(profile.token, thirdPartyBillingProfileToken)
            addEq(profile.state, ThirdPartyBillingProfileState.ACTIVE)
        }.exists()
    }

    fun hasActiveProfileByBrandToken(
        session: ReadSession,
        brandToken: Token<TokenType.BRAND>,
    ): Boolean {
        return session.createYawnCriteria(DbThirdPartyBillingProfileTable) { profile ->
            addEq(profile.brandToken, brandToken)
            addEq(profile.state, ThirdPartyBillingProfileState.ACTIVE)
        }.exists()
    }

    fun hasInactiveProfileByBrandToken(
        session: ReadSession,
        brandToken: Token<TokenType.BRAND>,
    ): Boolean {
        return session.createYawnCriteria(DbThirdPartyBillingProfileTable) { profile ->
            addEq(profile.brandToken, brandToken)
            addEq(profile.state, ThirdPartyBillingProfileState.INACTIVE)
        }.exists()
    }
}
