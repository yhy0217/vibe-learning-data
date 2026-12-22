package com.faire.shipping.estimates

import com.faire.proto.data.Address
import com.faire.proto.data.FaireMoney
import com.faire.proto.easypost.EasyPostAddress
import com.faire.proto.easypost.EasyPostMode
import com.faire.proto.easypost.EasyPostOrder
import com.faire.proto.easypost.EasyPostParcel
import com.faire.proto.easypost.EasyPostRate
import com.faire.proto.easypost.EasyPostShipment
import com.faire.vendor.easypost.FakeEasyPostFail
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import com.faire.vendor.easypost.FakeEasyPostServiceApi.Companion.EasyPostEndpoints
import com.faire.vendor.easypost.FakeEasyPostSuccess
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.math.BigDecimal
import java.util.UUID

@Singleton
class EasyPostRatesFixtures @Inject internal constructor(
    private val easyPostServiceApi: FakeEasyPostServiceApi,
    private val gson: Gson,
) {
    fun mockSingleEasyPostResponse(
        retailer: EstimateRetailer,
        brand: EstimateBrand,
        rates: List<EasyPostRate>,
        parcel: EasyPostParcel? = defaultEasyPostParcel(),
        numberOfShipments: Int = 1,
    ) {
        val easyPostOrder = EasyPostOrder(
            fromAddress = brand.originAddress!!.toEasyPostAddress(),
            toAddress = retailer.address.toEasyPostAddress(),
            shipments = (1..numberOfShipments).map { EasyPostShipment(parcel = parcel, rates = rates) },
        )

        easyPostServiceApi.enqueueResponse(
            endpoint = EasyPostEndpoints.CREATE_ORDER,
            response = FakeEasyPostSuccess(status = 200, body = gson.toJson(easyPostOrder), gson = gson),
        )
    }

    fun createEasyPostRate(
        carrier: String,
        service: String,
        rate: FaireMoney,
        listRate: FaireMoney? = null,
        retailRate: FaireMoney? = null,
        deliveryDays: Int? = null,
    ): EasyPostRate {
        return EasyPostRate(
            id = UUID.randomUUID().toString(),
            mode = EasyPostMode.test,
            service = service,
            carrier = carrier,
            carrier_account_id = "ca_${carrier}_$service",
            shipment_id = "shp_${carrier}_$service",
            rate = rate.toEasyPostAmount(),
            list_rate = (listRate ?: rate).toEasyPostAmount(),
            retail_rate = (retailRate ?: rate).toEasyPostAmount(),
            currency = rate.currency,
            list_currency = (listRate ?: rate).currency,
            retail_currency = (retailRate ?: rate).currency,
            delivery_days = deliveryDays,
        )
    }

    fun enqueueEasyPostFailure(status: Int = 400, body: String? = null) {
        easyPostServiceApi.enqueueResponse(
            endpoint = EasyPostEndpoints.CREATE_ORDER,
            response = FakeEasyPostFail(status = status, body = body),
        )
    }

    private fun defaultEasyPostParcel(): EasyPostParcel {
        return EasyPostParcel(length = 10f, width = 10f, height = 10f, weight = 100f)
    }
}

private fun FaireMoney.toEasyPostAmount(): String = BigDecimal.valueOf(amountCents!!, 2).toPlainString()

private fun Address.toEasyPostAddress(): EasyPostAddress {
    return EasyPostAddress(
        country = country,
        city = city,
        state = state,
        zip = postalCode,
        street1 = address1,
        street2 = address2,
    )
}
