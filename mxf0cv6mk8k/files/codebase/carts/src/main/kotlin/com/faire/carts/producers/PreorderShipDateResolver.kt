package com.faire.carts.producers

import com.faire.core.time.Clock
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class PreorderShipDateResolver @Inject constructor(
    private val clock: Clock,
) {
    fun displayDate(shipStart: DateTime): DateTime = maxOf(shipStart, clock.currentDateTime())
}
