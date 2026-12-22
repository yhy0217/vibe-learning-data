package com.faire.catalogs.web_bridge.settings

import com.faire.core.logging.proto.ProductArea.WEB_BRIDGE
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object WebBridgeSetting : ObjectSettingsCollectionDefinition(WEB_BRIDGE) {
    val WEB_BRIDGE_CATALOG_S3_CRAWLER_OUTPUT_BUCKET: ConfigurationSetting<String, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        S3 bucket name for storing crawler output data (markdown and rawHtml files)
        """.trimIndent(),
        defaultValue = "web-bridge-crawler-output",
        defaultTestValue = "web-bridge-crawler-output-test",
    )

    val WEB_BRIDGE_CATALOG_CRAWLER_OUTPUT_SQS_QUEUE_NAME: ConfigurationSetting<String, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        SQS queue name for publishing crawler output jobs to external Data Science systems
        """.trimIndent(),
        defaultValue = "datascience_airflow_web_bridge_crawler_output",
        defaultTestValue = "datascience_airflow_web_bridge_crawler_output",
    )

    val WEB_BRIDGE_CATALOG_CRAWLER_STATUS_SQS_QUEUE_NAME: ConfigurationSetting<String, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        SQS queue name for publishing crawler status events (started, completed, failed) to external Data Science systems
        """.trimIndent(),
        defaultValue = "datascience_airflow_web_bridge_crawler_status",
        defaultTestValue = "datascience_airflow_web_bridge_crawler_status",
    )

    val WEB_BRIDGE_ES_INDEX_REBUILD_ENABLED_260304: FeatureToggleSetting<Boolean, Unit> by featureToggle(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        Global kill switch for the weekly Elasticsearch index rebuild task.
        When disabled, the scheduled rebuild will skip execution entirely.
        """.trimIndent(),
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-01-05",
    )

    val CATALOGS_WEB_BRIDGE_ES_QUERY_TIMEOUT_MS: ConfigurationSetting<Long, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        Default timeout in milliseconds for web bridge product search Elasticsearch queries.
        """.trimIndent(),
        defaultValue = 5000L,
        defaultTestValue = 5000L,
    )

    val WEB_BRIDGE_ELASTICSEARCH_INDEX_PRIMARIES_COUNT: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        The number of primary shards for the web bridge products Elasticsearch index
        """.trimIndent(),
        defaultValue = 5,
        defaultTestValue = 1,
    )

    val WEB_BRIDGE_ELASTICSEARCH_INDEX_REPLICAS_COUNT: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = """
        The number of replica shards for the web bridge products Elasticsearch index
        """.trimIndent(),
        defaultValue = 1,
        defaultTestValue = 1,
    )
}
