package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbAccountUserTable
import com.faire.common.Token
import com.faire.common.TokenType.ACCOUNT_USER
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.users.AccountUserStatus
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_TEAM_MANAGEMENT)
internal class AccountUserEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `creates accountUser`() {
        val retailerToken = Token.generate<RETAILER>()
        val userToken = Token.generate<USER>()
        val token = Token.generate<ACCOUNT_USER>()

        testSetupHelper.createAccountUser(
            token = token,
            userToken = userToken,
            retailerToken = retailerToken,
            status = AccountUserStatus.PENDING,
        )

        transactor.callReplicaReadOnly { session ->
            val dbAccountUser = session.createYawnCriteria(DbAccountUserTable) { accountUsers ->
                addEq(accountUsers.token, token)
            }.uniqueResult()!!
            with(dbAccountUser) {
                assertThat(status).isEqualTo(AccountUserStatus.PENDING)
                assertThat(this.userToken).isEqualTo(userToken)
                assertThat(this.brandToken).isEqualTo(null)
                assertThat(this.retailerToken).isEqualTo(retailerToken)
                assertThat(this.createdAt).isEqualTo(clock.currentDateTime())
                assertThat(this.updatedAt).isEqualTo(clock.currentDateTime())
            }
        }
    }

    @Test
    fun `deactivates account user`() {
        val retailerToken = Token.generate<RETAILER>()
        val userToken = Token.generate<USER>()
        val token = Token.generate<ACCOUNT_USER>()

        testSetupHelper.createAccountUser(
            token = token,
            userToken = userToken,
            retailerToken = retailerToken,
            status = AccountUserStatus.PENDING,
        )

        testSetupHelper.deactivateAccountUser(accountUserToken = token)

        transactor.callReplicaReadOnly { session ->
            val dbAccountUser = session.createYawnCriteria(DbAccountUserTable) { accountUsers ->
                addEq(accountUsers.token, token)
            }.uniqueResult()!!
            with(dbAccountUser) {
                assertThat(status).isEqualTo(AccountUserStatus.INACTIVE)
                assertThat(this.userToken).isEqualTo(userToken)
                assertThat(this.brandToken).isEqualTo(null)
                assertThat(this.retailerToken).isEqualTo(retailerToken)
            }
        }
    }
}
