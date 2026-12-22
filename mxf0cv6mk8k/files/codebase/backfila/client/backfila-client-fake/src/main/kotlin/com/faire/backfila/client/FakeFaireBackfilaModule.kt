package com.faire.backfila.client

import app.cash.backfila.embedded.EmbeddedBackfilaModule
import com.faire.common.test.TestSetupTeardownHook
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides

object FakeFaireBackfilaModule : KAbstractModule() {
    override fun configure() {
        install(TestBackfilaModule)
        install(EmbeddedBackfilaModule())

        bindSet<TestSetupTeardownHook> { to<BackfilaTestEnsureConfiguredHook>() }
    }

    @Provides
    @BackfilaSlackChannel
    internal fun slackChannel(): String = ""

    @Provides
    @BackfilaCallbackUrl
    internal fun callbackUrl(): String {
        return ""
    }
}
