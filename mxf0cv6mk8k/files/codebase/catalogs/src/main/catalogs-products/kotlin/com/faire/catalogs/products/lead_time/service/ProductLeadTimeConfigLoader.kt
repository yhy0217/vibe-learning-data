package com.faire.catalogs.products.lead_time.service

import com.faire.catalogs.persistence.entities.DbProductLeadTime
import com.faire.catalogs.persistence.queries.ProductLeadTimeQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.ProductLeadTimeConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class ProductLeadTimeConfigLoader @Inject constructor(
    private val transactor: Transactor,
) {
    fun loadLeadTimeConfigs(
        productTokens: List<Token<PRODUCT>>,
        brandTokenForOwnershipFilter: Token<BRAND>?,
    ): Map<String, ProductLeadTimeConfig> {
        return transactor.callPrimaryReadOnly { session ->
            // Most calls are for a single product with no override, so check the narrow
            // product_lead_time table first and only pay for the products visibility check
            // (and never a full product row) for tokens that actually have an override.
            val dbLeadTimesByToken: Map<Token<PRODUCT>, DbProductLeadTime> =
                ProductLeadTimeQueries.findByProductTokens(session, productTokens)
            if (dbLeadTimesByToken.isEmpty()) return@callPrimaryReadOnly mapOf()

            val visibleProductTokens = ProductQueries.findNonDeletedTokens(
                session = session,
                tokens = dbLeadTimesByToken.keys,
                ownedByBrandToken = brandTokenForOwnershipFilter,
            )

            buildMap {
                for ((token, dbLeadTime) in dbLeadTimesByToken) {
                    if (token !in visibleProductTokens) continue
                    put(
                        token.id,
                        ProductLeadTimeConfig(
                            lowerBoundLeadTimeDays = dbLeadTime.lowerBoundLeadTimeDays,
                            upperBoundLeadTimeDays = dbLeadTime.upperBoundLeadTimeDays,
                        ),
                    )
                }
            }
        }
    }
}
