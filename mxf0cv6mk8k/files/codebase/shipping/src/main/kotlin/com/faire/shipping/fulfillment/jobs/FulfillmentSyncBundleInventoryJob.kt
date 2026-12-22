package com.faire.shipping.fulfillment.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.MqJob

/**
 * Computes and writes bundle inventory for a single brand. Bundle availability is derived from each bundle's
 * components, since the vendor reports bundle stock as 0 (and the main inventory sync skips bundles).
 */
data class FulfillmentSyncBundleInventoryJob(
    val brandToken: Token<BRAND>,
) : MqJob
