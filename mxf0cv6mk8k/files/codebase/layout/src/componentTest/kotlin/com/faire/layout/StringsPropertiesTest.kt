package com.faire.layout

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
@TagProductArea(ProductArea.LAYOUT_SERVICE)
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
    fun `layout strings are resolvable in English`() {
        assertThat(translator.get(LocaleKey.ENGLISH, "layout.brands_in_your_cart.main"))
            .isEqualTo("Brands in your cart")
    }

    @Test
    fun `layout strings are localized in French`() {
        val english = translator.get(LocaleKey.ENGLISH, "layout.brands_in_your_cart.main")
        val french = translator.get(LocaleKey.FRENCH, "layout.brands_in_your_cart.main")
        assertThat(french).isNotEmpty()
        assertThat(french).isNotEqualTo(english)
    }
}
