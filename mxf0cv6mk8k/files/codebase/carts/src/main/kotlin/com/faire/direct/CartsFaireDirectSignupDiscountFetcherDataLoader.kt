package com.faire.direct

import com.faire.carts.persistence.DbElevateSignupDiscountTable
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.FaireDirectDiscount
import com.faire.yawn.query.YawnRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class CartsFaireDirectSignupDiscountFetcherDataLoader @Inject constructor(
    private val transactor: Transactor,
) : FaireDirectDiscountFetcher.DataLoader {
    override fun loadUnclaimedFaireDirectDiscountsForRetailer(
        retailerTokens: Collection<Token<RETAILER>>,
        expiresAfter: DateTime,
    ): Map<Token<RETAILER>, List<FaireDirectDiscount>> {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbElevateSignupDiscountTable) { discount ->
                val brands = join(discount.brand)
                addIn(discount.retailerToken, retailerTokens)
                addEq(brands.active, true)
                addIsNull(discount.claimedAt)
                addOr(
                    YawnRestrictions.gt(discount.expiresAt, expiresAfter),
                    YawnRestrictions.isNull(discount.expiresAt),
                )
            }.list()
                .map { it.toFaireDirectDiscount() }
        }.groupBy { it.retailerToken!!.toToken() }
    }
}
