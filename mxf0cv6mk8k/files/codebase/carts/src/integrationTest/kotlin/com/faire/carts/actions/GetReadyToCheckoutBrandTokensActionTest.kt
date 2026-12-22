package com.faire.carts.actions

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.proto.GetReadyToCheckoutBrandTokensRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.S2sGrpcCartsServiceClientFactory
import com.faire.core.cache.TestCoreWireCacheModule
import com.faire.core.env.ConfigVars
import com.faire.core.http.S2sGrpcClientFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.FaireAuthModule
import com.faire.test.ReusableModules
import com.squareup.wire.GrpcException
import com.squareup.wire.GrpcStatus
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.jetty.JettyService
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetReadyToCheckoutBrandTokensActionTest {
    @MiskTestModule
    val module = ReusableModules.combine(TestCartsAppModule(), TestCoreWireCacheModule, FaireAuthModule())

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var s2sGrpcClientFactory: S2sGrpcClientFactory

    @Inject
    private lateinit var jettyService: JettyService

    @Inject
    private lateinit var configVars: ConfigVars

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `is empty when the retailer has no brands in the cart`() {
        assertThat(retailerUser.getReadyToCheckoutBrandTokens()).isEmpty()
    }

    @Test
    fun `includes every brand in the cart that has no blocking reason`() {
        val (brand1, product1, productOption1) = testSetupHelper.createProduct()
        val (brand2, product2, productOption2) = testSetupHelper.createProduct()
        retailerUser.addToCart(product1, productOption1, quantity = 10)
        retailerUser.addToCart(product2, productOption2, quantity = 10)

        assertThat(retailerUser.getReadyToCheckoutBrandTokens()).containsExactlyInAnyOrder(brand1.token, brand2.token)
    }

    @Test
    fun `is reachable over gRPC from the backend service and rejects callers without a user session`() {
        val client = S2sGrpcCartsServiceClientFactory.create(
            s2sGrpcClientFactory = s2sGrpcClientFactory,
            jettyService = jettyService,
            configVars = configVars,
            callingServiceName = "backend",
        )

        assertThatThrownBy {
            client.GetReadyToCheckoutBrandTokens().executeBlocking(GetReadyToCheckoutBrandTokensRequest())
        }
            .isInstanceOfSatisfying(GrpcException::class.java) {
                assertThat(it.grpcStatus).isEqualTo(GrpcStatus.UNAUTHENTICATED)
            }
    }
}
