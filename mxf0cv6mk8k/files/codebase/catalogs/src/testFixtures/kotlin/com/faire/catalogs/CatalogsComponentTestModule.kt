package com.faire.catalogs

import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.okhttp.FakeOkHttpClientModule
import com.faire.persistence.TestCockroachDbModule
import misk.config.ConfigModule
import misk.config.MiskConfig
import wisp.deployment.TESTING

object CatalogsComponentTestModule : KAbstractModule() {
    override fun configure() {
        val config = MiskConfig.load<CatalogsAppConfig>(CATALOGS_APP_NAME, TESTING)
        install(ConfigModule.create(CATALOGS_APP_NAME, config))

        install(FakeOkHttpClientModule)
        install(
            BaseFaireMiskTestModule(
                serviceName = CATALOGS_APP_NAME,
                webConfig = config.web,
                installJobPublisher = true,
                installExecutorJobPublisher = true,
                installSettings = true,
                installNoopStringTranslator = false,
            ),
        )
        install(TestCockroachDbModule(CATALOGS_APP_NAME))
        install(CatalogsDatabaseModule)
    }
}
