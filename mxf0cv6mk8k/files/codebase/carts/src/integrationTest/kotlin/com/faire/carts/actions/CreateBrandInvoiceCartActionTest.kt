package com.faire.carts.actions

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbBrandCartTable
import com.faire.carts.proto.CreateBrandInvoiceCartRequest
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
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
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
internal class CreateBrandInvoiceCartActionTest {
    @MiskTestModule
    private val module = ReusableModules.combine(
        TestCartsAppModule(),
        FaireAuthModule(),
    )

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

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
        val cartToken = Token.generate<CART>()
        val request = CreateBrandInvoiceCartRequest(
            retailerToken = retailer.token.id,
            brandToken = brand.token.id,
            cartToken = cartToken.id,
        )

        val response = createGrpcCartsServiceClient("backend")
            .CreateBrandInvoiceCart()
            .executeBlocking(request)

        assertThat(response.cartToken).isEqualTo(cartToken.id)

        transactor.callPrimaryReadOnly { session ->
            val dbBrandCart = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, cartToken)
            }.uniqueResult()!!
            assertThat(dbBrandCart.brandToken.id).isEqualTo(brand.token.id)
            assertThat(dbBrandCart.retailerToken).isEqualTo(retailer.token)
        }
    }

    @Test
    fun `can be invoked by backend with a user session`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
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
        val request = CreateBrandInvoiceCartRequest(
            retailerToken = retailerUser.retailerToken.id,
            brandToken = brand.token.id,
            cartToken = cartToken.id,
        )

        val response = createGrpcCartsServiceClient(
            callingServiceName = "backend",
            sessionCookie = sessionCookie,
        )
            .CreateBrandInvoiceCart()
            .executeBlocking(request)

        assertThat(response.cartToken).isEqualTo(cartToken.id)

        transactor.callPrimaryReadOnly { session ->
            val dbBrandCart = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, cartToken)
            }.uniqueResult()!!
            assertThat(dbBrandCart.brandToken.id).isEqualTo(brand.token.id)
            assertThat(dbBrandCart.retailerToken).isEqualTo(retailerUser.retailerToken)
        }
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
