package com.faire.catalogs.products.actions.fulfillment

import com.faire.catalogs.products.fulfillment.endpoint.AdminGetProductOptionFulfillmentStrategiesAction
import com.faire.catalogs.products.fulfillment.endpoint.AdminGetProductOptionFulfillmentStrategiesByTokensAction
import com.faire.catalogs.products.fulfillment.endpoint.GetProductFulfillmentPreferencesAction
import com.faire.catalogs.products.fulfillment.endpoint.GetProductOptionFulfillmentPreferencesAction
import com.faire.catalogs.products.fulfillment.endpoint.GetProductOptionFulfillmentPreferencesRpcAction
import com.faire.catalogs.products.fulfillment.endpoint.GetProductOptionFulfillmentStrategiesAction
import com.faire.catalogs.products.fulfillment.endpoint.InternalMoveProductOptionsToMultiLocationInventoryAction
import com.faire.catalogs.products.fulfillment.endpoint.UpdateProductFulfillmentPreferencesAction
import com.faire.catalogs.products.fulfillment.endpoint.UpdateProductOptionFulfillmentPreferencesAction
import com.faire.catalogs.products.fulfillment.endpoint.UpdateProductOptionFulfillmentPreferencesRpcAction
import com.faire.catalogs.products.fulfillment.endpoint.UpdateProductOptionFulfillmentStrategiesAction
import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal object FulfillmentActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<AdminGetProductOptionFulfillmentStrategiesAction>())
        install(WebActionModule.create<AdminGetProductOptionFulfillmentStrategiesByTokensAction>())
        install(WebActionModule.create<GetProductFulfillmentPreferencesAction>())
        install(WebActionModule.create<GetProductOptionFulfillmentPreferencesAction>())
        install(WebActionModule.create<GetProductOptionFulfillmentPreferencesRpcAction>())
        install(WebActionModule.create<GetProductOptionFulfillmentStrategiesAction>())
        install(WebActionModule.create<InternalMoveProductOptionsToMultiLocationInventoryAction>())
        install(WebActionModule.create<UpdateProductFulfillmentPreferencesAction>())
        install(WebActionModule.create<UpdateProductOptionFulfillmentPreferencesAction>())
        install(WebActionModule.create<UpdateProductOptionFulfillmentPreferencesRpcAction>())
        install(WebActionModule.create<UpdateProductOptionFulfillmentStrategiesAction>())
    }
}
