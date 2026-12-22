package com.faire.layout.recommendations

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.conductor.CoreConductorSetting.BUNDLED_FOI_BANNER_RP_PSLY_XP_261014
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.retailerprofile.embeddings.PredictedEmbeddingRecord
import com.faire.retailerprofile.embeddings.RpPredictedGnnV2EmbeddingDynamoDataProvider
import com.faire.retailerprofile.shoppingintent.RetailerShoppingIntentC3Mapping
import com.faire.retailerprofile.shoppingintent.RetailerShoppingIntentC3MappingDynamoDataProvider
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class PredictedGnnPslyAssignmentResolverTest {
    private val settings: Settings = mockk()
    private val predictedEmbeddingProvider: RpPredictedGnnV2EmbeddingDynamoDataProvider = mockk()
    private val c3MappingProvider: RetailerShoppingIntentC3MappingDynamoDataProvider = mockk()
    private val resolver = PredictedGnnPslyAssignmentResolver(
        settings = settings,
        predictedEmbeddingProvider = predictedEmbeddingProvider,
        c3MappingProvider = c3MappingProvider,
    )

    private val retailerToken = Token.generate<RETAILER>()

    @Test
    fun `is not eligible and not in treatment when the retailer has no predicted embedding`() {
        every { predictedEmbeddingProvider.getRecord(retailerToken) } returns null
        every { c3MappingProvider.getMapping(retailerToken) } returns c3Mapping()

        assertThat(resolver.resolve(retailerToken))
            .isEqualTo(PredictedGnnPslyAssignmentResolver.Assignment(isEligible = false, isTreatment = false))
    }

    @Test
    fun `is not eligible and not in treatment when the retailer has no C3 mapping`() {
        every { predictedEmbeddingProvider.getRecord(retailerToken) } returns predictedEmbedding()
        every { c3MappingProvider.getMapping(retailerToken) } returns null

        assertThat(resolver.resolve(retailerToken))
            .isEqualTo(PredictedGnnPslyAssignmentResolver.Assignment(isEligible = false, isTreatment = false))
    }

    @Test
    fun `is eligible and in treatment when the retailer has both and the setting is on`() {
        givenEmbeddingAndC3Mapping()
        every { settings.get(retailerToken, BUNDLED_FOI_BANNER_RP_PSLY_XP_261014) } returns true

        assertThat(resolver.resolve(retailerToken))
            .isEqualTo(PredictedGnnPslyAssignmentResolver.Assignment(isEligible = true, isTreatment = true))
    }

    @Test
    fun `is eligible but not in treatment when the retailer has both and the setting is off`() {
        givenEmbeddingAndC3Mapping()
        every { settings.get(retailerToken, BUNDLED_FOI_BANNER_RP_PSLY_XP_261014) } returns false

        assertThat(resolver.resolve(retailerToken))
            .isEqualTo(PredictedGnnPslyAssignmentResolver.Assignment(isEligible = true, isTreatment = false))
    }

    private fun givenEmbeddingAndC3Mapping() {
        every { predictedEmbeddingProvider.getRecord(retailerToken) } returns predictedEmbedding()
        every { c3MappingProvider.getMapping(retailerToken) } returns c3Mapping()
    }

    private fun predictedEmbedding(): PredictedEmbeddingRecord = PredictedEmbeddingRecord(embedding = listOf(0.1f, 0.2f))

    private fun c3Mapping(): RetailerShoppingIntentC3Mapping = RetailerShoppingIntentC3Mapping(
        pathIdentifiers = listOf(),
        displayPaths = listOf(),
    )
}
