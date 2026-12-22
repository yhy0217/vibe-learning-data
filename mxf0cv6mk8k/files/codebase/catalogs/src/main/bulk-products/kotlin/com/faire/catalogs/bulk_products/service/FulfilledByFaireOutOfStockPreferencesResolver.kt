package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class FulfilledByFaireOutOfStockPreferencesResolver @Inject constructor(
    private val transactor: Transactor,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
) {
    fun isFulfilledByFaireBrand(brandToken: Token<BRAND>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            faireFulfillmentEligibilityChecker.isFbfBrandStatusType(
                BrandQueries.findByToken(session, brandToken).fulfilledByFaireStatus,
            )
        }
    }
}
