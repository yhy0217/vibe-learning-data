package com.faire.carts.actions

import com.faire.carts.TestCartsAppModule
import com.faire.carts.proto.GetBrandCartAmountsRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.S2sGrpcCartsServiceClientFactory
import com.faire.core.env.ConfigVars
import com.faire.core.http.S2sGrpcClientFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.FaireAuthModule
import com.faire.proto.currency.CurrencyUnit
import com.faire.test.ReusableModules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.jetty.JettyService
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetBrandCartAmountsActionServiceCallTest {
    @MiskTestModule
    val module = ReusableModules.combine(
        TestCartsAppModule(bindUserSessionAuthorizationInterceptor = true),
        FaireAuthModule(),
    )

    @Inject
    private lateinit var s2sGrpcClientFactory: S2sGrpcClientFactory

    @Inject
    private lateinit var jettyService: JettyService

    @Inject
    private lateinit var configVars: ConfigVars

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Test
    fun `accepts an internal service call that carries no user session`() {
        val retailerUser = retailerUserTesterFactory.create()

        val response = S2sGrpcCartsServiceClientFactory.create(
            s2sGrpcClientFactory = s2sGrpcClientFactory,
            jettyService = jettyService,
            configVars = configVars,
            callingServiceName = "backend",
        )
            .GetBrandCartAmounts()
            .executeBlocking(
                GetBrandCartAmountsRequest(
                    token = retailerUser.cartToken.id,
                    currency = CurrencyUnit.USD,
                ),
            )

        assertThat(response.cartAmountsByBrand).isEmpty()
    }
}
