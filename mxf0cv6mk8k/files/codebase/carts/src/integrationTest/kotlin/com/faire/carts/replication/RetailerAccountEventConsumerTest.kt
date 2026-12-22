package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.persistence.CartsRetailerAccountQueries
import com.faire.carts.persistence.DbRetailerAccountTable
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_ACCOUNT
import com.faire.core.email.EmailAddress
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.createRetailerAccount
import com.faire.retailers.updateRetailerAccount
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.UPMARKET_PLUS)
internal class RetailerAccountEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `replicates upmarket plus retailer account fields`() {
        val retailerAccountToken = Token.generate<RETAILER_ACCOUNT>()
        val retailerToken = Token.generate<RETAILER>()
        serviceEventFixture.createRetailerAccount(
            retailerAccountToken = retailerAccountToken,
            retailerToken = retailerToken,
        )

        transactor.callReplicaReadOnly { session ->
            val account = session.createYawnCriteria(DbRetailerAccountTable) { row ->
                addEq(row.retailerToken, retailerToken)
            }.uniqueResult()!!

            assertThat(account.isUpmarketPlusRetailer).isFalse()
            assertThat(account.isCertificateOfInsuranceRequired).isFalse()
            assertThat(account.emailDomain).isNull()
            assertThat(account.franchiseType).isNull()
        }

        serviceEventFixture.updateRetailerAccount(retailerAccountToken) { event ->
            event.copy(
                isUpmarketPlusRetailer = true,
                isCertificateOfInsuranceRequired = true,
                emailDomain = "corp.example.com",
                franchiseType = "FRANCHISE",
            )
        }

        transactor.callReplicaReadOnly { session ->
            val account = session.createYawnCriteria(DbRetailerAccountTable) { row ->
                addEq(row.retailerToken, retailerToken)
            }.uniqueResult()!!

            assertThat(account.isUpmarketPlusRetailer).isTrue()
            assertThat(account.isCertificateOfInsuranceRequired).isTrue()
            assertThat(account.emailDomain).isEqualTo("corp.example.com")
            assertThat(account.franchiseType).isEqualTo("FRANCHISE")

            val status = CartsRetailerAccountQueries.getUpmarketPlusRetailerStatusByRetailerToken(session, retailerToken)
            assertThat(status).isNotNull()
            assertThat(status!!.isUpmarketPlusRetailer).isTrue()
            assertThat(status.isCertificateOfInsuranceRequired).isTrue()
            assertThat(status.emailDomain).isEqualTo("corp.example.com")
            assertThat(status.franchiseType).isEqualTo("FRANCHISE")
        }
    }

    @Test
    fun `derives email domain from email address when event email domain is absent`() {
        val retailerAccountToken = Token.generate<RETAILER_ACCOUNT>()
        val retailerToken = Token.generate<RETAILER>()
        serviceEventFixture.createRetailerAccount(
            retailerAccountToken = retailerAccountToken,
            retailerToken = retailerToken,
        )

        serviceEventFixture.updateRetailerAccount(retailerAccountToken) { event ->
            event.copy(
                emailAddress = EmailAddress.parse("buyer@shop.example.com"),
                emailDomain = null,
            )
        }

        transactor.callReplicaReadOnly { session ->
            val account = session.createYawnCriteria(DbRetailerAccountTable) { row ->
                addEq(row.retailerToken, retailerToken)
            }.uniqueResult()!!

            assertThat(account.emailDomain).isEqualTo("shop.example.com")
        }
    }
}
