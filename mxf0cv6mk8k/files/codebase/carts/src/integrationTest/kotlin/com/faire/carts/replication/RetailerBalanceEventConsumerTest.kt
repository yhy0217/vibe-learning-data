package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbRetailerBalance
import com.faire.carts.persistence.DbRetailerBalanceTable
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.ORDERS)
internal class RetailerBalanceEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `upserting retailer balance creates and updates the entity`() {
        val retailerToken = Token.generate<RETAILER>()
        val retailerBalance = testSetupHelper.createRetailerBalance(
            retailerToken = retailerToken,
            availableBalanceMinor = 1_000L,
            spentFromBalanceMinor = 0L,
        )

        transactor.callReplicaReadOnly { session ->
            val dbRetailerBalance = findByToken(session, retailerBalance.token)
            with(dbRetailerBalance) {
                assertThat(token).isEqualTo(retailerToken)
                assertThat(availableBalanceMinor).isEqualTo(1_000L)
                assertThat(spentFromBalanceMinor).isEqualTo(0L)
                assertThat(currency).isEqualTo(CurrencyUnit.USD)
            }
        }

        testSetupHelper.updateRetailerBalance(retailerToken = retailerToken) { retailerBalanceEvent ->
            retailerBalanceEvent.copy(
                availableBalanceMinor = 500L,
                spentFromBalanceMinor = 500L,
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbRetailerBalance = findByToken(session, retailerToken)
            with(dbRetailerBalance) {
                assertThat(availableBalanceMinor).isEqualTo(500L)
                assertThat(spentFromBalanceMinor).isEqualTo(500L)
            }
        }
    }

    private fun findByToken(session: ReadSession, retailerToken: Token<RETAILER>): DbRetailerBalance {
        return session.createYawnCriteria(DbRetailerBalanceTable) { retailerBalances ->
            addEq(retailerBalances.token, retailerToken)
        }.uniqueResult()!!
    }
}
