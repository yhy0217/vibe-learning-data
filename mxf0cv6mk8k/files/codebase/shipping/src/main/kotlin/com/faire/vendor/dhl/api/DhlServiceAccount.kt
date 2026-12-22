package com.faire.vendor.dhl.api

import com.faire.address.Country
import com.faire.core.env.BackendConfigKey
import com.faire.shipments.ShippingSecretConfigKey

internal enum class DhlServiceAccount(
    val username: ShippingSecretConfigKey,
    val password: ShippingSecretConfigKey,
    val accountNumber: ShippingSecretConfigKey,
    val fallbackUsername: BackendConfigKey,
    val fallbackPassword: BackendConfigKey,
    val fallbackAccountNumber: BackendConfigKey? = null,
) {
    DHL_AUT(
        username = ShippingSecretConfigKey.DHL_USERNAME,
        password = ShippingSecretConfigKey.DHL_PASSWORD,
        accountNumber = ShippingSecretConfigKey.DHL_ACCOUNT_NUMBER_AUT,
        fallbackUsername = BackendConfigKey.DHL_USERNAME,
        fallbackPassword = BackendConfigKey.DHL_PASSWORD,
        fallbackAccountNumber = BackendConfigKey.DHL_ACCOUNT_NUMBER_AUT,
    ),
    DHL_BEL(
        username = ShippingSecretConfigKey.DHL_USERNAME,
        password = ShippingSecretConfigKey.DHL_PASSWORD,
        accountNumber = ShippingSecretConfigKey.DHL_ACCOUNT_NUMBER_BEL,
        fallbackUsername = BackendConfigKey.DHL_USERNAME,
        fallbackPassword = BackendConfigKey.DHL_PASSWORD,
        fallbackAccountNumber = BackendConfigKey.DHL_ACCOUNT_NUMBER_BEL,
    ),
    DHL_DEU(
        username = ShippingSecretConfigKey.DHL_USERNAME,
        password = ShippingSecretConfigKey.DHL_PASSWORD,
        accountNumber = ShippingSecretConfigKey.DHL_ACCOUNT_NUMBER_DEU,
        fallbackUsername = BackendConfigKey.DHL_USERNAME,
        fallbackPassword = BackendConfigKey.DHL_PASSWORD,
        fallbackAccountNumber = BackendConfigKey.DHL_ACCOUNT_NUMBER_DEU,
    ),
    DHL_DNK(
        username = ShippingSecretConfigKey.DHL_USERNAME,
        password = ShippingSecretConfigKey.DHL_PASSWORD,
        accountNumber = ShippingSecretConfigKey.DHL_ACCOUNT_NUMBER_DNK,
        fallbackUsername = BackendConfigKey.DHL_USERNAME,
        fallbackPassword = BackendConfigKey.DHL_PASSWORD,
        fallbackAccountNumber = BackendConfigKey.DHL_ACCOUNT_NUMBER_DNK,
    ),
    DHL_ESP(
        username = ShippingSecretConfigKey.DHL_USERNAME,
        password = ShippingSecretConfigKey.DHL_PASSWORD,
        accountNumber = ShippingSecretConfigKey.DHL_ACCOUNT_NUMBER_ESP,
        fallbackUsername = BackendConfigKey.DHL_USERNAME,
        fallbackPassword = BackendConfigKey.DHL_PASSWORD,
        fallbackAccountNumber = BackendConfigKey.DHL_ACCOUNT_NUMBER_ESP,
    ),
    DHL_FIN(
        username = ShippingSecretConfigKey.DHL_USERNAME,
        password = ShippingSecretConfigKey.DHL_PASSWORD,
        accountNumber = ShippingSecretConfigKey.DHL_ACCOUNT_NUMBER_FIN,
        fallbackUsername = BackendConfigKey.DHL_USERNAME,
        fallbackPassword = BackendConfigKey.DHL_PASSWORD,
        fallbackAccountNumber = BackendConfigKey.DHL_ACCOUNT_NUMBER_FIN,
    ),
    DHL_FRA(
        username = ShippingSecretConfigKey.DHL_USERNAME,
        password = ShippingSecretConfigKey.DHL_PASSWORD,
        accountNumber = ShippingSecretConfigKey.DHL_ACCOUNT_NUMBER_FRA,
        fallbackUsername = BackendConfigKey.DHL_USERNAME,
        fallbackPassword = BackendConfigKey.DHL_PASSWORD,
        fallbackAccountNumber = BackendConfigKey.DHL_ACCOUNT_NUMBER_FRA,
    ),
    DHL_GBR(
        username = ShippingSecretConfigKey.DHL_USERNAME,
        password = ShippingSecretConfigKey.DHL_PASSWORD,
        accountNumber = ShippingSecretConfigKey.DHL_ACCOUNT_NUMBER_GBR,
        fallbackUsername = BackendConfigKey.DHL_USERNAME,
        fallbackPassword = BackendConfigKey.DHL_PASSWORD,
    ),
    DHL_IRL(
        username = ShippingSecretConfigKey.DHL_USERNAME,
        password = ShippingSecretConfigKey.DHL_PASSWORD,
        accountNumber = ShippingSecretConfigKey.DHL_ACCOUNT_NUMBER_IRL,
        fallbackUsername = BackendConfigKey.DHL_USERNAME,
        fallbackPassword = BackendConfigKey.DHL_PASSWORD,
        fallbackAccountNumber = BackendConfigKey.DHL_ACCOUNT_NUMBER_IRL,
    ),
    DHL_ITA(
        username = ShippingSecretConfigKey.DHL_USERNAME,
        password = ShippingSecretConfigKey.DHL_PASSWORD,
        accountNumber = ShippingSecretConfigKey.DHL_ACCOUNT_NUMBER_ITA,
        fallbackUsername = BackendConfigKey.DHL_USERNAME,
        fallbackPassword = BackendConfigKey.DHL_PASSWORD,
        fallbackAccountNumber = BackendConfigKey.DHL_ACCOUNT_NUMBER_ITA,
    ),
    DHL_NLD(
        username = ShippingSecretConfigKey.DHL_USERNAME,
        password = ShippingSecretConfigKey.DHL_PASSWORD,
        accountNumber = ShippingSecretConfigKey.DHL_ACCOUNT_NUMBER_NLD,
        fallbackUsername = BackendConfigKey.DHL_USERNAME,
        fallbackPassword = BackendConfigKey.DHL_PASSWORD,
        fallbackAccountNumber = BackendConfigKey.DHL_ACCOUNT_NUMBER_NLD,
    ),
    DHL_NOR(
        username = ShippingSecretConfigKey.DHL_USERNAME,
        password = ShippingSecretConfigKey.DHL_PASSWORD,
        accountNumber = ShippingSecretConfigKey.DHL_ACCOUNT_NUMBER_NOR,
        fallbackUsername = BackendConfigKey.DHL_USERNAME,
        fallbackPassword = BackendConfigKey.DHL_PASSWORD,
        fallbackAccountNumber = BackendConfigKey.DHL_ACCOUNT_NUMBER_NOR,
    ),
    DHL_PRT(
        username = ShippingSecretConfigKey.DHL_USERNAME,
        password = ShippingSecretConfigKey.DHL_PASSWORD,
        accountNumber = ShippingSecretConfigKey.DHL_ACCOUNT_NUMBER_PRT,
        fallbackUsername = BackendConfigKey.DHL_USERNAME,
        fallbackPassword = BackendConfigKey.DHL_PASSWORD,
        fallbackAccountNumber = BackendConfigKey.DHL_ACCOUNT_NUMBER_PRT,
    ),
    DHL_SWE(
        username = ShippingSecretConfigKey.DHL_USERNAME,
        password = ShippingSecretConfigKey.DHL_PASSWORD,
        accountNumber = ShippingSecretConfigKey.DHL_ACCOUNT_NUMBER_SWE,
        fallbackUsername = BackendConfigKey.DHL_USERNAME,
        fallbackPassword = BackendConfigKey.DHL_PASSWORD,
        fallbackAccountNumber = BackendConfigKey.DHL_ACCOUNT_NUMBER_SWE,
    ),
    ;

    companion object {
        fun getServiceAccountForCountry(pickupCountry: Country): DhlServiceAccount {
            return when (pickupCountry) {
                Country.AUT -> DHL_AUT
                Country.BEL -> DHL_BEL
                Country.DEU -> DHL_DEU
                Country.DNK -> DHL_DNK
                Country.ESP -> DHL_ESP
                Country.FIN -> DHL_FIN
                Country.FRA -> DHL_FRA
                Country.GBR -> DHL_GBR
                Country.IRL -> DHL_IRL
                Country.ITA -> DHL_ITA
                Country.NLD -> DHL_NLD
                Country.NOR -> DHL_NOR
                Country.PRT -> DHL_PRT
                Country.SWE -> DHL_SWE
                else -> throw IllegalArgumentException(
                    "DHL service account not found for country: ${pickupCountry.iso3166alpha3.name}",
                )
            }
        }
    }
}
