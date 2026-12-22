package com.faire.shipping.fulfillment.service.shipbob

import com.faire.core.env.Env
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.settings.Settings
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.service.FulfillmentProductVendorMatchWriter
import com.faire.vendor.shipbob.ShipbobServiceApi
import com.google.gson.Gson

internal fun createShipbobFulfillmentVendorClient(
    transactor: Transactor,
    dbFulfillmentProductVendorMatchesFactory: DbFulfillmentProductVendorMatches.Factory,
    clock: Clock,
    shipbobServiceApi: ShipbobServiceApi,
    fulfillmentAuthenticationService: FulfillmentAuthenticationService,
    orderRequestConverter: ShipbobOrderRequestConverter,
    secretConfigVars: SecretConfigVars,
    settings: Settings,
    shipbobCustomsDescriptionAiSummarizer: ShipbobCustomsDescriptionAiSummarizer,
    gson: Gson,
    env: Env,
    shipbobChannelResolver: ShipbobChannelResolver,
): ShipbobFulfillmentVendorClient {
    val shipbobAuthorizationResolver = ShipbobAuthorizationResolver(
        fulfillmentAuthenticationService = fulfillmentAuthenticationService,
        secretConfigVars = secretConfigVars,
    )
    return ShipbobFulfillmentVendorClient(
        fulfillmentProductVendorMatchWriter = FulfillmentProductVendorMatchWriter(
            transactor = transactor,
            dbFulfillmentProductVendorMatchesFactory = dbFulfillmentProductVendorMatchesFactory,
            clock = clock,
        ),
        shipbobAuthorizationResolver = shipbobAuthorizationResolver,
        shipbobProductClient = ShipbobProductClient(
            transactor = transactor,
            shipbobServiceApi = shipbobServiceApi,
            shipbobAuthorizationResolver = shipbobAuthorizationResolver,
            productRequestFactory = ShipbobProductRequestFactory(
                settings = settings,
                shipbobCustomsDescriptionAiSummarizer = shipbobCustomsDescriptionAiSummarizer,
                transactor = transactor,
            ),
            gson = gson,
        ),
        shipbobOrderClient = ShipbobOrderClient(
            shipbobServiceApi = shipbobServiceApi,
            shipbobServiceApiWithLongTimeout = shipbobServiceApi,
            shipbobAuthorizationResolver = shipbobAuthorizationResolver,
            orderRequestConverter = orderRequestConverter,
            settings = settings,
            env = env,
            shipbobChannelResolver = shipbobChannelResolver,
        ),
        shipbobInboundShipmentClient = ShipbobInboundShipmentClient(
            shipbobServiceApi = shipbobServiceApi,
            shipbobAuthorizationResolver = shipbobAuthorizationResolver,
            gson = gson,
        ),
        shipbobVendorInventoryFetcher = ShipbobVendorInventoryFetcher(
            transactor = transactor,
            shipbobServiceApi = shipbobServiceApi,
            shipbobAuthorizationResolver = shipbobAuthorizationResolver,
            gson = gson,
        ),
    )
}
