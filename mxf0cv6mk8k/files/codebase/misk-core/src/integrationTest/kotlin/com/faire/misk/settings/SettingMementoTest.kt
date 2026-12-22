package com.faire.misk.settings

import com.faire.core.env.ConfigVars
import com.faire.core.env.CoreConfigKey
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskWebActionsModule
import com.faire.misk.TestMiskWebActionsModule.Companion.VALIDATE_SETTINGS_MEMENTO_PATH
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class SettingMementoTest {
    @MiskTestModule
    private val module = TestMiskWebActionsModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var configVars: ConfigVars

    @Test
    fun `misk action has access to settings memento`() {
        configVars.overrideConfigValue(CoreConfigKey.SETTINGS_MEMENTO_CURRENT_TIMESTAMP_LAG_DURATION_MS, "0")
        clock.advance(8675309)

        val response = endpointInvoker.invoke(path = VALIDATE_SETTINGS_MEMENTO_PATH)
        assertThat(response.body.string()).isEqualTo(clock.currentTimeMillis().toString())
    }
}
