package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbUserTable
import com.faire.layout.persistence.LayoutUserQueries
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class UserEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `replicates firstName from UserEvent`() {
        val retailerToken = Token.generate<RETAILER>()
        val userEvent = testSetupHelper.createUser(retailerToken = retailerToken)

        transactor.callReplicaReadOnly { session ->
            val dbUser = session.createYawnCriteria(DbUserTable) { user ->
                addEq(user.token, userEvent.token)
            }.uniqueResult()

            assertThat(dbUser).isNotNull()
            assertThat(dbUser!!.firstName).isEqualTo("test")
            assertThat(dbUser.firstNameCapitalized).isEqualTo("Test")
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `replicates defaultShippingAddressToken from UserEvent`() {
        val retailerToken = Token.generate<RETAILER>()
        val defaultShippingAddressToken = Token.generate<ADDRESS>()
        val userEvent = testSetupHelper.createUser(
            retailerToken = retailerToken,
            defaultShippingAddressToken = defaultShippingAddressToken,
        )

        transactor.callReplicaReadOnly { session ->
            val dbUser = session.createYawnCriteria(DbUserTable) { user ->
                addEq(user.token, userEvent.token)
            }.uniqueResult()

            assertThat(dbUser).isNotNull()
            assertThat(dbUser!!.defaultShippingAddressToken).isEqualTo(defaultShippingAddressToken)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `updates defaultShippingAddressToken on subsequent events`() {
        val retailerToken = Token.generate<RETAILER>()
        val userEvent = testSetupHelper.createUser(retailerToken = retailerToken)

        val updatedToken = Token.generate<ADDRESS>()
        testSetupHelper.updateUser(userEvent) { event ->
            event.copy(defaultShippingAddressToken = updatedToken)
        }

        transactor.callReplicaReadOnly { session ->
            val dbUser = session.createYawnCriteria(DbUserTable) { user ->
                addEq(user.token, userEvent.token)
            }.uniqueResult()

            assertThat(dbUser).isNotNull()
            assertThat(dbUser!!.defaultShippingAddressToken).isEqualTo(updatedToken)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `updates firstName on subsequent events`() {
        val retailerToken = Token.generate<RETAILER>()
        val userEvent = testSetupHelper.createUser(retailerToken = retailerToken)

        testSetupHelper.updateUser(userEvent) { event ->
            event.copy(firstName = "jane doe")
        }

        transactor.callReplicaReadOnly { session ->
            val dbUser = session.createYawnCriteria(DbUserTable) { user ->
                addEq(user.token, userEvent.token)
            }.uniqueResult()

            assertThat(dbUser).isNotNull()
            assertThat(dbUser!!.firstName).isEqualTo("jane doe")
            assertThat(dbUser.firstNameCapitalized).isEqualTo("Jane Doe")
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `findFirstNameCapitalizedByUserToken returns capitalized name`() {
        val retailerToken = Token.generate<RETAILER>()
        val userEvent = testSetupHelper.createUser(retailerToken = retailerToken)

        transactor.callReplicaReadOnly { session ->
            val result = LayoutUserQueries.findFirstNameCapitalizedByUserToken(session, userEvent.token)
            assertThat(result).isEqualTo("Test")
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `findFirstNameCapitalizedByUserToken returns null for unknown token`() {
        transactor.callReplicaReadOnly { session ->
            val result = LayoutUserQueries.findFirstNameCapitalizedByUserToken(session, Token.generate())
            assertThat(result).isNull()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `findEmailAddressByUserToken returns the replicated user email`() {
        val retailerToken = Token.generate<RETAILER>()
        val userEvent = testSetupHelper.createUser(retailerToken = retailerToken)

        transactor.callReplicaReadOnly { session ->
            val result = LayoutUserQueries.findEmailAddressByUserToken(session, userEvent.token)
            assertThat(result).isEqualTo(userEvent.emailAddress)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `findFirstNameByUserToken returns user first name`() {
        val retailerToken = Token.generate<RETAILER>()
        val userEvent = testSetupHelper.createUser(retailerToken = retailerToken)

        transactor.callReplicaReadOnly { session ->
            val result = LayoutUserQueries.findFirstNameByUserToken(session, userEvent.token)
            assertThat(result).isEqualTo("test")
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `findFirstNameByUserToken returns null for unknown token`() {
        transactor.callReplicaReadOnly { session ->
            val result = LayoutUserQueries.findFirstNameByUserToken(session, Token.generate())
            assertThat(result).isNull()
        }
    }
}
