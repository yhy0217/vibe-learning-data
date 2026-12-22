package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.syncjobs.configs.SyncConfig
import java.time.Duration

internal object FaireBrandOrderPullerConfig : SyncConfig {
    override val uniqueIdentifierName = "FaireBrandOrderPuller"

    val FAIRE_BRAND_ORDER_PULL_HISTORY: Duration = Duration.ofDays(90)
    val FAIRE_BRAND_ORDER_PULL_BRAND_CONTACTED_AT_HISTORY: Duration = Duration.ofDays(365)
}
