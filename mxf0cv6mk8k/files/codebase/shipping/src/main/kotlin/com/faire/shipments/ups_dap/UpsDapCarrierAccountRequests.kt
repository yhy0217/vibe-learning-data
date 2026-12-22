package com.faire.shipments.ups_dap

import com.faire.address.Country
import com.faire.proto.data.Address
import com.faire.proto.easypost.EasyPostCreateUpsDapCarrierAccountRequest
import com.faire.proto.easypost.EasyPostCreateUpsDapCarrierAccountResponse

private const val CARRIER_ACCOUNT_TYPE = "UpsDapPlatformAccount"
private const val CARRIER_ACCOUNT_ID_PREFIX = "ca_"
private const val MAX_COMPANY_NAME_CHARACTER_COUNT = 30
private const val MAX_POSTAL_CODE_CHARACTER_COUNT = 5

internal object UpsDapCarrierAccountRequests {
    fun build(
        address: Address,
        companyName: String,
        contactName: String?,
        email: String?,
    ): EasyPostCreateUpsDapCarrierAccountRequest {
        return EasyPostCreateUpsDapCarrierAccountRequest(
            carrier_account = EasyPostCreateUpsDapCarrierAccountRequest.UpsDapCarrierAccount(
                type = CARRIER_ACCOUNT_TYPE,
                name = contactName?.take(MAX_COMPANY_NAME_CHARACTER_COUNT),
                company = companyName.take(MAX_COMPANY_NAME_CHARACTER_COUNT),
                street1 = UpsDapAddressSanitizer.sanitizeStreet(address.address1),
                street2 = UpsDapAddressSanitizer.sanitizeStreet(address.address2),
                city = UpsDapAddressSanitizer.sanitizeCity(address.city),
                state = address.state,
                postal_code = address.postalCode?.take(MAX_POSTAL_CODE_CHARACTER_COUNT),
                country = Country.fromIsoCode(address.country)?.iso3166alpha2?.name,
                phone = address.phoneNumber,
                email = email,
            ),
        )
    }

    fun validCarrierAccountId(response: EasyPostCreateUpsDapCarrierAccountResponse): String? {
        return response.id?.takeIf {
            it.startsWith(CARRIER_ACCOUNT_ID_PREFIX) && response.type == CARRIER_ACCOUNT_TYPE
        }
    }
}
