package com.faire.catalogs.products.lead_time.service

import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.api.ProductLeadTimeUpdater
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.ProductLeadTimeConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class ProductLeadTimeUpdateService @Inject internal constructor(
    private val productLeadTimeValidator: ProductLeadTimeValidator,
    private val productLeadTimeWriter: ProductLeadTimeWriter,
    private val transactor: Transactor,
) : ProductLeadTimeUpdater {
    override fun updateProductLeadTime(
        productToken: Token<PRODUCT>,
        leadTimeConfig: ProductLeadTimeConfig?,
    ) {
        validateLeadTimeBounds(leadTimeConfig)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findAllNonDeletedByTokens(session, listOf(productToken)).singleOrNull()
            requireRequestNotNull(dbProduct) { "Product not found: ${productToken.id}" }

            productLeadTimeValidator.validate(
                session = session,
                leadTimeConfig = leadTimeConfig,
                dbProduct = dbProduct,
            )

            productLeadTimeWriter.applyLeadTimeConfig(
                session = session,
                productToken = productToken,
                leadTimeConfig = leadTimeConfig,
            )
        }
    }

    private fun validateLeadTimeBounds(leadTimeConfig: ProductLeadTimeConfig?) {
        if (leadTimeConfig == null) return

        val lowerBound = leadTimeConfig.lowerBoundLeadTimeDays
        val upperBound = leadTimeConfig.upperBoundLeadTimeDays

        requireRequest(lowerBound == null || lowerBound >= 0) {
            "lowerBoundLeadTimeDays must be non-negative, got: $lowerBound"
        }

        requireRequest(upperBound == null || upperBound >= 0) {
            "upperBoundLeadTimeDays must be non-negative, got: $upperBound"
        }
    }
}
