package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.shop_integration.faire.brand.catalog.sync.ShopifySalesChannelRemovalSkippedMetric.Job
import com.faire.shop_integration.faire.brand.catalog.sync.ShopifySalesChannelRemovalSkippedMetric.Labels
import com.faire.shop_integration.faire.brand.catalog.sync.ShopifySalesChannelRemovalSkippedMetric.SkipReason

internal object ShopifySalesChannelRemovalSkippedRecorder {
    fun recordSkippedRemoval(job: Job, skipReason: SkipReason) {
        ShopifySalesChannelRemovalSkippedMetric.increment(
            Labels.JOB withValue job,
            Labels.SKIP_REASON withValue skipReason,
        )
    }
}
