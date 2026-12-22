package com.faire.core.jobqueue

import com.faire.core.session.WriteModeAdjudicator
import com.faire.writemode.WriteMode
import jakarta.inject.Inject

/**
 * No-op implementation of WriteModeAdjudicator for tests that always return RW mode.
 */
class NoOpWriteModeAdjudicator @Inject constructor() : WriteModeAdjudicator {
    override fun get(): WriteMode = WriteMode.WRITE_MODE_RW
}
