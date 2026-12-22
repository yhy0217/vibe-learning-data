package com.faire.catalogs.web_bridge.task

import com.faire.catalogs.web_bridge.settings.WebBridgeSetting.WEB_BRIDGE_ES_INDEX_REBUILD_ENABLED_260304
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.search.elasticsearch.indexer.ElasticsearchIndexType
import com.faire.search.elasticsearch.indexmanagement.ElasticsearchIndexRebuildTask
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.WEB_BRIDGE)

@Singleton
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeElasticsearchIndexRebuildTask @Inject constructor(
    private val settings: Settings,
) : ElasticsearchIndexRebuildTask() {

    override val indexType: ElasticsearchIndexType = ElasticsearchIndexType.WEB_BRIDGE_PRODUCTS

    override fun doWork() {
        if (!settings.get(WEB_BRIDGE_ES_INDEX_REBUILD_ENABLED_260304)) {
            logger.info("Web bridge ES index rebuild is globally disabled, skipping")
            return
        }
        super.doWork()
    }
}
