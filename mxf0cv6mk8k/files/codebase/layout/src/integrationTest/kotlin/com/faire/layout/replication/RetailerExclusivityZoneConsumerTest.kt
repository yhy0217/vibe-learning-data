package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbRetailerExclusivityZoneTable
import com.faire.layout.persistence.RetailerExclusivityZoneQueries
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.EXCLUSIVITY)
internal class RetailerExclusivityZoneConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var expectedRetailerToken: Token<RETAILER>

    @BeforeEach
    fun setUp() {
        expectedRetailerToken = Token.generate()
    }

    @Test
    fun `publish create and update events`() {
        testSetupHelper.createRetailerExclusivityZone(
            retailerToken = expectedRetailerToken,
            resolution = 9,
            layers = 2,
        )

        transactor.callReplicaReadOnly { session ->
            val dbRetailerExclusivityZone = RetailerExclusivityZoneQueries.singleOrNullByRetailerToken(
                session = session,
                retailerToken = expectedRetailerToken,
            )
            with(dbRetailerExclusivityZone!!) {
                assertThat(retailerToken).isEqualTo(expectedRetailerToken)
                assertThat(resolution).isEqualTo(9)
                assertThat(layers).isEqualTo(2)
            }
        }

        testSetupHelper.updateRetailerExclusivityZone(expectedRetailerToken) { oldEvent ->
            oldEvent.copy(
                resolution = 10,
                layers = 3,
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbRetailerExclusivityZone = RetailerExclusivityZoneQueries.singleOrNullByRetailerToken(
                session = session,
                retailerToken = expectedRetailerToken,
            )
            with(dbRetailerExclusivityZone!!) {
                assertThat(retailerToken).isEqualTo(expectedRetailerToken)
                assertThat(resolution).isEqualTo(10)
                assertThat(layers).isEqualTo(3)
            }

            val allZonesForRetailer = session.createYawnCriteria(DbRetailerExclusivityZoneTable) { zones ->
                addEq(zones.retailerToken, expectedRetailerToken)
            }.list()
            assertThat(allZonesForRetailer).hasSize(1)
        }
    }
}
