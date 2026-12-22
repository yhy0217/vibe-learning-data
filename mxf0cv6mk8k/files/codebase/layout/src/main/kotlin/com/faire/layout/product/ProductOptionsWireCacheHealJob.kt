package com.faire.layout.product

import com.faire.core.jobqueue.MqJob

/**
 * Heals stale [com.faire.layout.persistence.DbProduct] wire-cache entries (including empty options noticed on
 * product tiles and option mismatches detected on `/product-detail-page`).
 */
data class ProductOptionsWireCacheHealJob(
    val productToken: String,
) : MqJob
