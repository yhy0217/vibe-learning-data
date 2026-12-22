package com.faire.catalogs.products.perftest

import com.faire.proto.settings.FslSnapshot
import com.faire.proto.settings.SettingConfiguration
import com.faire.settings.ForSettings
import com.faire.settings.ReflectSettingsModule
import com.faire.settings.SettingsMutator
import com.faire.settings.configuration.BaseSettingConfigurationModule
import com.faire.settings.configuration.buildFsl
import com.faire.settings.definitions.TypedFeatureSetting
import com.faire.settings.definitions.collections.SettingsCollectionDefinition
import com.faire.settings.dsl.FslContext
import com.google.gson.Gson
import com.google.inject.Guice
import com.google.inject.Key
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Writes settings' production FSL configurations into the test settings store, so the harness resolves them through
 * the same segments production does. Service audiences match on `APP_NAME`, so set it to the service under test.
 *
 * FSL modules are found the way services find them, by scanning the classpath, so the test target must depend on the
 * `settingsValues` target that configures each setting.
 */
@Singleton
class ProductionSettingWriter @Inject internal constructor(
    @ForSettings private val gson: Gson,
    private val settingsMutator: SettingsMutator,
) {
    private val productionConfigurations: Map<TypedFeatureSetting<*, *>, SettingConfiguration> by lazy {
        val modules = Guice.createInjector(ReflectSettingsModule.ForConfigurations())
            .getInstance(Key.get(object : TypeLiteral<Set<BaseSettingConfigurationModule>>() {}))
        modules.buildFsl(FslContext.newRootContext(gson))
            .mapValues { (_, configuration) -> configuration.get(FslSnapshot.Environment.PRODUCTION) }
    }

    fun <V, I> write(setting: TypedFeatureSetting<V, I>) {
        val configuration = requireNotNull(productionConfigurations[setting]) {
            "No FSL configuration on the classpath for ${setting.metadata.name}"
        }
        settingsMutator.writeConfiguration(setting, configuration)
    }

    /**
     * Makes every setting in [collection] resolve as it does in production: through its production FSL configuration,
     * or to its default value when FSL doesn't configure it.
     */
    fun writeAll(collection: SettingsCollectionDefinition) {
        require(collection.allSettings.any { it in productionConfigurations }) {
            "No FSL configuration on the classpath for any setting in $collection"
        }
        collection.allSettings.forEach { setting -> writeProductionValue(setting) }
    }

    private fun <V, I> writeProductionValue(setting: TypedFeatureSetting<V, I>) {
        val configuration = productionConfigurations[setting]
        if (configuration == null) {
            settingsMutator.writeSingleValue(setting, setting.metadata.defaultValue)
        } else {
            settingsMutator.writeConfiguration(setting, configuration)
        }
    }
}
