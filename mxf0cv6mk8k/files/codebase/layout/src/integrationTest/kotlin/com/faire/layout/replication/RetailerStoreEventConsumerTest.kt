package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbRetailerStoreTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class RetailerStoreEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `replicates a retailer store`() {
        val expectedRetailerToken = Token.generate<RETAILER>()
        val event = testSetupHelper.createRetailerStore(
            retailerToken = expectedRetailerToken,
            deleted = false,
            default = true,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbStore = session.createYawnCriteria(DbRetailerStoreTable) { stores ->
                addEq(stores.token, event.token)
            }.uniqueResult()!!
            with(dbStore) {
                assertThat(token).isEqualTo(event.token)
                assertThat(retailerToken).isEqualTo(expectedRetailerToken)
                assertThat(deleted).isFalse()
                assertThat(default).isTrue()
                assertThat(sourceVersion).isEqualTo(0L)
            }
        }
    }

    @Test
    fun `later event overwrites the replicated retailer store`() {
        val retailerToken = Token.generate<RETAILER>()
        val event = testSetupHelper.createRetailerStore(
            retailerToken = retailerToken,
            deleted = false,
            default = true,
            version = 0L,
        )

        testSetupHelper.createRetailerStore(
            retailerToken = retailerToken,
            token = event.token,
            deleted = true,
            default = false,
            version = 1L,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbStore = session.createYawnCriteria(DbRetailerStoreTable) { stores ->
                addEq(stores.token, event.token)
            }.uniqueResult()!!
            with(dbStore) {
                assertThat(deleted).isTrue()
                assertThat(default).isFalse()
                assertThat(sourceVersion).isEqualTo(1L)
            }
        }
    }

    @Test
    fun `storefrontAddressToken is synced from RetailerStoreEvent`() {
        val addressToken = Token.generate<ADDRESS>()
        val event = testSetupHelper.createRetailerStore(
            retailerToken = Token.generate(),
            default = true,
            storefrontAddressToken = addressToken,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbStore = session.createYawnCriteria(DbRetailerStoreTable) { stores ->
                addEq(stores.token, event.token)
            }.uniqueResult()!!
            assertThat(dbStore.storefrontAddressToken).isEqualTo(addressToken)
        }
    }

    @Test
    fun `storefrontAddressToken is null when RetailerStoreEvent carries no storefront address token`() {
        val event = testSetupHelper.createRetailerStore(
            retailerToken = Token.generate(),
            default = true,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbStore = session.createYawnCriteria(DbRetailerStoreTable) { stores ->
                addEq(stores.token, event.token)
            }.uniqueResult()!!
            assertThat(dbStore.storefrontAddressToken).isNull()
        }
    }
}
