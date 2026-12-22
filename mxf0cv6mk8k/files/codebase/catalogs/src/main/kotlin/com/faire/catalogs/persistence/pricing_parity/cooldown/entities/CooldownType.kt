package com.faire.catalogs.persistence.pricing_parity.cooldown.entities

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram

enum class CooldownType {
    MANUAL,
    OPEN_CYCLE,
    CLOSED_CYCLE,
}

data class CooldownTypes(
    val byProgram: Map<PricingProgram, CooldownType> = mapOf(),
)
