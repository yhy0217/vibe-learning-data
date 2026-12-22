package com.faire.shipping.backfills.drift_heal

import com.faire.persistence.drift_heal.DriftHealConfig

internal object DriftHealShippingService {
    const val NAME = "shipping"

    val CONFIG = DriftHealConfig(requestingService = NAME)
}
