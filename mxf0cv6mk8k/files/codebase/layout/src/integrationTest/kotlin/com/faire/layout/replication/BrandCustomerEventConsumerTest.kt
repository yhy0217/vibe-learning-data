package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbBrandCustomerTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandCustomer.Source.BRAND_WIDGET
import com.faire.proto.data.BrandCustomer.Source.DIRECT_LINK
import com.faire.proto.data.BrandCustomer.Source.MARKETPLACE
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandCustomerEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `syncing brand customers works correctly`() {
        val brandToken = Token.generate<BRAND>()
        val event = testSetupHelper.createBrandCustomer(brandToken)

        transactor.callPrimaryReadOnly { session ->
            val dbBrandCustomer = session.createYawnCriteria(DbBrandCustomerTable) { brandCustomers ->
                addEq(brandCustomers.brandToken, brandToken)
                addEq(brandCustomers.emailAddress, "someone@somestore.com")
            }.uniqueResult()!!

            with(dbBrandCustomer) {
                assertThat(this.token).isEqualTo(event.token)
                assertThat(sourceVersion).isEqualTo(1)
                assertThat(deleted).isFalse()
                assertThat(retailerToken).isEqualTo(event.retailerToken)
            }
        }
    }

    @Test
    fun `brand customers can be deleted`() {
        val brandToken = Token.generate<BRAND>()
        val event = testSetupHelper.createBrandCustomer(brandToken)

        transactor.callPrimaryReadOnly { session ->
            val dbBrandCustomer = session.createYawnCriteria(DbBrandCustomerTable) { brandCustomers ->
                addEq(brandCustomers.brandToken, brandToken)
                addEq(brandCustomers.emailAddress, "someone@somestore.com")
            }.uniqueResult()!!

            with(dbBrandCustomer) {
                assertThat(this.token).isEqualTo(event.token)
                assertThat(sourceVersion).isEqualTo(1)
                assertThat(deleted).isFalse()
            }
        }

        testSetupHelper.updateBrandCustomer(event.token) { it.copy(deleted = true) }

        transactor.callPrimaryReadOnly { session ->
            val dbBrandCustomer = session.createYawnCriteria(DbBrandCustomerTable) { brandCustomers ->
                addEq(brandCustomers.brandToken, brandToken)
                addEq(brandCustomers.emailAddress, "someone@somestore.com")
            }.uniqueResult()!!

            with(dbBrandCustomer) {
                assertThat(this.token).isEqualTo(event.token)
                assertThat(sourceVersion).isEqualTo(2L)
                assertThat(deleted).isTrue()
            }
        }
    }

    @Test
    fun `changing between sources is synced`() {
        val brandToken = Token.generate<BRAND>()
        val event = testSetupHelper.createBrandCustomer(brandToken)

        val newEvent = testSetupHelper.updateBrandCustomer(event.token) { it.copy(source = DIRECT_LINK) }

        transactor.callPrimaryReadOnly { session ->
            val dbBrandCustomer = session.createYawnCriteria(DbBrandCustomerTable) { brandCustomers ->
                addEq(brandCustomers.brandToken, brandToken)
                addEq(brandCustomers.emailAddress, "someone@somestore.com")
            }.uniqueResult()!!

            with(dbBrandCustomer) {
                assertThat(this.token).isEqualTo(event.token)
                assertThat(sourceVersion).isEqualTo(2L)
                assertThat(source).isEqualTo(DIRECT_LINK)
                assertThat(deleted).isFalse()
            }
        }

        testSetupHelper.updateBrandCustomer(newEvent.token) { it.copy(source = MARKETPLACE) }

        transactor.callPrimaryReadOnly { session ->
            val dbBrandCustomer = session.createYawnCriteria(DbBrandCustomerTable) { brandCustomers ->
                addEq(brandCustomers.brandToken, brandToken)
                addEq(brandCustomers.emailAddress, "someone@somestore.com")
            }.uniqueResult()!!

            with(dbBrandCustomer) {
                assertThat(this.token).isEqualTo(event.token)
                assertThat(sourceVersion).isEqualTo(3L)
                assertThat(source).isEqualTo(MARKETPLACE)
                assertThat(deleted).isFalse()
            }
        }

        testSetupHelper.updateBrandCustomer(newEvent.token) { it.copy(source = BRAND_WIDGET) }

        transactor.callPrimaryReadOnly { session ->
            val dbBrandCustomer = session.createYawnCriteria(DbBrandCustomerTable) { brandCustomers ->
                addEq(brandCustomers.brandToken, brandToken)
                addEq(brandCustomers.emailAddress, "someone@somestore.com")
            }.uniqueResult()!!

            with(dbBrandCustomer) {
                assertThat(this.token).isEqualTo(event.token)
                assertThat(sourceVersion).isEqualTo(4L)
                assertThat(source).isEqualTo(BRAND_WIDGET)
                assertThat(deleted).isFalse()
            }
        }
    }
}
