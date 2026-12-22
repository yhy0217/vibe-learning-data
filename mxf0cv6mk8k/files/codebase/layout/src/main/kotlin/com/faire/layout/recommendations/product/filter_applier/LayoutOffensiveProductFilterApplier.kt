package com.faire.layout.recommendations.product.filter_applier

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.recommendations.data_providers.OffensiveProductsDynamoBackedDataProvider
import com.faire.recommendations.recommenders.product.filter_applier.OffensiveProductFilterApplier
import jakarta.inject.Inject
import jakarta.inject.Singleton

class LayoutOffensiveProductFilterApplier(
    private val offensiveProductsDynamoBackedDataProvider: OffensiveProductsDynamoBackedDataProvider,
) : OffensiveProductFilterApplier {
    override fun filter(
        rawEntities: List<Token<PRODUCT>>,
    ): List<Token<PRODUCT>> {
        val offensiveItems = offensiveProductsDynamoBackedDataProvider.get(rawEntities.map { it.id })
        return rawEntities.filterNot { offensiveItems.containsKey(it.id) }
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val offensiveProductsDynamoBackedDataProvider: OffensiveProductsDynamoBackedDataProvider,
    ) : OffensiveProductFilterApplier.Factory {
        override fun create(
            audience: Unit,
            data: OffensiveProductFilterApplier.OffensiveProductFilterApplierData,
        ): OffensiveProductFilterApplier {
            return LayoutOffensiveProductFilterApplier(offensiveProductsDynamoBackedDataProvider)
        }
    }
}
