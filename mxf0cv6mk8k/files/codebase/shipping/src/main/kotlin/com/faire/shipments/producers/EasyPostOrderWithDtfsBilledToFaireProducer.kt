package com.faire.shipments.producers

import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.easypost.EasyPostUserType.PARENT_USER
import com.faire.shipments.producers.DtfsBilledToFaireCarrierAccountsProducer.DtfsBilledToFaireCarrierAccount
import com.faire.shipments.service.ShippingRateService
import com.faire.shipments.shipping_rates.data.ShippingRateResultData
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class EasyPostOrderWithDtfsBilledToFaireProducer @Inject constructor(
    private val shippingRateService: ShippingRateService,
) : Producer {
    @Produces
    fun produces(
        input: CarrierRatesGraph.Input,
        @Batched(batchSize = 1) carrierAccounts: List<DtfsBilledToFaireCarrierAccount>,
    ): List<ShippingRateResultData> {
        return carrierAccounts.map { carrierAccount ->
            shippingRateService.getShippingRates(
                validatedAddresses = input.validatedAddresses,
                customsItemData = input.customsItemData,
                parcels = input.parcels,
                brandCurrency = input.brandCurrency,
                invoiceNumber = input.invoiceNumber,
                isReturn = false,
                shippingPreferences = input.shippingPreferences,
                containsAlcohol = input.containsAlcohol,
                brandToken = input.brandToken,
                dtfsBillingAccount = carrierAccount.dtfsBillingAccount,
                carriers = listOf(carrierAccount.carrierAccount),
                orderContext = input.orderContext,
                userType = PARENT_USER,
            )
        }
    }
}
