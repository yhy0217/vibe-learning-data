package com.faire.shop_integration.link.brand.sync.shopify.brandorder

import com.faire.persistence.LoggedEntity
import com.faire.shop_integration.BrandShopifySettings.OrderCommissionType
import com.faire.shop_integration.BrandShopifySettings.OrderNameType
import com.faire.shop_integration.BrandShopifySettings.OrderPaymentType
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EnumType
import javax.persistence.Enumerated

// TODO(ziqi.zhang): Migrate these fields to brand_link_shopify_settings table
@LoggedEntity
@Embeddable
internal class DbShopifyOrderConversionSettings {
    @Enumerated(EnumType.STRING)
    @Column(name = "shopify_order_payment_status")
    var shopify_order_payment_status: OrderPaymentType = OrderPaymentType.PAID

    // Payout fee's display also follow this location
    @Enumerated(EnumType.STRING)
    @Column(name = "shopify_order_commission_location")
    var shopify_order_commission_location: OrderCommissionType = OrderCommissionType.AS_NOTE

    @Enumerated(EnumType.STRING)
    @Column(name = "shopify_order_name")
    var shopify_order_name: OrderNameType = OrderNameType.FAIRE_BRAND_ORDER_TOKEN
}
