package com.faire.catalogs.web_bridge

import com.faire.catalogs.web_bridge.api.WebBridgeProductDataProvider
import com.faire.catalogs.web_bridge.api.dynamo.JoiningWebBridgeProductDataProvider
import com.faire.catalogs.web_bridge.endpoint.FirecrawlWebhookAction
import com.faire.catalogs.web_bridge.persistence.WebBridgePersistenceModule
import com.faire.catalogs.web_bridge.search.WebBridgeElasticsearchModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.vendor.amazon.sqs.SqsMessageQueuePublisherModule
import misk.web.WebActionModule

object WebBridgeModule : KAbstractModule() {
    override fun configure() {
        install(SqsMessageQueuePublisherModule())

        install(WebActionModule.create<FirecrawlWebhookAction>())

        bind<WebBridgeProductDataProvider>().to<JoiningWebBridgeProductDataProvider>()

        install(WebBridgePersistenceModule)
        install(WebBridgeElasticsearchModule)
    }
}
