package com.faire.core.event

import com.faire.core.session.WriteModeAdjudicator
import com.faire.writemode.WriteMode
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class ReadOnlyModeTrafficEventsFilter @Inject internal constructor(
    private val writeModeAdjudicator: WriteModeAdjudicator,
) : EventFilter {
    override fun shouldPublish(event: Event): Boolean {
        return writeModeAdjudicator.get() != WriteMode.WRITE_MODE_RO
    }
}
