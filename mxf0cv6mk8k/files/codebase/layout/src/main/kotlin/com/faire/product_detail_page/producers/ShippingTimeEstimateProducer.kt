package com.faire.product_detail_page.producers

import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.proto.data.Retailer
import com.faire.settings.types.ShippingTimeEstimate
import com.faire.shipments.ShippingTimeRangeEstimator
import com.faire.shipments.data.ShippingCostAddressData
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * TODO(FD-242027): remove once clients have stopped referencing it
 */
@Singleton
internal class ShippingTimeEstimateProducer @Inject constructor(
    private val shippingTimeRangeEstimator: ShippingTimeRangeEstimator,
) : Producer {
    @Produces
    fun produces(
        brand: Brand,
        retailer: Retailer?,
        retailerShipToAddress: RetailerShipToAddress,
    ): ShippingTimeEstimate {
        val retailerToken = retailer?.token?.toToken<RETAILER>()
        val shipsFromAddress = brand.shipsFromAddress?.let { ShippingCostAddressData.fromAddress(it) }

        return shippingTimeRangeEstimator.getShippingTimeRangeEstimate(
            address1 = shipsFromAddress,
            address2 = retailerShipToAddress.value,
            retailerToken = retailerToken,
        )
    }
}
