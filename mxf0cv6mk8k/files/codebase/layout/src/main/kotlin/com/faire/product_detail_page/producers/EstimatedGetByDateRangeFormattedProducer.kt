package com.faire.product_detail_page.producers

import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.qualifiers.HidePreorderableProduct
import com.faire.proto.data.Brand
import com.faire.proto.data.Product
import com.faire.proto.data.ProductLeadTimeConfig
import com.faire.proto.data.Retailer
import com.faire.shipments.data.ShippingCostAddressData
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class EstimatedGetByDateRangeFormattedProducer @Inject constructor(
    private val productDeliveryWindowResolver: ProductDeliveryWindowResolver,
) : Producer {
    @Produces
    fun produces(
        brand: Brand,
        retailer: Retailer?,
        productLeadTimeConfig: ProductLeadTimeConfig?,
        product: Product,
        retailerShipToAddress: RetailerShipToAddress,
        @HidePreorderableProduct shouldHidePreorderableProduct: Boolean,
    ): String? {
        return productDeliveryWindowResolver.resolve(
            product = product,
            hidesPreorders = shouldHidePreorderableProduct,
            leadTime = ProductLeadTimeBoundsResolver.resolveEffectiveLeadTime(
                brand = brand,
                productLeadTimeConfig = productLeadTimeConfig,
            ),
            shipsFrom = brand.shipsFromAddress?.let { ShippingCostAddressData.fromAddress(it) },
            shipsTo = retailerShipToAddress.value,
            retailerToken = retailer?.token?.toToken<RETAILER>(),
        )
    }
}
