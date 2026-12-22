package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.session.SessionToken
import com.faire.core.time.Clock
import com.faire.layout.persistence.BrandRelationshipQueries
import com.faire.persistence.Transactor
import com.faire.proto.data.BrandRelationship
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutFaireDirectNonExpiredByUserSessionAndBrandFetcher @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
) : FaireDirectNonExpiredByUserSessionAndBrandFetcher {
    override fun singleNonExpiredByUserSessionAndBrand(
        userSessionToken: SessionToken?,
        brandToken: Token<TokenType.BRAND>,
        reason: BrandRelationship.Reason,
    ): BrandRelationship? {
        return transactor.callReplicaReadOnly { session ->
            val dbBrandRelationship = BrandRelationshipQueries.findNonExpiredByUserSessionBySessionToken(
                session = session,
                userSessionToken = userSessionToken,
                brandToken = brandToken,
                reasons = listOf(reason),
                now = clock.currentDateTime(),
            ).singleOrNull()
            dbBrandRelationship?.toWireCrm()
        }
    }
}
