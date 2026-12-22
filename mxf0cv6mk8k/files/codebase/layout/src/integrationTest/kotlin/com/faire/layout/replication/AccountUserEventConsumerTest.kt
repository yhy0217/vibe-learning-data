package com.faire.layout.replication

import com.faire.common.Token
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbAccountUserTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.test.RunJobs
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
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `publish create and update events`() {
        val event = testSetupHelper.createAccountUser(
            userToken = Token.generate(),
            brandToken = Token.generate(),
            status = AccountUserStatus.ACTIVE,
        )

        transactor.callReplicaReadOnly { session ->
            val accountUser = session.createYawnCriteria(DbAccountUserTable) { user ->
                addEq(user.token, event.token)
            }.uniqueResult()

            with(accountUser!!) {
                assertThat(userToken).isEqualTo(event.userToken)
                assertThat(brandToken).isEqualTo(event.brandToken)
                assertThat(retailerToken).isNull()
                assertThat(status).isEqualTo(AccountUserStatus.ACTIVE)
                assertThat(version).isEqualTo(0L)
                assertThat(sourceVersion).isEqualTo(0L)
            }
        }

        testSetupHelper.updateAccountUser(event.token) { event ->
            event.copy(
                status = AccountUserStatus.INACTIVE,
                version = event.version + 1,
            )
        }

        transactor.callReplicaReadOnly { session ->
            val accountUser = session.createYawnCriteria(DbAccountUserTable) { user ->
                addIn(user.token, event.token)
            }.uniqueResult()

            with(accountUser!!) {
                assertThat(userToken).isEqualTo(event.userToken)
                assertThat(brandToken).isEqualTo(event.brandToken)
                assertThat(retailerToken).isNull()
                assertThat(status).isEqualTo(AccountUserStatus.INACTIVE)
                assertThat(version).isEqualTo(1)
                assertThat(sourceVersion).isEqualTo(1)
            }
        }
    }
}
