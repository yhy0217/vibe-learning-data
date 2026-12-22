package com.faire.pdp.producers.suggested_orders

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.pdp.PdpSetting.QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727
import com.faire.pdp.PdpSetting.VARIANT_UPSELLS_ON_PDP_DATA_LOADING_261020
import com.faire.pdp.producers.suggested_orders.VariantUpsellRanking.RankedOption
import com.faire.pdp.producers.suggested_orders.VariantUpsellRanking.RankedStyle
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class VariantUpsellRankingProducerTest {
    private val variantUpsellRankingDynamoBackedDataProvider = mockk<VariantUpsellRankingDynamoBackedDataProvider>()
    private val settings = mockk<Settings>()

    private val producer = VariantUpsellRankingProducer(
        variantUpsellRankingDynamoBackedDataProvider = variantUpsellRankingDynamoBackedDataProvider,
        settings = settings,
    )

    private val sessionData = FakeRetailerSessionData(retailerToken = Token.generate())
    private val productToken = Token.generate<PRODUCT>()
    private val ranking = VariantUpsellRanking(
        sizeCount = 2,
        showAllSizes = true,
        styles = listOf(
            RankedStyle(
                score = 13L,
                options = listOf(RankedOption(token = Token.generate<PRODUCT_OPTION>(), score = 12L)),
            ),
        ),
    )

    @BeforeEach
    fun setUp() {
        every { settings.get(sessionData, QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727) } returns true
        every { settings.get(sessionData, VARIANT_UPSELLS_ON_PDP_DATA_LOADING_261020) } returns true
        every { variantUpsellRankingDynamoBackedDataProvider.getRanking(productToken) } returns ranking
    }

    @Test
    fun `emits the product's ranking for a retailer who has never ordered it`() {
        val produced = producer.produces(
            productToken = productToken,
            sessionData = sessionData,
        )

        assertThat(produced).isEqualTo(ranking)
    }

    @Test
    fun `emits no ranking for a session with no retailer`() {
        val produced = producer.produces(
            productToken = productToken,
            sessionData = FakeLoggedOutSessionData,
        )

        assertThat(produced).isNull()
    }

    @Test
    fun `emits no ranking when the data loading toggle is off`() {
        every { settings.get(sessionData, VARIANT_UPSELLS_ON_PDP_DATA_LOADING_261020) } returns false

        val produced = producer.produces(
            productToken = productToken,
            sessionData = sessionData,
        )

        assertThat(produced).isNull()
    }

    @Test
    fun `emits no ranking when previously ordered data loading is off`() {
        every { settings.get(sessionData, QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727) } returns false

        val produced = producer.produces(
            productToken = productToken,
            sessionData = sessionData,
        )

        assertThat(produced).isNull()
    }

    @Test
    fun `emits no ranking for a product the DAG did not rank`() {
        every { variantUpsellRankingDynamoBackedDataProvider.getRanking(productToken) } returns
            VariantUpsellRanking.UNRANKED

        val produced = producer.produces(
            productToken = productToken,
            sessionData = sessionData,
        )

        assertThat(produced).isNull()
    }
}
