package com.faire.brands

import com.faire.brand.minimums.PreorderMinimumGroupingProvider
import com.faire.brand.minimums.orCombinedDefault
import com.faire.carts.persistence.BrandMinimumPreferencesQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.Transactor
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsPreorderMinimumGroupingProvider @Inject constructor(
    private val transactor: Transactor,
) : PreorderMinimumGroupingProvider {
    override fun getPreorderMinimumGroupings(
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, PreorderMinimumGrouping> {
        if (brandTokens.isEmpty()) return mapOf()
        val preorderMinimumGroupingByBrandToken = transactor.callReplicaReadOnly { session ->
            BrandMinimumPreferencesQueries.findPreorderMinimumGroupingsByBrandTokens(session, brandTokens)
        }
        return brandTokens.associateWith { preorderMinimumGroupingByBrandToken[it].orCombinedDefault() }
    }
}
