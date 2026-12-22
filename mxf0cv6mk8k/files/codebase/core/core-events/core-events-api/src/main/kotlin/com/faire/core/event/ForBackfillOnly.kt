package com.faire.core.event

import jakarta.inject.Qualifier

/**
 * Annotation for bindings that must only be used by backfill classes.
 */
@Qualifier
annotation class ForBackfillOnly
