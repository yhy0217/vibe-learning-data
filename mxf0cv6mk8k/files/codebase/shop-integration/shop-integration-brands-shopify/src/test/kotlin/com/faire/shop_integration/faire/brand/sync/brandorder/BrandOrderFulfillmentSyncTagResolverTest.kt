package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.retailers.internal_service.ShopifyFulfillmentSyncSkipReason
import com.faire.shop_integration.faire.brand.FaireBrandOrderExternalState
import com.faire.shop_integration.faire.brand.order_match.DbBrandOrderFulfillmentSyncStatus.FulfillmentSyncStatus
import com.faire.test.Requirement
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)
internal class BrandOrderFulfillmentSyncTagResolverTest {
    @Test
    @Requirement("SCS-16-4", "SCS-15-1")
    fun `shipping cost needed takes precedence over an error without shipments`() {
        val decision = BrandOrderFulfillmentSyncTagResolver.resolve(
            shippingCostSyncEnabled = true,
            state = FaireBrandOrderExternalState.PROCESSING,
            shopifyOrderCanceled = false,
            status = FulfillmentSyncStatus.ERRORED,
            skipReason = ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED,
            hasShipments = false,
        )

        assertThat(decision).isEqualTo(
            BrandOrderFulfillmentSyncTagResolver.Decision(syncFailed = false, shippingCostNeeded = true),
        )
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    @Requirement("SCS-16-4", "SCS-33-1")
    fun `an already shipped skip is not tagged before shipments reach the replica`(enabled: Boolean) {
        val decision = BrandOrderFulfillmentSyncTagResolver.resolve(
            shippingCostSyncEnabled = enabled,
            state = FaireBrandOrderExternalState.IN_TRANSIT,
            shopifyOrderCanceled = false,
            status = FulfillmentSyncStatus.SKIPPED,
            skipReason = ShopifyFulfillmentSyncSkipReason.ORDER_ALREADY_SHIPPED,
            hasShipments = false,
        )

        assertThat(decision).isEqualTo(
            BrandOrderFulfillmentSyncTagResolver.Decision(syncFailed = false, shippingCostNeeded = false),
        )
    }
}
