package com.faire.edge

import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.settings.definitions.ExperimentSetting
import com.faire.settings.definitions.ServiceSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.EDGE
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PRIVATE
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object EdgeSettings : ObjectSettingsCollectionDefinition(ProductArea.EDGE_INFRA) {
    // TODO(bharath): Clean this after the XP pipeline is fixed
    val EDGE_EXPERIMENT_BUCKET_PREFIX: ServiceSetting<String> by serviceConfiguration(
        docs = """
        Adding a default string prefix to match the bucket names expected by XP Lab
        """.trimIndent(),
        defaultValue = "default-",
        productArea = ProductArea.EDGE_INFRA,
    )

    val EU_REGION_TEARDOWN_261012: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
        identifierType = SettingIdentifierType.RetailerTokenInSession,
        docs = """
        Edge-bucketed reverse multi-region XP measuring the impact of tearing down eu-central-1. Bucketing and routing
        happen in the Cloudflare edge-router experiment of the same name: control (true) keeps EU-geolocated retailers
        on eu-central-1, treatment (false) routes them to us-east-1. This setting only exists so that assignments sent
        by the edge-router are recorded for Eppo; its traffic must mirror the edge-router ramp.
        """.trimIndent(),
        defaultValue = true,
        defaultTestValue = false,
        notifyAfter = "2027-04-30",
        exposeToPages = exposeToPages(PRIVATE, EDGE),
    )
}
