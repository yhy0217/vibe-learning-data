package com.faire.vendor.fedex.api

import com.faire.address.Country
import com.faire.core.env.BackendConfigKey
import com.faire.shipments.ShippingSecretConfigKey

/**
 * Enum with backend configuration keys for FedEx credentials
 */
enum class FedExServiceAccount(
    val countries: Set<Country>,
    val accountNumber: ShippingSecretConfigKey?,
    val clientId: ShippingSecretConfigKey,
    val clientSecret: ShippingSecretConfigKey,
    val fallbackAccountNumber: BackendConfigKey? = null,
    val fallbackClientId: BackendConfigKey? = null,
    val fallbackClientSecret: BackendConfigKey? = null,
    val type: AccountType,
    val credentialsRequired: Boolean = true,
    val accountNumberPerCountry: Boolean = false,
) {
    FEDEX_CAN(
        countries = setOf(Country.CAN),
        accountNumber = ShippingSecretConfigKey.FEDEX_ACCOUNT_NUMBER_CAN,
        clientId = ShippingSecretConfigKey.FEDEX_CLIENT_ID_CAN,
        clientSecret = ShippingSecretConfigKey.FEDEX_CLIENT_SECRET_CAN,
        fallbackAccountNumber = BackendConfigKey.FEDEX_ACCOUNT_NUMBER_CAN,
        fallbackClientId = BackendConfigKey.FEDEX_CLIENT_ID_CAN,
        fallbackClientSecret = BackendConfigKey.FEDEX_CLIENT_SECRET_CAN,
        type = AccountType.SHIPPING,
    ),
    FEDEX_USA(
        countries = setOf(Country.USA),
        accountNumber = ShippingSecretConfigKey.FEDEX_ACCOUNT_NUMBER_USA,
        clientId = ShippingSecretConfigKey.FEDEX_CLIENT_ID_USA,
        clientSecret = ShippingSecretConfigKey.FEDEX_CLIENT_SECRET_USA,
        fallbackAccountNumber = BackendConfigKey.FEDEX_ACCOUNT_NUMBER_USA,
        fallbackClientId = BackendConfigKey.FEDEX_CLIENT_ID_USA,
        fallbackClientSecret = BackendConfigKey.FEDEX_CLIENT_SECRET_USA,
        type = AccountType.SHIPPING,
    ),
    FEDEX_GLOBAL_TRACK(
        // The credentials were created in the USA account but are global
        countries = setOf(Country.USA),
        accountNumber = ShippingSecretConfigKey.FEDEX_ACCOUNT_NUMBER_USA,
        clientId = ShippingSecretConfigKey.FEDEX_TRACK_API_ID,
        clientSecret = ShippingSecretConfigKey.FEDEX_TRACK_API_SECRET,
        fallbackAccountNumber = BackendConfigKey.FEDEX_ACCOUNT_NUMBER_USA,
        fallbackClientId = null,
        fallbackClientSecret = null,
        type = AccountType.TRACK,
    ),
    FEDEX_GLOBAL_TRACK_2(
        // Secondary credentials for tracking to distribute rate limit
        countries = setOf(Country.USA),
        accountNumber = ShippingSecretConfigKey.FEDEX_ACCOUNT_NUMBER_USA,
        clientId = ShippingSecretConfigKey.FEDEX_TRACK_API_2_ID,
        clientSecret = ShippingSecretConfigKey.FEDEX_TRACK_API_2_SECRET,
        fallbackAccountNumber = BackendConfigKey.FEDEX_ACCOUNT_NUMBER_USA,
        fallbackClientId = null,
        fallbackClientSecret = null,
        type = AccountType.TRACK,
    ),
    FEDEX_EUROPE(
        countries = setOf(
            Country.AUT,
            Country.BEL,
            Country.DEU,
            Country.DNK,
            Country.ESP,
            Country.FIN,
            Country.FRA,
            Country.GBR,
            Country.IRL,
            Country.ITA,
            Country.NLD,
            Country.NOR,
            Country.PRT,
            Country.SWE,
        ),
        accountNumber = null,
        clientId = ShippingSecretConfigKey.FEDEX_CLIENT_ID_EUROPE,
        clientSecret = ShippingSecretConfigKey.FEDEX_CLIENT_SECRET_EUROPE,
        type = AccountType.SHIPPING,
        credentialsRequired = false,
        accountNumberPerCountry = true,
    ),
    ;

    companion object {
        fun getServiceAccountFromCountry(country: Country): FedExServiceAccount {
            return findServiceAccountFromCountry(country)
                ?: throw IllegalArgumentException(
                    "FedEx service account not found for country: ${country.iso3166alpha3.name}",
                )
        }

        fun findServiceAccountFromCountry(country: Country): FedExServiceAccount? {
            return entries.firstOrNull { country in it.countries && it.type == AccountType.SHIPPING }
        }

        enum class AccountType {
            SHIPPING,
            TRACK,
        }
    }
}
