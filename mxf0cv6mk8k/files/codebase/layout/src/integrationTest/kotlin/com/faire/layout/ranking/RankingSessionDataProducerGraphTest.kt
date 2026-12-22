package com.faire.layout.ranking

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.retailers.style_quiz.StyleQuizStoreTypeData.CLOTHING_STORE
import com.faire.retailers.style_quiz.StyleQuizStoreTypeData.GIFT_STORE
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.RANKING)
internal class RankingSessionDataProducerGraphTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    fun `RankingSessionData is generated correctly`() {
        val retailer = testSetupHelper.createRetailer()

        testSetupHelper.submitStyleQuiz(
            retailerToken = retailer.token,
            storeType = GIFT_STORE.value,
        )

        clock.advance(1, TimeUnit.HOURS)
        // CLOTHING_STORE has max source_updated_at
        testSetupHelper.submitStyleQuiz(
            retailerToken = retailer.token,
            storeType = CLOTHING_STORE.value,
        )

        val rankingSessionData = testSetupHelper.getRankingSessionData(retailer)
        with(rankingSessionData) {
            assertThat(retailerToken).isEqualTo(retailer.token)
            assertThat(retailerStyleQuizStoreType).isEqualTo(CLOTHING_STORE.value)
        }
    }
}
