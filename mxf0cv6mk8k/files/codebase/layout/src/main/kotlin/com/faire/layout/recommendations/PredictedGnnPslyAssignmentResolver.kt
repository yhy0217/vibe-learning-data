package com.faire.layout.recommendations

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.conductor.CoreConductorSetting.BUNDLED_FOI_BANNER_RP_PSLY_XP_261014
import com.faire.retailerprofile.embeddings.RpPredictedGnnV2EmbeddingDynamoDataProvider
import com.faire.retailerprofile.shoppingintent.RetailerShoppingIntentC3MappingDynamoDataProvider
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PredictedGnnPslyAssignmentResolver @Inject constructor(
    private val settings: Settings,
    private val predictedEmbeddingProvider: RpPredictedGnnV2EmbeddingDynamoDataProvider,
    private val c3MappingProvider: RetailerShoppingIntentC3MappingDynamoDataProvider,
) {
    data class Assignment(
        val isEligible: Boolean,
        val isTreatment: Boolean,
    )

    fun resolve(retailerToken: Token<RETAILER>): Assignment {
        if (!hasPredictedEmbeddingAndC3Mapping(retailerToken)) {
            return Assignment(isEligible = false, isTreatment = false)
        }
        return Assignment(
            isEligible = true,
            isTreatment = settings.get(retailerToken, BUNDLED_FOI_BANNER_RP_PSLY_XP_261014),
        )
    }

    private fun hasPredictedEmbeddingAndC3Mapping(retailerToken: Token<RETAILER>): Boolean {
        return predictedEmbeddingProvider.getRecord(retailerToken) != null &&
            c3MappingProvider.getMapping(retailerToken) != null
    }
}
