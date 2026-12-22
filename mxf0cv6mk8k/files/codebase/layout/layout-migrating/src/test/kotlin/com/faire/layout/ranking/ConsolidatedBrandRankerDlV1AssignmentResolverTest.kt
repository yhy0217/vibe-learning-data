package com.faire.layout.ranking

import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.search.settings.SearchRecommendationSettings.CONSOLIDATED_BRAND_RANKER_DL_V1_261103
import com.faire.settings.ExperimentId
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val RETAILER_TOKEN = "r_1".toToken<RETAILER>()

@TagProductArea(ProductArea.AWS_SAGEMAKER)
internal class ConsolidatedBrandRankerDlV1AssignmentResolverTest {
    private val settings = mockk<Settings>()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val resolver = ConsolidatedBrandRankerDlV1AssignmentResolver(
        settings = settings,
        sessionDataProvider = sessionDataProvider,
    )

    @Test
    fun `assigns retailers in session by their session`() {
        val retailerSessionData = mockk<RetailerSessionData>()
        every { sessionDataProvider.get() } returns retailerSessionData
        every {
            settings.getAndRecordAssignment(retailerSessionData, CONSOLIDATED_BRAND_RANKER_DL_V1_261103)
        } returns true

        assertThat(resolver.isEnabled(RETAILER_TOKEN)).isTrue()
    }

    @Test
    fun `assigns session-less traffic by retailer token`() {
        every { sessionDataProvider.get() } returns null
        every {
            settings.getAndRecordAssignment(
                ExperimentId.fromRetailerToken(RETAILER_TOKEN),
                CONSOLIDATED_BRAND_RANKER_DL_V1_261103,
            )
        } returns true

        assertThat(resolver.isEnabled(RETAILER_TOKEN)).isTrue()
    }
}
