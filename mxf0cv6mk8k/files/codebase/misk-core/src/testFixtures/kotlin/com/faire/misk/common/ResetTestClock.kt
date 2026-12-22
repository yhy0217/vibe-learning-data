package com.faire.misk.common

import com.faire.core.inject.getInstance
import com.faire.core.time.Clock.Companion.FAIRE_EPOCH
import com.faire.core.time.TestClock
import com.google.inject.Injector
import jakarta.inject.Inject
import misk.testing.retrieve
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.extension.BeforeEachCallback
import org.junit.jupiter.api.extension.ExtensionContext
import java.util.TimeZone

class ResetTestClock @Inject constructor() : BeforeEachCallback {
    override fun beforeEach(context: ExtensionContext) {
        val injector = context.retrieve<Injector>("injector")
        val clock = injector.getInstance<TestClock>()
        clock.setNow(FAIRE_EPOCH)
        DateTimeZone.setDefault(DateTimeZone.UTC)
        TimeZone.setDefault(DateTimeZone.UTC.toTimeZone())
    }
}
