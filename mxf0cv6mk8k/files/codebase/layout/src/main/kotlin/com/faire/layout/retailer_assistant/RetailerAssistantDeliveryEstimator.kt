package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.toDayMonthYearPeriod
import com.faire.common.toToken
import com.faire.product_detail_page.producers.ProductDeliveryWindowResolver
import com.faire.product_detail_page.producers.ProductLeadTimeBoundsResolver.EffectiveLeadTime
import com.faire.proto.data.DayMonthYearPeriod
import com.faire.proto.data.Int64Range
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.ProductOrderabilityCounts
import com.faire.proto.data.RetailerAssistantBrand
import com.faire.proto.data.RetailerAssistantProduct
import com.faire.proto.layout.LayoutBrand
import com.faire.shipments.ShippingTimeRangeEstimator
import com.faire.shipments.data.ShippingCostAddressData
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RetailerAssistantDeliveryEstimator @Inject constructor(
    private val shippingTimeRangeEstimator: ShippingTimeRangeEstimator,
    private val productDeliveryWindowResolver: ProductDeliveryWindowResolver,
) {
    fun estimateBrand(
        brand: LayoutBrand,
        context: RetailerAssistantDeliveryContext,
    ): RetailerAssistantBrand.DeliveryEstimate {
        val shipsFrom = shipsFrom(brand, context)
        val shippingTime = shippingTimeRangeEstimator.getShippingTimeRangeEstimate(
            address1 = shipsFrom,
            address2 = context.shipsTo,
            retailerToken = context.retailerToken,
        )
        return RetailerAssistantBrand.DeliveryEstimate(
            estimatedGetByDateRange = deliveryWindow(
                leadTime = EffectiveLeadTime(
                    lowerBoundLeadTimeDays = brand.lowerBoundLeadTimeDays,
                    upperBoundLeadTimeDays = brand.upperBoundLeadTimeDays,
                    leadTimeDays = brand.leadTimeDays,
                ),
                shipsFrom = shipsFrom,
                shipsTo = context.shipsTo,
                retailerToken = context.retailerToken,
            ),
            shippingTimeDaysRange = Int64Range(
                lowerBound = shippingTime.lowerBoundDays.toLong(),
                upperBound = shippingTime.upperBoundDays.toLong(),
            ),
        )
    }

    fun estimateProduct(
        product: LayoutProduct,
        orderabilityCounts: ProductOrderabilityCounts?,
        brand: LayoutBrand,
        leadTime: EffectiveLeadTime,
        hidesPreorders: Boolean,
        context: RetailerAssistantDeliveryContext,
    ): RetailerAssistantProduct.DeliveryEstimate {
        if (productDeliveryWindowResolver.activePreorderShipWindow(product, orderabilityCounts, hidesPreorders) != null) {
            return RetailerAssistantProduct.DeliveryEstimate()
        }
        return RetailerAssistantProduct.DeliveryEstimate(
            estimatedGetByDateRange = deliveryWindow(
                leadTime = leadTime,
                shipsFrom = shipsFrom(brand, context),
                shipsTo = context.shipsTo,
                retailerToken = context.retailerToken,
            ),
        )
    }

    fun preorderShipWindow(
        product: LayoutProduct,
        orderabilityCounts: ProductOrderabilityCounts?,
        hidesPreorders: Boolean,
    ): DayMonthYearPeriod? {
        return productDeliveryWindowResolver
            .activePreorderShipWindow(product, orderabilityCounts, hidesPreorders)
            ?.let { window -> (window.start.toLocalDate()..window.end.toLocalDate()).toDayMonthYearPeriod() }
    }

    private fun shipsFrom(brand: LayoutBrand, context: RetailerAssistantDeliveryContext): ShippingCostAddressData? {
        return brand.shipsFromAddressToken?.let { context.shipsFromByAddressToken[it.toToken()] }
    }

    private fun deliveryWindow(
        leadTime: EffectiveLeadTime,
        shipsFrom: ShippingCostAddressData?,
        shipsTo: ShippingCostAddressData?,
        retailerToken: Token<RETAILER>?,
    ): DayMonthYearPeriod? {
        return shippingTimeRangeEstimator.getDeliveryWindowInDateTime(
            lowerBoundLeadTimeDays = leadTime.lowerBoundLeadTimeDays,
            upperBoundLeadTimeDays = leadTime.upperBoundLeadTimeDays,
            leadTimeDays = leadTime.leadTimeDays,
            shipsFrom = shipsFrom,
            shipsTo = shipsTo,
            retailerToken = retailerToken,
        )?.let { window -> (window.startDate.toLocalDate()..window.endDate.toLocalDate()).toDayMonthYearPeriod() }
    }
}
