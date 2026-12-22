package com.faire.shipments.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.Produces
import com.faire.proto.shipping.Parcel
import com.faire.shipments.addresses.data.ValidatedAddresses
import com.faire.shipments.purchase.OrderShippingContext
import com.faire.shipments.purchase.ShippingPreferences
import com.faire.shipments.qualifiers.CarrierRatesGraphExecutor
import com.faire.shipments.qualifiers.ForGeneralCarriersProducer
import com.faire.shipments.qualifiers.ForUpsDapProducer
import com.faire.shipments.shipping_rates.data.CustomsItemData
import com.faire.shipments.shipping_rates.data.ShippingRateResultData
import org.joda.money.CurrencyUnit

@TagProductArea(ProductArea.SHIPPING)
@ProducerGraph
@CarrierRatesGraphExecutor
@Dependency(CarrierRatesOutputProducer::class)
@Dependency(DtfsBilledToFaireCarrierAccountsProducer::class)
@Dependency(EasyPostOrderWithDtfsBilledToFaireProducer::class)
@Dependency(GeneralEasyPostOrderCreatorProducer::class, ForGeneralCarriersProducer::class)
@Dependency(UpsDapEasyPostOrderCreatorProducer::class, ForUpsDapProducer::class)
interface CarrierRatesGraph : Producer {
    @Produces
    fun produces(
        input: Input,
    ): Output

    class Input(
        val validatedAddresses: ValidatedAddresses,
        val customsItemData: List<CustomsItemData>,
        val parcels: List<Parcel>,
        val brandCurrency: CurrencyUnit,
        val invoiceNumber: String?,
        val shippingPreferences: ShippingPreferences,
        val containsAlcohol: Boolean,
        val brandToken: Token<BRAND>,
        val brandContactEmail: String?,
        val brandContactName: String?,
        val orderContext: OrderShippingContext,
        val dutiesTaxesAndFeesBilledToFaire: Boolean,
        val enableUpsDap: Boolean,
    )

    class Output(
        val shippingRateResultData: ShippingRateResultData,
    )
}
