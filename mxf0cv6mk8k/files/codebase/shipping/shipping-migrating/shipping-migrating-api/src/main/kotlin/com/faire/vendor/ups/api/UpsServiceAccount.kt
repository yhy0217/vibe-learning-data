package com.faire.vendor.ups.api

import com.faire.address.Country
import com.faire.core.env.BackendConfigKey
import com.faire.shipments.ShippingSecretConfigKey

/**
 * This enum class contains backend configuration keys for UPS OAuth credentials.
 */
enum class UpsServiceAccount(
    val accountNumber: ShippingSecretConfigKey,
    val clientId: ShippingSecretConfigKey,
    val clientSecret: ShippingSecretConfigKey,
    val fallbackAccountNumber: BackendConfigKey,
    val fallbackClientId: BackendConfigKey,
    val fallbackClientSecret: BackendConfigKey,
) {
    UPS_AUT(
        accountNumber = ShippingSecretConfigKey.UPS_ACCOUNT_NUMBER_AUT,
        clientId = ShippingSecretConfigKey.UPS_CLIENT_ID_AUT,
        clientSecret = ShippingSecretConfigKey.UPS_CLIENT_SECRET_AUT,
        fallbackAccountNumber = BackendConfigKey.UPS_ACCOUNT_NUMBER_AUT,
        fallbackClientId = BackendConfigKey.UPS_CLIENT_ID_AUT,
        fallbackClientSecret = BackendConfigKey.UPS_CLIENT_SECRET_AUT,
    ),
    UPS_BEL(
        accountNumber = ShippingSecretConfigKey.UPS_ACCOUNT_NUMBER_BEL,
        clientId = ShippingSecretConfigKey.UPS_CLIENT_ID_BEL,
        clientSecret = ShippingSecretConfigKey.UPS_CLIENT_SECRET_BEL,
        fallbackAccountNumber = BackendConfigKey.UPS_ACCOUNT_NUMBER_BEL,
        fallbackClientId = BackendConfigKey.UPS_CLIENT_ID_BEL,
        fallbackClientSecret = BackendConfigKey.UPS_CLIENT_SECRET_BEL,
    ),
    UPS_CAN(
        accountNumber = ShippingSecretConfigKey.UPS_ACCOUNT_NUMBER_CAN,
        clientId = ShippingSecretConfigKey.UPS_CLIENT_ID_CAN,
        clientSecret = ShippingSecretConfigKey.UPS_CLIENT_SECRET_CAN,
        fallbackAccountNumber = BackendConfigKey.UPS_ACCOUNT_NUMBER_CAN,
        fallbackClientId = BackendConfigKey.UPS_CLIENT_ID_CAN,
        fallbackClientSecret = BackendConfigKey.UPS_CLIENT_SECRET_CAN,
    ),
    UPS_DEU(
        accountNumber = ShippingSecretConfigKey.UPS_ACCOUNT_NUMBER_DEU,
        clientId = ShippingSecretConfigKey.UPS_CLIENT_ID_DEU,
        clientSecret = ShippingSecretConfigKey.UPS_CLIENT_SECRET_DEU,
        fallbackAccountNumber = BackendConfigKey.UPS_ACCOUNT_NUMBER_DEU,
        fallbackClientId = BackendConfigKey.UPS_CLIENT_ID_DEU,
        fallbackClientSecret = BackendConfigKey.UPS_CLIENT_SECRET_DEU,
    ),
    UPS_DNK(
        accountNumber = ShippingSecretConfigKey.UPS_ACCOUNT_NUMBER_DNK,
        clientId = ShippingSecretConfigKey.UPS_CLIENT_ID_DNK,
        clientSecret = ShippingSecretConfigKey.UPS_CLIENT_SECRET_DNK,
        fallbackAccountNumber = BackendConfigKey.UPS_ACCOUNT_NUMBER_DNK,
        fallbackClientId = BackendConfigKey.UPS_CLIENT_ID_DNK,
        fallbackClientSecret = BackendConfigKey.UPS_CLIENT_SECRET_DNK,
    ),
    UPS_ESP(
        accountNumber = ShippingSecretConfigKey.UPS_ACCOUNT_NUMBER_ESP,
        clientId = ShippingSecretConfigKey.UPS_CLIENT_ID_ESP,
        clientSecret = ShippingSecretConfigKey.UPS_CLIENT_SECRET_ESP,
        fallbackAccountNumber = BackendConfigKey.UPS_ACCOUNT_NUMBER_ESP,
        fallbackClientId = BackendConfigKey.UPS_CLIENT_ID_ESP,
        fallbackClientSecret = BackendConfigKey.UPS_CLIENT_SECRET_ESP,
    ),
    UPS_FIN(
        accountNumber = ShippingSecretConfigKey.UPS_ACCOUNT_NUMBER_FIN,
        clientId = ShippingSecretConfigKey.UPS_CLIENT_ID_FIN,
        clientSecret = ShippingSecretConfigKey.UPS_CLIENT_SECRET_FIN,
        fallbackAccountNumber = BackendConfigKey.UPS_ACCOUNT_NUMBER_FIN,
        fallbackClientId = BackendConfigKey.UPS_CLIENT_ID_FIN,
        fallbackClientSecret = BackendConfigKey.UPS_CLIENT_SECRET_FIN,
    ),
    UPS_FRA(
        accountNumber = ShippingSecretConfigKey.UPS_ACCOUNT_NUMBER_FRA,
        clientId = ShippingSecretConfigKey.UPS_CLIENT_ID_FRA,
        clientSecret = ShippingSecretConfigKey.UPS_CLIENT_SECRET_FRA,
        fallbackAccountNumber = BackendConfigKey.UPS_ACCOUNT_NUMBER_FRA,
        fallbackClientId = BackendConfigKey.UPS_CLIENT_ID_FRA,
        fallbackClientSecret = BackendConfigKey.UPS_CLIENT_SECRET_FRA,
    ),
    UPS_GBR(
        accountNumber = ShippingSecretConfigKey.UPS_ACCOUNT_NUMBER_GBR,
        clientId = ShippingSecretConfigKey.UPS_CLIENT_ID_GBR,
        clientSecret = ShippingSecretConfigKey.UPS_CLIENT_SECRET_GBR,
        fallbackAccountNumber = BackendConfigKey.UPS_ACCOUNT_NUMBER_GBR,
        fallbackClientId = BackendConfigKey.UPS_CLIENT_ID_GBR,
        fallbackClientSecret = BackendConfigKey.UPS_CLIENT_SECRET_GBR,
    ),
    UPS_IRL(
        accountNumber = ShippingSecretConfigKey.UPS_ACCOUNT_NUMBER_IRL,
        clientId = ShippingSecretConfigKey.UPS_CLIENT_ID_IRL,
        clientSecret = ShippingSecretConfigKey.UPS_CLIENT_SECRET_IRL,
        fallbackAccountNumber = BackendConfigKey.UPS_ACCOUNT_NUMBER_IRL,
        fallbackClientId = BackendConfigKey.UPS_CLIENT_ID_IRL,
        fallbackClientSecret = BackendConfigKey.UPS_CLIENT_SECRET_IRL,
    ),
    UPS_ITA(
        accountNumber = ShippingSecretConfigKey.UPS_ACCOUNT_NUMBER_ITA,
        clientId = ShippingSecretConfigKey.UPS_CLIENT_ID_ITA,
        clientSecret = ShippingSecretConfigKey.UPS_CLIENT_SECRET_ITA,
        fallbackAccountNumber = BackendConfigKey.UPS_ACCOUNT_NUMBER_ITA,
        fallbackClientId = BackendConfigKey.UPS_CLIENT_ID_ITA,
        fallbackClientSecret = BackendConfigKey.UPS_CLIENT_SECRET_ITA,
    ),
    UPS_NLD(
        accountNumber = ShippingSecretConfigKey.UPS_ACCOUNT_NUMBER_NLD,
        clientId = ShippingSecretConfigKey.UPS_CLIENT_ID_NLD,
        clientSecret = ShippingSecretConfigKey.UPS_CLIENT_SECRET_NLD,
        fallbackAccountNumber = BackendConfigKey.UPS_ACCOUNT_NUMBER_NLD,
        fallbackClientId = BackendConfigKey.UPS_CLIENT_ID_NLD,
        fallbackClientSecret = BackendConfigKey.UPS_CLIENT_SECRET_NLD,
    ),
    UPS_NOR(
        accountNumber = ShippingSecretConfigKey.UPS_ACCOUNT_NUMBER_NOR,
        clientId = ShippingSecretConfigKey.UPS_CLIENT_ID_NOR,
        clientSecret = ShippingSecretConfigKey.UPS_CLIENT_SECRET_NOR,
        fallbackAccountNumber = BackendConfigKey.UPS_ACCOUNT_NUMBER_NOR,
        fallbackClientId = BackendConfigKey.UPS_CLIENT_ID_NOR,
        fallbackClientSecret = BackendConfigKey.UPS_CLIENT_SECRET_NOR,
    ),
    UPS_PRT(
        accountNumber = ShippingSecretConfigKey.UPS_ACCOUNT_NUMBER_PRT,
        clientId = ShippingSecretConfigKey.UPS_CLIENT_ID_PRT,
        clientSecret = ShippingSecretConfigKey.UPS_CLIENT_SECRET_PRT,
        fallbackAccountNumber = BackendConfigKey.UPS_ACCOUNT_NUMBER_PRT,
        fallbackClientId = BackendConfigKey.UPS_CLIENT_ID_PRT,
        fallbackClientSecret = BackendConfigKey.UPS_CLIENT_SECRET_PRT,
    ),
    UPS_SWE(
        accountNumber = ShippingSecretConfigKey.UPS_ACCOUNT_NUMBER_SWE,
        clientId = ShippingSecretConfigKey.UPS_CLIENT_ID_SWE,
        clientSecret = ShippingSecretConfigKey.UPS_CLIENT_SECRET_SWE,
        fallbackAccountNumber = BackendConfigKey.UPS_ACCOUNT_NUMBER_SWE,
        fallbackClientId = BackendConfigKey.UPS_CLIENT_ID_SWE,
        fallbackClientSecret = BackendConfigKey.UPS_CLIENT_SECRET_SWE,
    ),
    UPS_USA(
        accountNumber = ShippingSecretConfigKey.UPS_ACCOUNT_NUMBER_USA,
        clientId = ShippingSecretConfigKey.UPS_CLIENT_ID_USA,
        clientSecret = ShippingSecretConfigKey.UPS_CLIENT_SECRET_USA,
        fallbackAccountNumber = BackendConfigKey.UPS_ACCOUNT_NUMBER_USA,
        fallbackClientId = BackendConfigKey.UPS_CLIENT_ID_USA,
        fallbackClientSecret = BackendConfigKey.UPS_CLIENT_SECRET_USA,
    ),
    UPS_DAP_MASTER(
        accountNumber = ShippingSecretConfigKey.UPS_DAP_MASTER_ACCOUNT_NUMBER,
        clientId = ShippingSecretConfigKey.UPS_DAP_MASTER_CLIENT_ID,
        clientSecret = ShippingSecretConfigKey.UPS_DAP_MASTER_CLIENT_SECRET,
        fallbackAccountNumber = BackendConfigKey.UPS_DAP_MASTER_ACCOUNT_NUMBER,
        fallbackClientId = BackendConfigKey.UPS_DAP_MASTER_CLIENT_ID,
        fallbackClientSecret = BackendConfigKey.UPS_DAP_MASTER_CLIENT_SECRET,
    ),
    ;

    companion object {
        fun getServiceAccountForCountry(
            country: Country,
            useUpsDapMasterAccount: Boolean = false,
        ): UpsServiceAccount {
            return when (country) {
                Country.AUT -> UPS_AUT
                Country.BEL -> UPS_BEL
                Country.CAN -> UPS_CAN
                Country.DEU -> UPS_DEU
                Country.DNK -> UPS_DNK
                Country.ESP -> UPS_ESP
                Country.FIN -> UPS_FIN
                Country.FRA -> UPS_FRA
                Country.GBR -> UPS_GBR
                Country.IRL -> UPS_IRL
                Country.ITA -> UPS_ITA
                Country.NLD -> UPS_NLD
                Country.NOR -> UPS_NOR
                Country.PRT -> UPS_PRT
                Country.SWE -> UPS_SWE
                Country.USA -> if (useUpsDapMasterAccount) UPS_DAP_MASTER else UPS_USA
                else -> throw IllegalArgumentException(
                    "UPS service account not found for country: ${country.iso3166alpha3.name}",
                )
            }
        }
    }
}
