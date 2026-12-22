package com.faire.misk.settings

import com.faire.core.inject.seedMapEntry
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.TestMiskCoreModule
import com.faire.settings.FakeAudienceProfileLookupModule
import com.faire.settings.ReflectSettingsModule
import com.faire.settings.Settings
import com.faire.settings.TestSetting
import com.faire.settings.configuration.TestSettingConfigurationModule
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition
import com.faire.webserver.url_mapping.UrlBinding
import com.google.inject.Module
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.scope.ActionScope
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.Optional
import javax.servlet.http.HttpServletRequest

internal enum class InstallType { REFLECTION, REGISTERED, OVERRIDDEN }

@MiskTest(startService = true)
internal class TestManualAndAutoRegisterSettings : FaireMiskSettingsModuleBaseTest(InstallType.REFLECTION, InstallType.REGISTERED)

@MiskTest(startService = true)
internal class TestOnlyAutoRegisterSettings : FaireMiskSettingsModuleBaseTest(InstallType.REFLECTION)

@MiskTest(startService = true)
internal class TestOnlyManualRegisterSettings : FaireMiskSettingsModuleBaseTest(InstallType.REGISTERED)

@MiskTest(startService = true)
internal class TestAutoAndOverriddenSettings : FaireMiskSettingsModuleBaseTest(InstallType.REFLECTION, InstallType.OVERRIDDEN)

@TagProductArea(ProductArea.WEBSERVER)
internal abstract class FaireMiskSettingsModuleBaseTest internal constructor(vararg val installTypes: InstallType) {
    init {
        require(!(InstallType.REGISTERED in installTypes && InstallType.OVERRIDDEN in installTypes)) {
            "Registered and overridden are mutually exclusive"
        }
    }

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(
                TestMiskCoreModule(autoRegisterSettings = InstallType.REFLECTION in installTypes),
            )
            install(FakeAudienceProfileLookupModule)
            install(ReflectSettingsModule.ForConfigurations())

            if (InstallType.REGISTERED in installTypes) {
                install(SettingsModule)
            }
            if (InstallType.OVERRIDDEN in installTypes) {
                install(OverrideModule())
            }
        }
    }

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var actionScope: ActionScope

    @Test
    fun `locates setting values`() {
        actionScope.create(
            mapOf(
                seedMapEntry(Optional.empty<UrlBinding>()),
                seedMapEntry(Optional.empty<HttpServletRequest>()),
            ),
        ).inScope {
            assertThat(settings.get(VeryUniqueTestObjectSettings.WITH_CONFIG)).isTrue()
            assertThat(settings.get(VeryUniqueTestObjectSettings.WITHOUT_CONFIG)).isFalse()
        }
    }

    private object SettingsModule : KAbstractModule() {
        override fun configure() {
            install(VeryUniqueTestObjectSettingsConfigurationModule)
        }
    }

    private class OverrideModule : Module by Modules.override(SettingsModule).with(object : KAbstractModule() {})
}

/**
 * Same deal as [VeryUniqueTestEnumSettingsName]: this needs to be picked up and can't be annotated with @TestSetting
 */
@TestSetting
object VeryUniqueTestObjectSettings : ObjectSettingsCollectionDefinition(ProductArea.WEBSERVER) {
    val WITH_CONFIG: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        defaultValue = false,
        docs = "This feature flag has corresponding FSL",
    )

    val WITHOUT_CONFIG: ConfigurationSetting<Boolean, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        defaultValue = false,
        docs = "This feature flag does not have corresponding FSL",
    )
}

internal object VeryUniqueTestObjectSettingsConfigurationModule :
    TestSettingConfigurationModule(VeryUniqueTestObjectSettings) {
    override fun configureValues() {
        test(VeryUniqueTestObjectSettings.WITH_CONFIG) {
            singleValue { true }
        }
    }
}
