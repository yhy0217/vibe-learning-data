package com.faire.shipments.shipping_rates.data

import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.easypost.EasyPostUserType

data class BuyShippingRateData(
    val apiVendor: ShippingApiVendor,
    val apiVendorOrderId: String?,
    val apiVendorParcelId: String?,
    val apiVendorRateId: String?,
    val serviceName: String,
    val carrierName: String,
    val shippingAndHandlingCost: FaireMoney?,
    val userType: EasyPostUserType = EasyPostUserType.EASY_POST_USER_TYPE_UNKNOWN,
)
