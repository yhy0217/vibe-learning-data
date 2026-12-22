package com.faire.catalogs.pricing_parity.cooldown.service

import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.CooldownType
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.proto.pricing_parity.pricing_enforcement_exemptions.PricingProgramCooldown.CooldownType as ProtoCooldownType
import com.faire.proto.pricing_parity.pricing_enforcement_exemptions.PricingProgramCooldown.PricingProgram as ProtoPricingProgram

internal fun PricingProgram.toProto(): ProtoPricingProgram = when (this) {
    PricingProgram.WSP_ENFORCEMENT -> ProtoPricingProgram.WSP_ENFORCEMENT
    PricingProgram.MSRP_ENFORCEMENT -> ProtoPricingProgram.MSRP_ENFORCEMENT
    PricingProgram.AMAZON_ENFORCEMENT -> ProtoPricingProgram.AMAZON_ENFORCEMENT
    PricingProgram.OVERPRICE_REMEDIATION -> ProtoPricingProgram.OVERPRICE_REMEDIATION
    PricingProgram.UNDERPRICE_REMEDIATION -> ProtoPricingProgram.UNDERPRICE_REMEDIATION
}

internal fun ProtoPricingProgram.toPricingProgram(): PricingProgram? = when (this) {
    ProtoPricingProgram.PRICING_PROGRAM_UNKNOWN -> null
    ProtoPricingProgram.WSP_ENFORCEMENT -> PricingProgram.WSP_ENFORCEMENT
    ProtoPricingProgram.MSRP_ENFORCEMENT -> PricingProgram.MSRP_ENFORCEMENT
    ProtoPricingProgram.AMAZON_ENFORCEMENT -> PricingProgram.AMAZON_ENFORCEMENT
    ProtoPricingProgram.OVERPRICE_REMEDIATION -> PricingProgram.OVERPRICE_REMEDIATION
    ProtoPricingProgram.UNDERPRICE_REMEDIATION -> PricingProgram.UNDERPRICE_REMEDIATION
}

internal fun CooldownType?.toProto(): ProtoCooldownType = when (this) {
    null -> ProtoCooldownType.COOLDOWN_TYPE_UNKNOWN
    CooldownType.MANUAL -> ProtoCooldownType.MANUAL
    CooldownType.OPEN_CYCLE -> ProtoCooldownType.OPEN_CYCLE
    CooldownType.CLOSED_CYCLE -> ProtoCooldownType.CLOSED_CYCLE
}
