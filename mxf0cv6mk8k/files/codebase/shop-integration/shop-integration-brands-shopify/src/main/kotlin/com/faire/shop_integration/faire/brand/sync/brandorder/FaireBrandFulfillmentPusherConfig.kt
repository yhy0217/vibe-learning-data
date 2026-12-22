package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.syncjobs.configs.SyncConfig

internal object FaireBrandFulfillmentPusherConfig : SyncConfig {
    override val uniqueIdentifierName = "FaireBrandFulfillmentPusher"
    const val LOOKBACK_DAYS: Long = 60
}
