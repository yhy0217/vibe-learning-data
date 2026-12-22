package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.persistence.ProductLeadTimeQueries
import com.faire.persistence.Transactor
import com.faire.product.LeadTimeBounds
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealProductLeadTimeOverridesLoader @Inject constructor(
    private val transactor: Transactor,
) : ProductLeadTimeOverridesLoader {
    override fun loadOverrides(productTokens: Collection<Token<PRODUCT>>): Map<Token<PRODUCT>, LeadTimeBounds> {
        if (productTokens.isEmpty()) return mapOf()

        return transactor.callReplicaReadOnly { session ->
            ProductLeadTimeQueries.findByProductTokens(session, productTokens).mapValues { (_, leadTime) ->
                LeadTimeBounds(
                    lowerBoundLeadTimeDays = leadTime.lowerBoundLeadTimeDays,
                    upperBoundLeadTimeDays = leadTime.upperBoundLeadTimeDays,
                )
            }
        }
    }
}
