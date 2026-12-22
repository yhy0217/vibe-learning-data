package com.faire.catalogs.web_bridge.settings

import com.faire.settings.configuration.SettingConfigurationModule

internal object WebBridgeSettingConfigurationModule : SettingConfigurationModule(WebBridgeSetting) {
    override fun configureValues() {
        setting(WebBridgeSetting.WEB_BRIDGE_CATALOG_S3_CRAWLER_OUTPUT_BUCKET) {
            productionAndStaging { singleValue { "web-bridge-crawler-output" } }
        }

        setting(WebBridgeSetting.WEB_BRIDGE_CATALOG_CRAWLER_OUTPUT_SQS_QUEUE_NAME) {
            productionAndStaging { singleValue { "datascience_airflow_web_bridge_crawler_output" } }
        }

        setting(WebBridgeSetting.WEB_BRIDGE_CATALOG_CRAWLER_STATUS_SQS_QUEUE_NAME) {
            productionAndStaging { singleValue { "datascience_airflow_web_bridge_crawler_status" } }
        }

        setting(WebBridgeSetting.WEB_BRIDGE_ES_INDEX_REBUILD_ENABLED_260304) {
            productionAndStaging { singleValue { true } }
        }

        setting(WebBridgeSetting.CATALOGS_WEB_BRIDGE_ES_QUERY_TIMEOUT_MS) {
            productionAndStaging { singleValue { 5000L } }
        }

        setting(WebBridgeSetting.WEB_BRIDGE_ELASTICSEARCH_INDEX_PRIMARIES_COUNT) {
            productionAndStaging { singleValue { 5 } }
        }

        setting(WebBridgeSetting.WEB_BRIDGE_ELASTICSEARCH_INDEX_REPLICAS_COUNT) {
            productionAndStaging { singleValue { 1 } }
        }
    }
}
