package com.faire.vendor.easypost

import com.faire.common.TokenCharGenerators
import com.faire.common.test.ResettableFake
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.proto.easypost.EasyPostCreateUpsDapCarrierAccountRequest
import com.faire.proto.easypost.EasyPostCreateUpsDapCarrierAccountResponse
import com.faire.proto.easypost.EasyPostError
import com.faire.retrofit.FakeCall
import com.faire.retrofit.FakeFailedCall
import com.faire.vendor.easypost.api.UpsDapGhostAccountEasyPostServiceApi
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import retrofit2.Call
import retrofit2.Response

private const val ACCOUNT_NUMBER_LENGTH = 6

/**
 * Implements a fake version of [UpsDapGhostAccountEasyPostServiceApi]
 */
@Singleton
class FakeUpsDapGhostAccountEasyPostServiceApi @Inject internal constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val gson: Gson,
) : UpsDapGhostAccountEasyPostServiceApi, ResettableFake {

    val createUpsDapCarrierAccountRequests = mutableListOf<EasyPostCreateUpsDapCarrierAccountRequest>()
    private var nextCreateUpsDapCarrierAccountError: EasyPostError.Error? = null
    private var nextCreateUpsDapCarrierAccountErrorStatusCode = 400
    private var nextCreateUpsDapCarrierAccountSuccessBody: EasyPostCreateUpsDapCarrierAccountResponse? = null
    private var hasNextCreateUpsDapCarrierAccountSuccessBody = false
    private val carrierAccountsById = mutableMapOf<String, EasyPostCreateUpsDapCarrierAccountResponse>()

    fun failNextCreateUpsDapCarrierAccountWithError(
        error: EasyPostError.Error,
        statusCode: Int = 400,
    ) {
        nextCreateUpsDapCarrierAccountError = error
        nextCreateUpsDapCarrierAccountErrorStatusCode = statusCode
    }

    fun returnNextCreateUpsDapCarrierAccountSuccessBody(body: EasyPostCreateUpsDapCarrierAccountResponse?) {
        nextCreateUpsDapCarrierAccountSuccessBody = body
        hasNextCreateUpsDapCarrierAccountSuccessBody = true
    }

    /** Seeds a carrier account so that [getCarrierAccount] can return it, without going through [createUpsDapCarrierAccount]. */
    fun fakeCarrierAccount(carrierAccountId: String, accountNumber: String?) {
        carrierAccountsById[carrierAccountId] = EasyPostCreateUpsDapCarrierAccountResponse(
            id = carrierAccountId,
            object_ = "CarrierAccount",
            type = "UpsDapPlatformAccount",
            readable = "UPSDAPPLATFORM",
            credentials = accountNumber?.let { EasyPostCreateUpsDapCarrierAccountResponse.Credentials(account_number = it) },
        )
    }

    override fun reset() {
        createUpsDapCarrierAccountRequests.clear()
        nextCreateUpsDapCarrierAccountError = null
        nextCreateUpsDapCarrierAccountErrorStatusCode = 400
        nextCreateUpsDapCarrierAccountSuccessBody = null
        hasNextCreateUpsDapCarrierAccountSuccessBody = false
        carrierAccountsById.clear()
    }

    override fun createUpsDapCarrierAccount(
        request: EasyPostCreateUpsDapCarrierAccountRequest,
    ): Call<EasyPostCreateUpsDapCarrierAccountResponse> {
        check(!transactor.inTransaction())
        createUpsDapCarrierAccountRequests.add(request)

        if (nextCreateUpsDapCarrierAccountError != null) {
            val error = gson.toJson(EasyPostError(error = nextCreateUpsDapCarrierAccountError))
            val statusCode = nextCreateUpsDapCarrierAccountErrorStatusCode
            nextCreateUpsDapCarrierAccountError = null
            nextCreateUpsDapCarrierAccountErrorStatusCode = 400
            return FakeFailedCall(code = statusCode, errorBody = error)
        }

        if (hasNextCreateUpsDapCarrierAccountSuccessBody) {
            val body = nextCreateUpsDapCarrierAccountSuccessBody
            nextCreateUpsDapCarrierAccountSuccessBody = null
            hasNextCreateUpsDapCarrierAccountSuccessBody = false
            return FakeCall.mock { Response.success(body) }
        }

        val carrierAccountId = "ca_${TokenCharGenerators.SECURE.generate()}"
        val accountNumber = TokenCharGenerators.SECURE.generate().take(ACCOUNT_NUMBER_LENGTH)
        val currentDateTime = clock.currentDateTime().toString()

        val response = EasyPostCreateUpsDapCarrierAccountResponse(
            id = carrierAccountId,
            object_ = "CarrierAccount",
            type = request.carrier_account?.type,
            clone = false,
            created_at = currentDateTime,
            updated_at = currentDateTime,
            readable = "UPSDAPPLATFORM",
            credentials = EasyPostCreateUpsDapCarrierAccountResponse.Credentials(
                account_number = accountNumber,
            ),
        )
        carrierAccountsById[carrierAccountId] = response

        return FakeCall.mock { Response.success(response) }
    }

    override fun getCarrierAccount(
        carrierAccountId: String,
    ): Call<EasyPostCreateUpsDapCarrierAccountResponse?> {
        check(!transactor.inTransaction())

        val account = carrierAccountsById[carrierAccountId] ?: return FakeFailedCall(
            code = 404,
            errorBody = gson.toJson(
                EasyPostError(
                    error = EasyPostError.Error(code = "NOT_FOUND", message = "The carrier account could not be found"),
                ),
            ),
        )
        return FakeCall.mock { Response.success(account) }
    }
}
