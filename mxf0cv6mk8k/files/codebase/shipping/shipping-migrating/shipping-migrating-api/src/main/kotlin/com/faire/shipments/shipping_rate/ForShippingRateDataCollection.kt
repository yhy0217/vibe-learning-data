package com.faire.shipments.shipping_rate

import jakarta.inject.Qualifier

/**
 * Used to indicate that something is for nominal shipping rate data collection. We are
 * collecting shipping rates to see if we can create our own shipping rate prediction model.
 * The hope is that we collect enough variety of shipping rate data that we can use to train the
 * model to predict shipping rates for new orders with greater certainty without having to call
 * shipping vendors' APIs.
 */

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class ForShippingRateDataCollection
