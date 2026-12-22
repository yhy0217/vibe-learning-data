package com.faire.carts.actions

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.proto.CreateBrandInvoiceCartRequest
import com.faire.carts.proto.GetBrandInvoiceOrPurchaseOrderCartsRequest
import com.faire.carts.proto.UpdateBrandInvoiceOrPurchaseOrderCartRequest
import com.faire.carts.proto.UpdateRequestCartItem
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.S2sGrpcCartsServiceClientFactory
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.core.env.ConfigVars
import com.faire.core.http.S2sGrpcClientFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CookieData
import com.faire.core.session.SessionCookieCodec
import com.faire.misk.authentication.FaireAuthModule
import com.faire.proto.data.UserRole
import com.faire.session.SessionsClient
import com.faire.session.UpsertUserSessionDataRequest
import com.faire.session.UserSessionData
import com.faire.test.ReusableModules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.jetty.JettyService
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetBrandInvoiceOrPurchaseOrderCartsActionTest {
    @MiskTestModule
    private val module = ReusableModules.combine(
        TestCartsAppModule(),
        FaireAuthModule(),
    )

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var s2sGrpcClientFactory: S2sGrpcClientFactory

    @Inject
    private lateinit var jettyService: JettyService

    @Inject
    private lateinit var configVars: ConfigVars

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var sessionsClient: SessionsClient

    @Inject
    private lateinit var cookieCodec: SessionCookieCodec

    @Test
    fun `can be invoked by backend without a user session`() {
        val retailer = testSetupHelper.createRetailer()
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val cartToken = Token.generate<CART>()

        val grpcClient = createGrpcCartsServiceClient("backend")
        grpcClient.CreateBrandInvoiceCart().executeBlocking(
            CreateBrandInvoiceCartRequest(
                retailerToken = retailer.token.id,
                brandToken = brand.token.id,
                cartToken = cartToken.id,
            ),
        )
        testSetupHelper.createBrandInvoice(brand.token, retailer.token, cartToken)
        grpcClient.UpdateBrandInvoiceOrPurchaseOrderCart().executeBlocking(
            UpdateBrandInvoiceOrPurchaseOrderCartRequest(
                token = cartToken.id,
                items = listOf(
                    UpdateRequestCartItem(
                        productToken = product.token.id,
                        productOptionToken = productOption.token.id,
                        brandToken = brand.token.id,
                        quantity = 1,
                        savedForLater = false,
                    ),
                ),
                isForBrandInvoice = true,
            ),
        )

        val response = grpcClient.GetBrandInvoiceOrPurchaseOrderCarts().executeBlocking(
            GetBrandInvoiceOrPurchaseOrderCartsRequest(tokens = listOf(cartToken.id)),
        )

        assertThat(response.carts).containsKey(cartToken.id)
        assertThat(response.carts.getValue(cartToken.id).items).hasSize(1)
    }

    @Test
    fun `can be invoked by backend with a user session`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val cartToken = Token.generate<CART>()
        val sessionToken = "SESSION_TOKEN_${retailerUser.userToken.id}"
        sessionsClient.UpsertSession().executeBlocking(
            UpsertUserSessionDataRequest(
                data_ = listOf(
                    UserSessionData(
                        user_token = retailerUser.userToken.id,
                        session_token = sessionToken,
                        retailer_token = retailerUser.retailerToken.id,
                        roles = listOf(UserRole.RETAILER),
                    ),
                ),
            ),
        )
        val sessionCookie = cookieCodec.encode(CookieData(sessionToken))

        val grpcClient = createGrpcCartsServiceClient(
            callingServiceName = "backend",
            sessionCookie = sessionCookie,
        )
        grpcClient.CreateBrandInvoiceCart().executeBlocking(
            CreateBrandInvoiceCartRequest(
                retailerToken = retailerUser.retailerToken.id,
                brandToken = brand.token.id,
                cartToken = cartToken.id,
            ),
        )
        testSetupHelper.createBrandInvoice(brand.token, retailerUser.retailerToken, cartToken)
        grpcClient.UpdateBrandInvoiceOrPurchaseOrderCart().executeBlocking(
            UpdateBrandInvoiceOrPurchaseOrderCartRequest(
                token = cartToken.id,
                items = listOf(
                    UpdateRequestCartItem(
                        productToken = product.token.id,
                        productOptionToken = productOption.token.id,
                        brandToken = brand.token.id,
                        quantity = 1,
                        savedForLater = false,
                    ),
                ),
                isForBrandInvoice = true,
            ),
        )

        val response = grpcClient.GetBrandInvoiceOrPurchaseOrderCarts().executeBlocking(
            GetBrandInvoiceOrPurchaseOrderCartsRequest(tokens = listOf(cartToken.id)),
        )

        assertThat(response.carts).containsKey(cartToken.id)
        assertThat(response.carts.getValue(cartToken.id).items).hasSize(1)
    }

    private fun createGrpcCartsServiceClient(
        callingServiceName: String,
        sessionCookie: String? = null,
    ) = S2sGrpcCartsServiceClientFactory.create(
        s2sGrpcClientFactory = s2sGrpcClientFactory,
        jettyService = jettyService,
        configVars = configVars,
        callingServiceName = callingServiceName,
        sessionCookie = sessionCookie,
    )
}
