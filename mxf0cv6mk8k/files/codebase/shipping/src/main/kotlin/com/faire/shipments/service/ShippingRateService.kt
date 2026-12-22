package com.faire.shipments.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.easypost.EasyPostUserType
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.ShipWithFaireCarrierAccount
import com.faire.settings.DtfBillingAccount
import com.faire.shipments.addresses.data.ValidatedAddresses
import com.faire.shipments.purchase.OrderShippingContext
import com.faire.shipments.purchase.ShippingPreferences
import com.faire.shipments.shipping_rates.data.BuyShippingRateData
import com.faire.shipments.shipping_rates.data.CustomsItemData
import com.faire.shipments.shipping_rates.data.ShippingRateOrder
import com.faire.shipments.shipping_rates.data.ShippingRateResultData
import org.joda.money.CurrencyUnit

/**
 * Shipping rate service should not be made aware of BrandOrder. A BrandOrder should be represented
 * as a Parcel and CustomsItem so that it can be vendor-independent.
 */
internal interface ShippingRateService {

    fun getShippingRates(
        validatedAddresses: ValidatedAddresses,
        customsItemData: List<CustomsItemData>,
        parcels: List<Parcel>,
        brandCurrency: CurrencyUnit,
        invoiceNumber: String?,
        isReturn: Boolean = false,
        shippingPreferences: ShippingPreferences,
        containsAlcohol: Boolean = false,
        brandToken: Token<BRAND>,
        carriers: List<ShipWithFaireCarrierAccount>? = null,
        dtfsBillingAccount: DtfBillingAccount? = null,
        orderContext: OrderShippingContext,
        userType: EasyPostUserType,
    ): ShippingRateResultData

    fun buyShippingRate(
        buyShippingRateData: BuyShippingRateData,
        brandToken: Token<BRAND>,
    ): ShippingRateOrder
}
