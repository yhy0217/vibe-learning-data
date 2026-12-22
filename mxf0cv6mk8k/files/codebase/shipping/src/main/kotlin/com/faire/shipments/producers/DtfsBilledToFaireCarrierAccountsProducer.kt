package com.faire.shipments.producers

import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.shipping.ShipWithFaireCarrierAccount
import com.faire.settings.DtfBillingAccount
import com.faire.settings.Settings
import com.faire.settings.ShippingShipmentSetting.DTF_BILLING_ACCOUNTS_BY_DESTINATION
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ship_with_faire.ShipWithFaireService
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class DtfsBilledToFaireCarrierAccountsProducer @Inject constructor(
    private val shipWithFaireService: ShipWithFaireService,
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(input: CarrierRatesGraph.Input): List<DtfsBilledToFaireCarrierAccount> {
        if (!input.dutiesTaxesAndFeesBilledToFaire) return listOf()

        val fromCountry = input.validatedAddresses.fromAddress.countryCode
        val toCountry = input.validatedAddresses.toAddress.countryCode

        val carrierAccountsByCarrier = shipWithFaireService.getApplicableCarrierAccounts(
            apiVendor = ShippingApiVendor.EASYPOST,
            fromAddressToken = input.validatedAddresses.fromAddress.address.token?.toToken<TokenType.ADDRESS>(),
            fromCountry = fromCountry,
            toCountry = toCountry,
            parcels = input.parcels,
        ).groupBy { ShipmentCarrier.fromEasyPostString(it.carrier) }

        val accountIds = settings.get(input.validatedAddresses.toAddress.country, DTF_BILLING_ACCOUNTS_BY_DESTINATION)
        return DtfBillingAccount.fromIds(accountIds)
            .mapNotNull { dtfsBillingAccount ->
                val carrier = dtfsBillingAccount.carrier
                val carrierAccounts = carrierAccountsByCarrier[carrier] ?: return@mapNotNull null
                val carrierAccount = requireNotNull(carrierAccounts.singleOrNull()) {
                    "Multiple accounts for carrier $carrier found for corridor $fromCountry->$toCountry"
                }
                DtfsBilledToFaireCarrierAccount(
                    carrierAccount = carrierAccount,
                    dtfsBillingAccount = dtfsBillingAccount,
                )
            }
    }

    class DtfsBilledToFaireCarrierAccount(
        val carrierAccount: ShipWithFaireCarrierAccount,
        val dtfsBillingAccount: DtfBillingAccount,
    )
}
