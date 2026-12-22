package com.faire.misk.settings

import com.faire.core.env.ContainerType
import com.faire.core.misk.inject.InstallOnceModule
import com.faire.core.session.ActionScopedOptionalCityResponseModule
import com.faire.misk.settings_boss.SettingsBossClientModule
import com.faire.settings.BaseSettingsModule
import com.faire.settings.ConsistentSettingsDataAccessor
import com.faire.settings.CoreSettingsBossClientModule
import com.faire.settings.DynamoDbGradualRolloutStateDataAccessor
import com.faire.settings.DynamoDbSettingsDataAccessor
import com.faire.settings.GradualRolloutStateDataAccessor
import com.faire.settings.JsonResourceBasedSettingRegistryModule
import com.faire.settings.NoopSettingChangeNotifier
import com.faire.settings.RealSettingAssignmentModule
import com.faire.settings.RealSettingsDynamoModule
import com.faire.settings.SettingsConfigurationChangeNotifier
import com.faire.settings.SettingsDataAccessor
import com.faire.settings.audience.CoreAudienceProfileLookupModule

/**
 * A simple module that gives misk services access to the global collection of settings, backed by Dynamo DB.
 */
class FaireMiskSettingsModule(
    private val containerType: ContainerType = ContainerType.DEVELOPMENT,
) : InstallOnceModule() {
    override fun configure() {
        install(BaseSettingsModule(containerType))
        install(RealSettingAssignmentModule)
        bind<SettingsDataAccessor>().to<DynamoDbSettingsDataAccessor>()
        bind<GradualRolloutStateDataAccessor>().to<DynamoDbGradualRolloutStateDataAccessor>()
        bind<ConsistentSettingsDataAccessor>().to<DynamoDbSettingsDataAccessor>()

        install(CoreAudienceProfileLookupModule(containerType))
        install(ActionScopedOptionalCityResponseModule)

        if (!containerType.isDevelopment()) {
            install(RealSettingsDynamoModule)
        }

        install(JsonResourceBasedSettingRegistryModule)
        bind<SettingsConfigurationChangeNotifier>().toInstance(NoopSettingChangeNotifier)

        install(CoreSettingsBossClientModule)
        install(SettingsBossClientModule)
    }
}
