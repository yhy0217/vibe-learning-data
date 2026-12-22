package com.faire.catalogs.web_bridge.api.dynamo

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.core.misk.inject.KAbstractModule

/**
 * Test module for Web Bridge DynamoDB data provider integration tests.
 */
object WebBridgeDataProviderTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}
