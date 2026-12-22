package com.faire.layout.localization

import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.localization.DynamoLocalizedFieldFetcher
import com.faire.core.localization.persistence.LocalizationDataAccessor
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.LayoutServiceSetting
import com.faire.settings.FakeSettings
import com.faire.settings.Settings
import com.google.inject.Guice
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.TRANSLATIONS)
internal class LayoutDynamoLocalizationSettingsModuleTest {
    private val settings = FakeSettings.create(definitions = setOf(LayoutServiceSetting))

    private val fetcher = Guice.createInjector(
        LayoutDynamoLocalizationSettingsModule,
        object : KAbstractModule() {
            override fun configure() {
                bind<Settings>().toInstance(settings)
                bind<LocalizationDataAccessor>().toInstance(mockk(relaxed = true))
            }
        },
    ).getInstance(DynamoLocalizedFieldFetcher::class.java)

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `isDynamoLocalizationEnabled follows the taxonomy type setting`(enabled: Boolean) {
        settings.writeSingleValue(
            LayoutServiceSetting.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_IN_LAYOUT_261202,
            enabled,
        )

        assertThat(fetcher.isDynamoLocalizationEnabled(Token.generate<TAXONOMY_TYPE>())).isEqualTo(enabled)
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `isDynamoLocalizationEnabled follows the taxonomy attribute setting`(enabled: Boolean) {
        settings.writeSingleValue(
            LayoutServiceSetting.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_LAYOUT_261202,
            enabled,
        )

        assertThat(fetcher.isDynamoLocalizationEnabled(Token.generate<TAXONOMY_ATTRIBUTE>())).isEqualTo(enabled)
    }

    @Test
    fun `isDynamoLocalizationEnabled is false for a token type without a layout setting`() {
        assertThat(fetcher.isDynamoLocalizationEnabled(Token.generate<TAXONOMY_ATTRIBUTE_VALUE>())).isFalse()
    }
}
