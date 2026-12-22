package com.faire.carts.v2

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.ProductLeadTimeQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.Transactor
import com.faire.product.LeadTimeBounds
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsProductLeadTimeLoader @Inject constructor(
    private val transactor: Transactor,
) : CartProductLeadTimeLoader {
    override fun loadProductLeadTimeOverrides(
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, LeadTimeBounds> {
        if (productTokens.isEmpty()) return mapOf()

        return transactor.callReplicaReadOnly { session ->
            productTokens
                .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
                .flatMap { chunk -> ProductLeadTimeQueries.findByProductTokens(session, chunk) }
                .associate { dbProductLeadTime ->
                    dbProductLeadTime.productToken to LeadTimeBounds(
                        lowerBoundLeadTimeDays = dbProductLeadTime.lowerBoundLeadTimeDays,
                        upperBoundLeadTimeDays = dbProductLeadTime.upperBoundLeadTimeDays,
                    )
                }
        }
    }
}
