package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbOrderMinimumOverrideTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class OrderMinimumOverrideEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `upserting works correctly`() {
        val brandToken = Token.generate<BRAND>()
        val retailerToken = Token.generate<RETAILER>()

        testSetupHelper.createOrderMinimumOverride(brandToken, retailerToken)

        transactor.callPrimaryReadOnly { session ->
            val dbOrderMinimumOverride = session.createYawnCriteria(DbOrderMinimumOverrideTable) { overrides ->
                addEq(overrides.cid.retailerToken, retailerToken)
                addEq(overrides.cid.brandToken, brandToken)
            }.uniqueResult()
            assertThat(dbOrderMinimumOverride).isNotNull()
            assertThat(dbOrderMinimumOverride!!.createdAt).isEqualTo(clock.currentDateTime())
        }

        clock.advance(7, TimeUnit.DAYS)
        testSetupHelper.createOrderMinimumOverride(brandToken, retailerToken)

        transactor.callPrimaryReadOnly { session ->
            val dbOrderMinimumOverride = session.createYawnCriteria(DbOrderMinimumOverrideTable) { overrides ->
                addEq(overrides.cid.retailerToken, retailerToken)
                addEq(overrides.cid.brandToken, brandToken)
            }.uniqueResult()
            assertThat(dbOrderMinimumOverride).isNotNull()
            assertThat(dbOrderMinimumOverride!!.createdAt).isEqualTo(clock.currentDateTime())
        }
    }
}
