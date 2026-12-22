package com.faire.catalogs.settings

import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.ServiceSetting
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object ProductTaxCodeSettings : ObjectSettingsCollectionDefinition(ProductArea.TAXES) {
    val AMTCC_TOKENS_PER_JOB: ServiceSetting<Int> by serviceConfiguration(
        docs = "Maximum number of product option tokens per AMTCC classification upload job",
        defaultValue = 10_000,
    )
}
