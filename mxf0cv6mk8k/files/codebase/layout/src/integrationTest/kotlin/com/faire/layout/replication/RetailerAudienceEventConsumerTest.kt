package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbRetailerAudienceTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.RetailerAudienceInfo
import com.faire.retailers.RetailerAudienceEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class RetailerAudienceEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `syncing retailer audiences works correctly`() {
        val retailerToken = Token.generate<RETAILER>()

        eventBus.simulatePublish(
            RetailerAudienceEvent(
                version = 1L,
                token = retailerToken,
                faireInferredCategory = RetailerAudienceInfo.RetailerCategory.APPAREL,
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val audience = session.createYawnCriteria(DbRetailerAudienceTable) { rows ->
                addEq(rows.token, retailerToken)
            }.uniqueResult()!!

            with(audience) {
                assertThat(token).isEqualTo(retailerToken)
                assertThat(sourceVersion).isEqualTo(1L)
                assertThat(faireInferredCategory).isEqualTo(RetailerAudienceInfo.RetailerCategory.APPAREL)
            }
        }

        eventBus.simulatePublish(
            RetailerAudienceEvent(
                version = 2L,
                token = retailerToken,
                faireInferredCategory = RetailerAudienceInfo.RetailerCategory.FOOD_AND_BEVERAGE,
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val audience = session.createYawnCriteria(DbRetailerAudienceTable) { rows ->
                addEq(rows.token, retailerToken)
            }.uniqueResult()!!

            with(audience) {
                assertThat(sourceVersion).isEqualTo(2L)
                assertThat(faireInferredCategory).isEqualTo(RetailerAudienceInfo.RetailerCategory.FOOD_AND_BEVERAGE)
            }
        }
    }
}
