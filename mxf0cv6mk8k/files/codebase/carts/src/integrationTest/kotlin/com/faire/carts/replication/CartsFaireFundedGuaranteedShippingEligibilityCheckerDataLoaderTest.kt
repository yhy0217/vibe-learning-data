package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_ACCOUNT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.retailers.createRetailerAccount
import com.faire.retailers.updateRetailerAccount
import com.faire.shipments.faireFundedGuaranteedShipping.FaireFundedGuaranteedShippingEligibilityChecker
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.UPMARKET_PLUS)
internal class CartsFaireFundedGuaranteedShippingEligibilityCheckerDataLoaderTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var faireFundedGuaranteedShippingEligibilityChecker: FaireFundedGuaranteedShippingEligibilityChecker

    @Test
    fun `loads upmarket plus retailer status from replicated retailer account`() {
        val retailerAccountToken = Token.generate<RETAILER_ACCOUNT>()
        val retailerToken = Token.generate<RETAILER>()
        serviceEventFixture.createRetailerAccount(
            retailerAccountToken = retailerAccountToken,
            retailerToken = retailerToken,
        )

        serviceEventFixture.updateRetailerAccount(retailerAccountToken) { event ->
            event.copy(
                isUpmarketPlusRetailer = true,
                emailDomain = "corp.example.com",
            )
        }

        assertThat(faireFundedGuaranteedShippingEligibilityChecker.isUpmRetailer(retailerToken)).isTrue()
    }
}
