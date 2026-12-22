package com.faire.catalogs.web_bridge

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.web_bridge.endpoint.FirecrawlWebhookAction
import com.faire.catalogs.web_bridge.persistence.WebBridgePersistenceModule
import com.faire.core.gson.BaseGsonTypeAdapterModule
import com.faire.core.jobqueue.amazonsqs.InMemorySqsModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClockModule
import com.faire.core.vendor.amazon.s3.TestAmazonS3Module
import com.faire.core.vendor.amazon.sqs.SqsMessageQueuePublisherModule
import com.faire.misk.logging.MinimalTestLoggingModule
import misk.web.WebActionModule

/**
 * Test module for Web Bridge integration tests. Installs all required infrastructure and binds the webhook action.
 */
object WebBridgeTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
        install(MinimalTestLoggingModule)
        install(WebBridgePersistenceModule)

        install(InMemorySqsModule)
        install(SqsMessageQueuePublisherModule())
        install(TestAmazonS3Module)
        install(TestClockModule())
        install(BaseGsonTypeAdapterModule())

        // Bind the web action directly for tests instead of installing the prod module
        install(WebActionModule.create<FirecrawlWebhookAction>())
    }
}
