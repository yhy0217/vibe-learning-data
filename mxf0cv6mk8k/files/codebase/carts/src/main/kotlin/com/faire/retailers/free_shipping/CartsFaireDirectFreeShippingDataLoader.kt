package com.faire.retailers.free_shipping

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbElevateSignupDiscountTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.time.Clock
import com.faire.direct.FaireDirectFreeShippingCandidate
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.promocodes.PromoCodeRetailer
import com.faire.yawn.project.YawnProjection
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@YawnProjection
internal data class FreeShippingQueryResult(
    val brandToken: Token<BRAND>,
    val freeShippingUntil: DateTime?,
    val expiresAt: DateTime?,
    val claimedAt: DateTime?,
)

private fun FreeShippingQueryResult.toCandidate(): FaireDirectFreeShippingCandidate =
    FaireDirectFreeShippingCandidate(
        freeShippingUntil = freeShippingUntil,
        expiresAt = expiresAt,
        claimedAt = claimedAt,
    )

@Singleton
internal class CartsFaireDirectFreeShippingDataLoader @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
) : FaireDirectFreeShippingRule.DataLoader {

    override fun getFaireDirectFreeShippingBrands(
        retailer: PromoCodeRetailer,
        brandTokens: Collection<Token<BRAND>>,
    ): Map<Token<BRAND>, DateTime> {
        val now = clock.currentDateTime()

        return transactor.callReplicaReadOnly { session ->
            brandTokens
                .asSequence()
                .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
                .flatMap { brands ->
                    session.createYawnProjectedCriteria(DbElevateSignupDiscountTable) { discounts ->
                        addIn(discounts.brandToken, brands)
                        addEq(discounts.retailerToken, retailer.token)
                        project(
                            FreeShippingQueryResultProjection.create(
                                brandToken = discounts.brandToken,
                                freeShippingUntil = discounts.freeShippingUntil,
                                expiresAt = discounts.expiresAt,
                                claimedAt = discounts.claimedAt,
                            ),
                        )
                    }.list().asSequence()
                }
                .mapNotNull { result ->
                    result.toCandidate()
                        .eligibleFreeShippingUntil(now, isInvoiceOrder = false)
                        ?.let { result.brandToken to it }
                }
                .toMap()
        }
    }
}
