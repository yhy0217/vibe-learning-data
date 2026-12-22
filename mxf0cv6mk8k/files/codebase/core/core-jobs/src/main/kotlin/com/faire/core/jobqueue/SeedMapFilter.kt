package com.faire.core.jobqueue

import com.google.inject.Key

interface SeedMapFilter {
    fun filter(seedMap: Map<Key<*>, Any>): Map<Key<*>, Any>
}
