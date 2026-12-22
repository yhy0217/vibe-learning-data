package com.faire.misk.persistence

import com.faire.core.lifecycle.InitializingServiceModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.vendor.amazon.s3.TestAmazonS3Module
import com.faire.encryption.EncryptionModule
import com.faire.misk.common.FaireMiskTestModule
import com.faire.persistence.ActionScopedSqlObservabilityModule
import com.faire.persistence.PersistenceTestEntitiesModule
import com.faire.persistence.QuerySniperModule
import com.faire.persistence.QueryTimeoutsConfig
import com.faire.persistence.TestMySqlModule
import com.faire.persistence.Timeouts
import com.faire.settings.DefaultSettingsModule
import com.faire.slack.FakeSlackModule

/**
 * The misk-test (`@MiskTest`) replacement for the `FairePersistenceTestRule` defaults: [FaireMiskTestModule] plus MySQL
 * with migrations and test entities. Unlike `BaseFaireMiskTestModule`, it installs no web server, no
 * `TestSettingsModule` and no `TestRateLimiterModule` (only `DefaultSettingsModule`), so the code under test keeps its
 * real bindings.
 */
object PersistenceMiskTestModule : KAbstractModule() {
    override fun configure() {
        install(FaireMiskTestModule(installGsonTypeAdaptersModule = false))

        install(PersistenceTestEntitiesModule())
        install(TestMySqlModule(installWriteModeModule = true))
        install(InitializingServiceModule<TestMigratorService>())
        install(ActionScopedSqlObservabilityModule())
        install(
            QuerySniperModule(
                QueryTimeoutsConfig(
                    Timeouts(null, null),
                    Timeouts(null, null),
                ),
            ),
        )

        install(EncryptionModule)
        install(FakeSlackModule())
        install(TestAmazonS3Module)
        install(DefaultSettingsModule())
    }
}
