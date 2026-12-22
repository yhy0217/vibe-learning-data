package com.faire.shipping

import com.faire.core.env.FakeEnvModule
import com.faire.core.localization.ActionScopedLocaleKeyModule
import com.faire.core.localization.StringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.localization.ExplicitLocaleStringTranslator
import com.faire.localization.LocaleKey
import com.faire.settings.DefaultSettingsModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.SHIPPING)
internal class StringsPropertiesTest {

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(DefaultSettingsModule())
            install(FakeEnvModule)
            install(StringTranslatorModule)
            install(ActionScopedLocaleKeyModule())
            install(TestSessionDataProviderModule())
        }
    }

    @Inject
    private lateinit var translator: ExplicitLocaleStringTranslator

    @Test
    fun `shipping strings are resolvable in English`() {
        assertThat(translator.get(LocaleKey.ENGLISH, "sustainable.shipping.nudge_recommended_message"))
            .isEqualTo("Recommended")
    }

    @Test
    fun `shipping strings are localized in French`() {
        val english = translator.get(LocaleKey.ENGLISH, "sustainable.shipping.nudge_recommended_message")
        val french = translator.get(LocaleKey.FRENCH, "sustainable.shipping.nudge_recommended_message")
        assertThat(french).isNotEmpty()
        assertThat(french).isNotEqualTo(english)
    }
}
