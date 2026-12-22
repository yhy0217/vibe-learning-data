package com.faire.backfila.client

import com.faire.backfila.client.internal.BackfilaStartupConfigurator
import com.faire.common.test.TestSetupTeardownHook
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Re-runs [BackfilaStartupConfigurator.ensureConfigured] before each test method.
 *
 * Guards against a silent startup failure: `BackfilaStartupConfigurator.configureBackfills`
 * wraps the upstream `backfilaClient.configureService` call in try/catch and only logs on
 * failure. When that call silently fails (e.g. under TD-worker memory pressure or test
 * ordering that perturbs service startup), `EmbeddedBackfila.serviceData` stays null and
 * any later `runBackfill` call throws `"Must register the service before creating a backfill"`.
 *
 * Calling `ensureConfigured()` before every test method retries the configuration until it
 * succeeds. Once configured, `ensureConfigured()` is a cheap no-op guarded by a volatile flag.
 *
 * Lives alongside `FakeFaireBackfilaModule` so every test that installs the fake module
 * picks up the hook automatically via the `TestSetupTeardownHook` multibinder.
 */
@Singleton
class BackfilaTestEnsureConfiguredHook @Inject internal constructor(
    private val configurator: Provider<BackfilaStartupConfigurator>,
) : TestSetupTeardownHook {
    override fun before() {
        configurator.get().ensureConfigured()
    }

    override fun after() = Unit
}
