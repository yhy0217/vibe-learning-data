package com.faire.shipping.fulfillment.service.shipbob

import com.faire.vendor.shipbob.ShipbobServiceApi
import jakarta.inject.Qualifier

/** Qualifier for [ShipbobServiceApi] provided with a longer timeout, for ShipBob calls that can be slow to answer. */
@Qualifier
@Retention(AnnotationRetention.RUNTIME)
internal annotation class WithShipbobLongTimeout
