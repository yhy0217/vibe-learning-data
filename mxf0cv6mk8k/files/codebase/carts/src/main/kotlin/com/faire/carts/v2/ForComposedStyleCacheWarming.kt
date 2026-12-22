package com.faire.carts.v2

import jakarta.inject.Qualifier

/**
 * Executor for warming the composed style cache off the back of legacy cache misses. Kept off the request
 * threads: warming exists so an opted-in session does not pay for a cold cache, so it must not add latency
 * to the sessions that are still on the legacy path.
 */
@Qualifier
@Retention(AnnotationRetention.RUNTIME)
internal annotation class ForComposedStyleCacheWarming
