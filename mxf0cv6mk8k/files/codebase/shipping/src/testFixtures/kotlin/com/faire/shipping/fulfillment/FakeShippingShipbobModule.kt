package com.faire.shipping.fulfillment

import com.faire.core.misk.inject.KAbstractModule
import com.faire.shipping.fulfillment.endpoint.shipbob.ShipbobWebhookApi
import com.faire.shipping.fulfillment.service.FakeFulfillmentShipmentEventsService
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient
import com.faire.shipping.fulfillment.service.FulfillmentVendorOauthClient
import com.faire.shipping.fulfillment.service.shipbob.FakeShippingCoreShipbobModule
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentVendorClient
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentVendorOauthClient
import com.faire.vendor.portkey.FakePortkeyModule
import misk.web.WebActionModule

internal object FakeShippingShipbobModule : KAbstractModule() {
    override fun configure() {
        install(FakeShippingCoreShipbobModule)
        install(FakePortkeyModule)
        install(WebActionModule.create<ShipbobWebhookApi>())
        bind<FulfillmentVendorClient>().to<ShipbobFulfillmentVendorClient>()
        bind<FulfillmentVendorOauthClient>().to<ShipbobFulfillmentVendorOauthClient>()
        bind<FulfillmentShipmentEventsService>().to<FakeFulfillmentShipmentEventsService>()
    }
}
