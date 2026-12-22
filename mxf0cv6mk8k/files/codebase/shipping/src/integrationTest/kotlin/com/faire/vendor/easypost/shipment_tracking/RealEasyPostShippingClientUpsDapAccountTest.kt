package com.faire.vendor.easypost.shipment_tracking

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.easypost.EasyPostError
import com.faire.shipments.UpsDapCarrierAccountBlacklistAddressQueries
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.vendor.easypost.FakeUpsDapGhostAccountEasyPostServiceApi
import com.faire.vendor.easypost.api.EasyPostShippingClient
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BRAND_EMAIL_ADDRESS = "test-brand@example.com"
private const val INVALID_PICKUP_ADDRESS_MESSAGE = "Missing or Invalid Pickup Address."
private const val UPS_DAP_INVALID_ADDRESS_MESSAGE = "Please correct your address to display UPS rates. Common issues include " +
    "missing phone numbers, addresses with PO boxes, and invalid abbreviations."
private const val USER_FULL_NAME = "Test User"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class RealEasyPostShippingClientUpsDapAccountTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var upsDapGhostAccountEasyPostServiceApi: FakeUpsDapGhostAccountEasyPostServiceApi

    @Inject
    private lateinit var easyPostClient: EasyPostShippingClient

    @Inject
    private lateinit var shippingBrandSeeder: ShippingBrandSeeder

    @Inject
    private lateinit var shippingAddressSeeder: ShippingAddressSeeder

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandToken: Token<BRAND>
    private lateinit var addressToken: Token<ADDRESS>

    @BeforeEach
    fun setup() {
        brandToken = shippingBrandSeeder.create()
        addressToken = shippingAddressSeeder.create()
    }

    @Test
    fun `createUpsDapCarrierAccount returns carrier account ID on success`() {
        val result = easyPostClient.createUpsDapCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = BRAND_EMAIL_ADDRESS,
            userFullName = USER_FULL_NAME,
        )

        assertThat(result.carrierAccountId).startsWith("ca_")
        assertThat(result.accountNumber).isNotBlank()
        assertThat(result.errorMessage).isNull()
    }

    @Test
    fun `createUpsDapCarrierAccount returns empty result when EasyPost returns non address error`() {
        upsDapGhostAccountEasyPostServiceApi.failNextCreateUpsDapCarrierAccountWithError(
            error = easyPostError(
                code = "PARAMETER.INVALID_TYPE",
                message = "Invalid parameter",
            ),
        )

        val response = easyPostClient.createUpsDapCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = BRAND_EMAIL_ADDRESS,
            userFullName = USER_FULL_NAME,
        )
        assertThat(response.carrierAccountId).isNull()
        assertThat(response.errorMessage).isNull()
        assertThat(blacklistAddressExists()).isFalse()
    }

    @Test
    fun `createUpsDapCarrierAccount blacklists address and surfaces error message on invalid pickup address`() {
        upsDapGhostAccountEasyPostServiceApi.failNextCreateUpsDapCarrierAccountWithError(
            error = easyPostError(
                code = "422",
                message = INVALID_PICKUP_ADDRESS_MESSAGE,
            ),
        )

        val response = easyPostClient.createUpsDapCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = BRAND_EMAIL_ADDRESS,
            userFullName = USER_FULL_NAME,
        )

        assertThat(response.carrierAccountId).isNull()
        assertThat(response.errorMessage).isEqualTo(UPS_DAP_INVALID_ADDRESS_MESSAGE)
        with(findBlacklistAddress()!!) {
            assertThat(failureReason).isEqualTo(EasyPostShipmentServiceException.Type.UPS_DAP_MISSING_OR_INVALID_PICKUP_ADDRESS)
            assertThat(lastFailureMessage).isEqualTo(
                easyPostDebugMessage(code = "422", message = INVALID_PICKUP_ADDRESS_MESSAGE),
            )
        }
    }

    @Test
    fun `createUpsDapCarrierAccount reuses blacklist without retrying EasyPost`() {
        upsDapGhostAccountEasyPostServiceApi.failNextCreateUpsDapCarrierAccountWithError(
            error = easyPostError(
                code = "422",
                message = "Missing or Invalid Pickup Address.",
            ),
        )
        easyPostClient.createUpsDapCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = BRAND_EMAIL_ADDRESS,
            userFullName = USER_FULL_NAME,
        )
        val requestCountAfterBlacklist = upsDapGhostAccountEasyPostServiceApi.createUpsDapCarrierAccountRequests.size

        val response = easyPostClient.createUpsDapCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = BRAND_EMAIL_ADDRESS,
            userFullName = USER_FULL_NAME,
        )

        assertThat(response.carrierAccountId).isNull()
        assertThat(response.errorMessage).isEqualTo(UPS_DAP_INVALID_ADDRESS_MESSAGE)
        assertThat(upsDapGhostAccountEasyPostServiceApi.createUpsDapCarrierAccountRequests).hasSize(requestCountAfterBlacklist)
    }

    @Test
    fun `createUpsDapCarrierAccount does not write again when address is already blacklisted`() {
        upsDapGhostAccountEasyPostServiceApi.failNextCreateUpsDapCarrierAccountWithError(
            error = easyPostError(
                code = "422",
                message = INVALID_PICKUP_ADDRESS_MESSAGE,
            ),
        )
        easyPostClient.createUpsDapCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = BRAND_EMAIL_ADDRESS,
            userFullName = USER_FULL_NAME,
        )
        val firstBlacklistAddress = findBlacklistAddress()!!
        val requestCountAfterBlacklist = upsDapGhostAccountEasyPostServiceApi.createUpsDapCarrierAccountRequests.size

        val response = easyPostClient.createUpsDapCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = BRAND_EMAIL_ADDRESS,
            userFullName = USER_FULL_NAME,
        )

        with(findBlacklistAddress()!!) {
            assertThat(id).isEqualTo(firstBlacklistAddress.id)
            assertThat(failureReason).isEqualTo(firstBlacklistAddress.failureReason)
            assertThat(lastFailureMessage).isEqualTo(firstBlacklistAddress.lastFailureMessage)
        }
        assertThat(response.errorMessage).isEqualTo(UPS_DAP_INVALID_ADDRESS_MESSAGE)
        assertThat(upsDapGhostAccountEasyPostServiceApi.createUpsDapCarrierAccountRequests).hasSize(requestCountAfterBlacklist)
    }

    @Test
    fun `createUpsDapCarrierAccount does not blacklist timeout errors`() {
        upsDapGhostAccountEasyPostServiceApi.failNextCreateUpsDapCarrierAccountWithError(
            error = easyPostError(
                code = "TIMEOUT_EXCEEDED",
                message = "The request could not be completed because an internal timeout was exceeded.",
            ),
            statusCode = 504,
        )

        val response = easyPostClient.createUpsDapCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = BRAND_EMAIL_ADDRESS,
            userFullName = USER_FULL_NAME,
        )

        assertThat(response.carrierAccountId).isNull()
        assertThat(response.errorMessage).isNull()
        assertThat(blacklistAddressExists()).isFalse()
    }

    @Test
    fun `createUpsDapCarrierAccount blacklists all UPS DAP address error classes`() {
        val addressErrors = listOf(
            easyPostError(
                code = "422",
                message = "Missing or Invalid Billing Address.; Missing or Invalid Pickup Address.",
            ),
            easyPostError(
                code = "422",
                message = "Missing or Invalid Contact Name in Pickup Address.",
            ),
            easyPostError(
                code = "422",
                message = "Invalid or Ambiguous Postal Code.",
            ),
            easyPostError(
                code = "422",
                message = "Invalid Address, account creation failed. UPS returned address candidate: {'addressType': 'pickup'}",
            ),
            easyPostError(
                code = "PARAMETER.REQUIRED",
                message = "Missing required parameter.",
                errors = listOf(
                    EasyPostError.Error.FieldError(
                        field_ = "phone",
                        message = "is required but missing",
                    ),
                ),
            ),
        )

        for (error in addressErrors) {
            val nextAddressToken = createAddressToken()
            upsDapGhostAccountEasyPostServiceApi.failNextCreateUpsDapCarrierAccountWithError(error)

            val response = easyPostClient.createUpsDapCarrierAccount(
                brandToken = brandToken,
                addressToken = nextAddressToken,
                brandEmailAddress = BRAND_EMAIL_ADDRESS,
                userFullName = USER_FULL_NAME,
            )

            assertThat(response.errorMessage).isEqualTo(UPS_DAP_INVALID_ADDRESS_MESSAGE)
            assertThat(findBlacklistAddress(nextAddressToken)).isNotNull()
        }
    }

    @Test
    fun `getUpsDapCarrierAccountNumber returns account number for existing carrier account`() {
        val carrierAccountId = easyPostClient.createUpsDapCarrierAccount(
            brandToken = brandToken,
            addressToken = addressToken,
            brandEmailAddress = BRAND_EMAIL_ADDRESS,
            userFullName = USER_FULL_NAME,
        ).carrierAccountId!!

        val accountNumber = easyPostClient.getUpsDapCarrierAccountNumber(carrierAccountId)

        assertThat(accountNumber).isNotBlank()
    }

    @Test
    fun `getUpsDapCarrierAccountNumber returns null when carrier account does not exist`() {
        val accountNumber = easyPostClient.getUpsDapCarrierAccountNumber("ca_does_not_exist")

        assertThat(accountNumber).isNull()
    }

    private fun easyPostError(
        code: String,
        message: String,
        errors: List<EasyPostError.Error.FieldError> = listOf(),
    ): EasyPostError.Error {
        return EasyPostError.Error(
            code = code,
            message = message,
            errors = errors,
        )
    }

    private fun easyPostDebugMessage(code: String?, message: String?): String {
        return "easyPostCode=$code; easyPostMessage=$message"
    }

    private fun createAddressToken(): Token<ADDRESS> {
        return shippingAddressSeeder.create()
    }

    private fun blacklistAddressExists(
        token: Token<ADDRESS> = addressToken,
    ): Boolean {
        return transactor.callReplicaReadOnly { session ->
            UpsDapCarrierAccountBlacklistAddressQueries.existsByBrandTokenAndAddressToken(
                session = session,
                brandToken = brandToken,
                addressToken = token,
            )
        }
    }

    private fun findBlacklistAddress(
        token: Token<ADDRESS> = addressToken,
    ) = transactor.callReplicaReadOnly { session ->
        UpsDapCarrierAccountBlacklistAddressQueries.findByBrandTokenAndAddressToken(
            session = session,
            brandToken = brandToken,
            addressToken = token,
        )
    }
}
