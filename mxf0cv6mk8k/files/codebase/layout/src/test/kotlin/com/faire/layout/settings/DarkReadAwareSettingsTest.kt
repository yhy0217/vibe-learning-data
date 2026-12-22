package com.faire.layout.settings

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.settings.Settings
import com.faire.settings.definitions.ExperimentSetting
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val RETAILER_TOKEN = Token.generate<RETAILER>()

@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class DarkReadAwareSettingsTest {

    private val settings = mockk<Settings>()
    private val requestInformation = mockk<RequestInformation>()
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val setting = mockk<ExperimentSetting<Boolean, Token<RETAILER>>>()

    private val darkReadAwareSettings = DarkReadAwareSettings(
        settings = settings,
        actionScopedRequestInformation = actionScopedRequestInformation,
    )

    @Test
    fun `records the assignment on a normal request`() {
        inScope(isPerfDarkReads = false)
        every { settings.getAndRecordAssignment(RETAILER_TOKEN, setting) } returns true

        assertThat(darkReadAwareSettings.getAndMaybeRecordAssignment(RETAILER_TOKEN, setting)).isTrue()
    }

    // Stubbing only the non-recording read means an implementation that recorded would hit an unstubbed call and
    // fail, rather than silently recording exposure for traffic the user never sent.
    @Test
    fun `reads without recording on a dark read`() {
        inScope(isPerfDarkReads = true)
        every { settings.get(RETAILER_TOKEN, setting) } returns true

        assertThat(darkReadAwareSettings.getAndMaybeRecordAssignment(RETAILER_TOKEN, setting)).isTrue()
    }

    // The suppressed path must return the same value the recording path would, or dark reads would report diffs
    // caused by the suppression itself rather than by a real behavior difference.
    @Test
    fun `suppressing the recording does not change the value`() {
        inScope(isPerfDarkReads = true)
        every { settings.get(RETAILER_TOKEN, setting) } returns false

        assertThat(darkReadAwareSettings.getAndMaybeRecordAssignment(RETAILER_TOKEN, setting)).isFalse()
    }

    @Test
    fun `records the assignment when no request is in scope`() {
        every { actionScopedRequestInformation.getIfInScope() } returns null
        every { settings.getAndRecordAssignment(RETAILER_TOKEN, setting) } returns true

        assertThat(darkReadAwareSettings.getAndMaybeRecordAssignment(RETAILER_TOKEN, setting)).isTrue()
    }

    private fun inScope(isPerfDarkReads: Boolean) {
        every { requestInformation.isPerfDarkReads } returns isPerfDarkReads
        every { actionScopedRequestInformation.getIfInScope() } returns requestInformation
    }
}
