package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbBrandRetailerBlacklistTable
import com.faire.common.Token
import com.faire.common.TokenType.BLACKLIST
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BlacklistRequest
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class BlacklistV2EventConsumerTest {

    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `upserting blacklist`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val blacklistToken = Token.generate<BLACKLIST>()
        testSetupHelper.createBlacklist(
            blacklistToken = blacklistToken,
            brandToken = brandToken,
            retailerToken = retailerToken,
            action = BlacklistRequest.BlacklistAction.MAKER_RETAILER_PAIR,
        )

        transactor.callReplicaReadOnly { session ->
            val dbBlacklist = session.createYawnCriteria(DbBrandRetailerBlacklistTable) { blacklists ->
                addEq(blacklists.token, blacklistToken)
            }.uniqueResult()!!
            assertThat(dbBlacklist.deleted).isFalse()
            assertThat(dbBlacklist.brandToken).isEqualTo(brandToken)
            assertThat(dbBlacklist.retailerToken).isEqualTo(retailerToken)
        }

        // delete blacklist
        testSetupHelper.updateBlacklist(blacklistToken) { event ->
            event.copy(
                deleted = true,
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbBlacklist = session.createYawnCriteria(DbBrandRetailerBlacklistTable) { blacklists ->
                addEq(blacklists.token, blacklistToken)
            }.uniqueResult()!!
            assertThat(dbBlacklist.deleted).isTrue()
            assertThat(dbBlacklist.brandToken).isEqualTo(brandToken)
            assertThat(dbBlacklist.retailerToken).isEqualTo(retailerToken)
        }

        // undelete blacklist
        testSetupHelper.updateBlacklist(blacklistToken) { event ->
            event.copy(
                deleted = false,
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbBlacklist = session.createYawnCriteria(DbBrandRetailerBlacklistTable) { blacklists ->
                addEq(blacklists.token, blacklistToken)
            }.uniqueResult()!!
            assertThat(dbBlacklist.deleted).isFalse()
            assertThat(dbBlacklist.brandToken).isEqualTo(brandToken)
            assertThat(dbBlacklist.retailerToken).isEqualTo(retailerToken)
        }
    }
}
