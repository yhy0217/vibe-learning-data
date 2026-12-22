package com.faire.direct

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.layout.persistence.DbElevateSignupDiscountTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.FaireDirectDiscount
import com.faire.yawn.query.YawnRestrictions.gt
import com.faire.yawn.query.YawnRestrictions.isNull
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class LayoutFaireDirectSignupDiscountFetcherDataLoader @Inject constructor(
    private val transactor: Transactor,
) : FaireDirectDiscountFetcher.DataLoader {
    override fun loadUnclaimedFaireDirectDiscountsForRetailer(
        retailerTokens: Collection<Token<RETAILER>>,
        expiresAfter: DateTime,
    ): Map<Token<RETAILER>, List<FaireDirectDiscount>> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbElevateSignupDiscountTable) { row ->
                val brands = join(row.brand)
                addIn(row.cid.retailerToken, retailerTokens)
                addEq(brands.active, true)
                addIsNull(row.claimedAt)
                addOr(
                    gt(row.expiresAt, expiresAfter),
                    isNull(row.expiresAt),
                )
            }
                .list()
                .map { it.toFaireDirectDiscount() }
        }.groupBy { it.retailerToken!!.toToken() }
    }
}
