@file:TagProductArea(ProductArea.PRODUCT_PAGE)

package com.faire.catalogs.product_option_3d_models.jobs.handlers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import java.time.Duration

internal object ProductOption3dModelGenerationTimeout {
    val POLL_INTERVAL: Duration = Duration.ofSeconds(2)

    fun isTimedOut(startedAtMillis: Long, nowMillis: Long, timeoutMillis: Long): Boolean =
        nowMillis - startedAtMillis >= timeoutMillis
}
