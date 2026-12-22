package com.faire.carts.replication

import com.faire.brand.BrandMinimums
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbBrandCustomerTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandCustomer
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class BrandCustomerEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandMinimumsDataLoader: BrandMinimums.DataLoader

    @Test
    fun `upserting brand customer`() {
        val brandToken = Token.generate<BRAND>()
        val event = testSetupHelper.createBrandCustomer(brandToken)

        transactor.callPrimaryReadOnly { session ->
            val dbBrandCustomer = session.createYawnCriteria(DbBrandCustomerTable) { brandCustomers ->
                addEq(brandCustomers.brandToken, brandToken)
                addEq(brandCustomers.emailAddress, "someone@somestore.com")
            }.uniqueResult()!!

            with(dbBrandCustomer) {
                assertThat(this.token).isEqualTo(event.token)
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(sourceVersion).isEqualTo(1)
                assertThat(deleted).isFalse()
                assertThat(source).isEqualTo(BrandCustomer.Source.MARKETPLACE)
                assertThat(state).isEqualTo(BrandCustomer.State.NEW)
                assertThat(type).isEqualTo(BrandCustomer.Type.ACCOUNT)
                assertThat(retailerToken).isEqualTo(event.retailerToken)
                assertThat(createdAt).isEqualTo(clock.currentDateTime())
            }
        }

        testSetupHelper
            .updateBrandCustomer(event.token) { event -> event.copy(type = BrandCustomer.Type.LEAD, deleted = true) }

        transactor.callPrimaryReadOnly { session ->
            val dbBrandCustomer = session.createYawnCriteria(DbBrandCustomerTable) { brandCustomers ->
                addEq(brandCustomers.brandToken, brandToken)
                addEq(brandCustomers.emailAddress, "someone@somestore.com")
            }.uniqueResult()!!
            with(dbBrandCustomer) {
                assertThat(this.token).isEqualTo(event.token)
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(sourceVersion).isEqualTo(2L)
                assertThat(deleted).isTrue()
                assertThat(source).isEqualTo(BrandCustomer.Source.MARKETPLACE)
                assertThat(state).isEqualTo(BrandCustomer.State.NEW)
                assertThat(type).isEqualTo(BrandCustomer.Type.LEAD)
                assertThat(retailerToken).isEqualTo(event.retailerToken)
                assertThat(createdAt).isEqualTo(clock.currentDateTime())
            }
        }
    }

    @Test
    fun `load brands who uploaded retailer as account`() {
        val user1 = testSetupHelper.createUser(emailAddress = "user1@faire.com")
        val retailer1 = testSetupHelper.createRetailer(ownerUserToken = user1.token)

        val user2 = testSetupHelper.createUser(emailAddress = "user2@faire.com")
        val retailer2 = testSetupHelper.createRetailer(ownerUserToken = user2.token)

        val ownerlessRetailer = testSetupHelper.createRetailer()

        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val brandToken3 = Token.generate<BRAND>()
        val brandToken4 = Token.generate<BRAND>()

        testSetupHelper.createBrandCustomer(brandToken1, emailAddress = "user1@faire.com")
        testSetupHelper.createBrandCustomer(
            brandToken2,
            emailAddress = "user1@faire.com",
            source = BrandCustomer.Source.UPLOAD,
            type = BrandCustomer.Type.ACCOUNT,
        )
        testSetupHelper.createBrandCustomer(
            brandToken3,
            emailAddress = "user1@faire.com",
            source = BrandCustomer.Source.UPLOAD,
            type = BrandCustomer.Type.LEAD, // should not be included in the result, since it's not an account
        )

        testSetupHelper.createBrandCustomer(
            brandToken1,
            emailAddress = "user2@faire.com",
            source = BrandCustomer.Source.UPLOAD,
        )
        testSetupHelper.createBrandCustomer(
            brandToken3,
            emailAddress = "user2@faire.com",
            source = BrandCustomer.Source.INVOICING,
        )

        testSetupHelper.createBrandCustomer(brandToken4)

        assertThat(brandMinimumsDataLoader.loadBrandsWhoUploadedRetailerAsAccount(retailer1.token))
            .containsExactlyInAnyOrder(brandToken2)
        assertThat(brandMinimumsDataLoader.loadBrandsWhoUploadedRetailerAsAccount(retailer2.token))
            .containsExactlyInAnyOrder(brandToken1, brandToken3)
        assertThat(brandMinimumsDataLoader.loadBrandsWhoUploadedRetailerAsAccount(ownerlessRetailer.token)).isEmpty()
    }
}
