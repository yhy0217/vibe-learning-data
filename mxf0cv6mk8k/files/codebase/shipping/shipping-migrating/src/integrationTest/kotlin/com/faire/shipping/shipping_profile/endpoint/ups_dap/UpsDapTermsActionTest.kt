package com.faire.shipping.shipping_profile.endpoint.ups_dap

import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.api.isUnauthorized
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.misk.web.WebActionHandlerTester
import com.faire.persistence.Transactor
import com.faire.proto.shipping.api.GetUpsDapTermsStateResponse
import com.faire.proto.shipping.api.UpdateUpsDapTermsRequest
import com.faire.proto.shipping.api.UpdateUpsDapTermsResponse
import com.faire.proto.shipping.api.UpsDapTermsState
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.ups_dap.service.UpsDapCarrierAccountService
import com.faire.shipping.users.BrandUserTester
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.mediatype.MediaTypes
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.reflect.jvm.javaMethod

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class UpsDapTermsActionTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestShippingAppModule())
            install(WebActionHandlerTester.Module)
        }
    }

    @Inject
    private lateinit var webActionHandlerTester: WebActionHandlerTester

    @Inject
    private lateinit var upsDapTermsAction: UpsDapTermsAction

    @Inject
    private lateinit var upsDapCarrierAccountService: UpsDapCarrierAccountService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var shippingBrandSeeder: ShippingBrandSeeder

    @Inject
    private lateinit var shippingAddressSeeder: ShippingAddressSeeder

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var brandToken: Token<TokenType.BRAND>
    private lateinit var addressToken: Token<TokenType.ADDRESS>
    private lateinit var brandUserTester: BrandUserTester
    private lateinit var userFullName: String

    @BeforeEach
    fun setUp() {
        brandUserTester = brandUserTesterFactory.create()
        brandToken = brandUserTester.getBrandToken()
        userFullName = "${brandUserTester.basicUser.firstName} ${brandUserTester.basicUser.lastName}"
        addressToken = shippingAddressSeeder.create()
        shippingBrandSeeder.create(token = brandToken)
    }

    @Test
    fun `API methods should go to the get ups dap term`() {
        assertThat(
            webActionHandlerTester.handlerFor(
                method = "GET",
                path = "/api/v3/shipping/ups-dap/get-terms-state",
                mediaType = MediaTypes.APPLICATION_JSON,
            ),
        ).isEqualTo(UpsDapTermsAction::getUpsDapTerms.javaMethod)
    }

    @Test
    fun `API methods should go to the update ups dap term`() {
        assertThat(
            webActionHandlerTester.handlerFor(
                method = "POST",
                path = "/api/v3/shipping/ups-dap/update-terms",
                mediaType = MediaTypes.APPLICATION_JSON,
            ),
        ).isEqualTo(UpsDapTermsAction::updateUpsDapTerms.javaMethod)
    }

    @Test
    fun `updateUpsDapTerms accepts terms for brand shipping address`() {
        upsDapCarrierAccountService.createCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = brandUserTester.basicUser.emailAddress,
            userFullName = userFullName,
        )
        val request = UpdateUpsDapTermsRequest(
            brandToken = brandToken.id,
            addressToken = addressToken.id,
            termsState = UpsDapTermsState.ACCEPTED,
        )

        brandUserTester.setUpSession()
        val response = updateUpsDapTerms(request)

        assertThat(response.carrierAccount).isNotNull()
        assertThat(response.carrierAccount!!.termsState).isEqualTo(UpsDapTermsState.ACCEPTED)
        assertThat(response.carrierAccount!!.carrierAccountId).isNotNull()
    }

    @Test
    fun `updateUpsDapTerms declines terms for brand shipping address`() {
        upsDapCarrierAccountService.createCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = brandUserTester.basicUser.emailAddress,
            userFullName = userFullName,
        )

        val request = UpdateUpsDapTermsRequest(
            brandToken = brandToken.id,
            addressToken = addressToken.id,
            termsState = UpsDapTermsState.DECLINED,
        )
        brandUserTester.setUpSession()
        val response = updateUpsDapTerms(request)

        assertThat(response.carrierAccount).isNotNull()
        assertThat(response.carrierAccount!!.termsState).isEqualTo(UpsDapTermsState.DECLINED)
        assertThat(response.carrierAccount!!.carrierAccountId).isNotNull()
    }

    @Test
    fun `updateUpsDapTerms fails when carrier account does not exist`() {
        val request = UpdateUpsDapTermsRequest(
            brandToken = brandToken.id,
            addressToken = addressToken.id,
            termsState = UpsDapTermsState.ACCEPTED,
        )

        brandUserTester.setUpSession()
        assertThatThrownBy {
            updateUpsDapTerms(request)
        }.isNotFound()
    }

    @Test
    fun `updateUpsDapTerms fails with invalid termsState`() {
        upsDapCarrierAccountService.createCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = brandUserTester.basicUser.emailAddress,
            userFullName = userFullName,
        )
        val request = UpdateUpsDapTermsRequest(
            brandToken = brandToken.id,
            addressToken = addressToken.id,
            termsState = UpsDapTermsState.UPS_DAP_TERMS_STATE_UNKNOWN,
        )

        brandUserTester.setUpSession()
        assertThatThrownBy {
            updateUpsDapTerms(request)
        }.isBadRequest("termsState must be ACCEPTED or DECLINED")
    }

    @Test
    fun `updateUpsDapTerms fails when no session data`() {
        val request = UpdateUpsDapTermsRequest(
            brandToken = brandToken.id,
            addressToken = addressToken.id,
            termsState = UpsDapTermsState.ACCEPTED,
        )

        assertThatThrownBy {
            updateUpsDapTerms(request)
        }.isUnauthorized()
    }

    @Test
    fun `getUpsDapTerms returns accepted terms state`() {
        upsDapCarrierAccountService.createCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = brandUserTester.basicUser.emailAddress,
            userFullName = userFullName,
        )
        upsDapCarrierAccountService.acceptTermsForBrandShippingAddressCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
        )

        brandUserTester.setUpSession()
        val response = getUpsDapTerms(
            brandToken = brandToken.id,
            addressToken = addressToken.id,
        )

        assertThat(response.termsState).isEqualTo(UpsDapTermsState.ACCEPTED)
    }

    @Test
    fun `getUpsDapTerms returns declined terms state`() {
        upsDapCarrierAccountService.createCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = brandUserTester.basicUser.emailAddress,
            userFullName = userFullName,
        )
        upsDapCarrierAccountService.declineTermsForBrandShippingAddressCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
        )

        brandUserTester.setUpSession()
        val response = getUpsDapTerms(
            brandToken = brandToken.id,
            addressToken = addressToken.id,
        )

        assertThat(response.termsState).isEqualTo(UpsDapTermsState.DECLINED)
    }

    @Test
    fun `getUpsDapTerms returns pending terms state`() {
        upsDapCarrierAccountService.createCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = brandUserTester.basicUser.emailAddress,
            userFullName = userFullName,
        )

        brandUserTester.setUpSession()
        val response = getUpsDapTerms(
            brandToken = brandToken.id,
            addressToken = addressToken.id,
        )

        assertThat(response.termsState).isEqualTo(UpsDapTermsState.PENDING)
    }

    @Test
    fun `getUpsDapTerms returns null terms state when carrier account does not exist`() {
        brandUserTester.setUpSession()
        val response = getUpsDapTerms(
            brandToken = brandToken.id,
            addressToken = addressToken.id,
        )

        assertThat(response.termsState).isNull()
    }

    @Test
    fun `getUpsDapTerms fails when no session data`() {
        assertThatThrownBy {
            getUpsDapTerms(
                brandToken = brandToken.id,
                addressToken = addressToken.id,
            )
        }.isUnauthorized()
    }

    @Test
    fun `getUpsDapTerms fails with missing brandToken`() {
        brandUserTester.setUpSession()
        assertThatThrownBy {
            getUpsDapTerms(
                brandToken = null,
                addressToken = addressToken.id,
            )
        }.satisfies { exception ->
            assertThat(exception).isInstanceOf(IllegalArgumentException::class.java)
            assertThat(exception.message).isEqualTo("brandToken is required")
        }
    }

    @Test
    fun `getUpsDapTerms fails with missing addressToken`() {
        brandUserTester.setUpSession()
        assertThatThrownBy {
            getUpsDapTerms(
                brandToken = brandToken.id,
                addressToken = null,
            )
        }.satisfies { exception ->
            assertThat(exception).isInstanceOf(IllegalArgumentException::class.java)
            assertThat(exception.message).isEqualTo("addressToken is required")
        }
    }

    /**
     * Invokes the action inside a real Misk action scope (as a request would), so
     * [com.faire.persistence.MigratingEntityRouter.route] in [UpsDapTermsAction]
     * can resolve the action-scoped DatabaseSelector.
     */
    private fun getUpsDapTerms(brandToken: String?, addressToken: String?): GetUpsDapTermsStateResponse =
        actionScopedRequestInformationProvider.enteringActionScope {
            upsDapTermsAction.getUpsDapTerms(
                brandToken = brandToken,
                addressToken = addressToken,
            )
        }

    private fun updateUpsDapTerms(request: UpdateUpsDapTermsRequest): UpdateUpsDapTermsResponse =
        actionScopedRequestInformationProvider.enteringActionScope {
            upsDapTermsAction.updateUpsDapTerms(request)
        }
}
