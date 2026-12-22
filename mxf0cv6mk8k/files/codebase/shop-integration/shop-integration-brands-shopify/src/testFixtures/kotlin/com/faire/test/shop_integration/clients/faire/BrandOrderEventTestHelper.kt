package com.faire.test.shop_integration.clients.faire

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.toToken
import com.faire.orders.events.BrandOrderEvent
import com.faire.orders.events.OrderItemEvent
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.OrderItem
import com.faire.retailers.internal_service.InternalBrandOrder
import org.joda.time.DateTime

internal object BrandOrderEventTestHelper {
    fun createOrderEventForBrand(
        brandOrder: InternalBrandOrder,
        brandToken: Token<BRAND>,
        splitBrandOrderToken: Token<BRAND_ORDER>? = null,
    ): BrandOrderEvent {
        return BrandOrderEvent(
            token = brandOrder.token!!.toToken(),
            retailerToken = "ro_test".toToken(),
            splitBrandOrderToken = splitBrandOrderToken,
            brandToken = brandToken,
            state = brandOrder.state!!,
            items = brandOrder.items.map { bo ->
                OrderItemEvent(
                    token = bo.token!!.toToken(),
                    type = OrderItem.Type.PRODUCT,
                    retailerToken = "ro_test".toToken(),
                    productToken = bo.productToken!!.toToken(),
                    productOptionToken = bo.productOptionToken!!.toToken(),
                    brandToken = brandToken,
                    quantity = bo.quantity!!,
                    version = bo.version ?: 1,
                    state = bo.state!!,
                    createdAt = DateTime(bo.createdAt),
                    updatedAt = DateTime(bo.updatedAt),
                    // hard coded since these fields aren't plumbed through
                    brandPriceMinor = 10_00L,
                    brandCurrency = "USD",
                    brandOrderToken = Token.generate(),
                    productCollectionToken = null,
                )
            },
            isPurchaseOrder = false,
            isSampleOrder = false,
            isElevateOrder = false,
            version = brandOrder.version ?: 1,
            createdAt = DateTime(brandOrder.createdAt),
            updatedAt = DateTime(brandOrder.updatedAt),
            brandContactedAt = DateTime(brandOrder.brandContactedAt),
            // hard coded since these fields aren't plumbed through,
            shippedAt = null,
            isInvoiceOrder = false,
            shippingAddressCountry = Country.from(brandOrder.shippingAddress?.country) ?: Country.USA,
            shipFromCountry = null,
            brandDiscounts = listOf(),
            deliveredAt = null,
            canceledAt = null,
            fulfilledBy = BrandOrder.FulfilledBy.BRAND,
        )
    }
}
