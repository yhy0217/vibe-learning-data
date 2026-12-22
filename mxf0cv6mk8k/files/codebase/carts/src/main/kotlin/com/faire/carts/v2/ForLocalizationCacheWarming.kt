package com.faire.carts.v2

import jakarta.inject.Qualifier

/**
 * Executor for warming the shared translation map cache off the back of presence-check misses. Kept off the
 * request threads: warming exists so that a later read finds the entry already present, so it must not add
 * latency to the request that discovered the miss.
 */
@Qualifier
@Retention(AnnotationRetention.RUNTIME)
internal annotation class ForLocalizationCacheWarming
