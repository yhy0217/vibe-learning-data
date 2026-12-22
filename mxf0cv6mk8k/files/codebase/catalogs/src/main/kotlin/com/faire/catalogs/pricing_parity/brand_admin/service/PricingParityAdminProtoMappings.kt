package com.faire.catalogs.pricing_parity.brand_admin.service

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.pricing_parity.issue_cycle.service.CycleAppeal
import com.faire.catalogs.pricing_parity.issue_cycle.service.CycleAppealKind
import com.faire.catalogs.pricing_parity.issue_cycle.service.CycleAppealStatus
import com.faire.proto.pricing_parity.admin.CycleCloseReasonEnum.CycleCloseReason
import com.faire.proto.pricing_parity.admin.PricingProgramEnum
import com.faire.proto.pricing_parity.admin.CycleAppeal as CycleAppealProto

internal fun PricingProgram.toAdminProto(): PricingProgramEnum.PricingProgram = when (this) {
    PricingProgram.WSP_ENFORCEMENT -> PricingProgramEnum.PricingProgram.WSP_ENFORCEMENT
    PricingProgram.MSRP_ENFORCEMENT -> PricingProgramEnum.PricingProgram.MSRP_ENFORCEMENT
    PricingProgram.AMAZON_ENFORCEMENT -> PricingProgramEnum.PricingProgram.AMAZON_ENFORCEMENT
    PricingProgram.OVERPRICE_REMEDIATION -> PricingProgramEnum.PricingProgram.OVERPRICE_REMEDIATION
    PricingProgram.UNDERPRICE_REMEDIATION -> PricingProgramEnum.PricingProgram.UNDERPRICE_REMEDIATION
}

internal fun PricingProgramEnum.PricingProgram.toPricingProgramOrNull(): PricingProgram? = when (this) {
    PricingProgramEnum.PricingProgram.PRICING_PROGRAM_UNKNOWN -> null
    PricingProgramEnum.PricingProgram.WSP_ENFORCEMENT -> PricingProgram.WSP_ENFORCEMENT
    PricingProgramEnum.PricingProgram.MSRP_ENFORCEMENT -> PricingProgram.MSRP_ENFORCEMENT
    PricingProgramEnum.PricingProgram.AMAZON_ENFORCEMENT -> PricingProgram.AMAZON_ENFORCEMENT
    PricingProgramEnum.PricingProgram.OVERPRICE_REMEDIATION -> PricingProgram.OVERPRICE_REMEDIATION
    PricingProgramEnum.PricingProgram.UNDERPRICE_REMEDIATION -> PricingProgram.UNDERPRICE_REMEDIATION
}

internal fun BrandPricingIssueCycleCloseReason.toAdminProto(): CycleCloseReason = when (this) {
    BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE -> CycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE
    BrandPricingIssueCycleCloseReason.PARTIAL_DOWNRANK -> CycleCloseReason.PARTIAL_DOWNRANK
    BrandPricingIssueCycleCloseReason.NO_ACTION -> CycleCloseReason.NO_ACTION
    BrandPricingIssueCycleCloseReason.APPEAL_APPROVED -> CycleCloseReason.APPEAL_APPROVED
    BrandPricingIssueCycleCloseReason.APPEAL_DENIED -> CycleCloseReason.APPEAL_DENIED
    BrandPricingIssueCycleCloseReason.POST_DEADLINE_REMEDIATE -> CycleCloseReason.POST_DEADLINE_REMEDIATE
    BrandPricingIssueCycleCloseReason.INVALIDATED -> CycleCloseReason.INVALIDATED
    BrandPricingIssueCycleCloseReason.NO_VIOLATIONS -> CycleCloseReason.NO_VIOLATIONS
    BrandPricingIssueCycleCloseReason.PARTIAL_REMEDIATION -> CycleCloseReason.PARTIAL_REMEDIATION
}

internal fun CycleAppealStatus.toAdminProto(): CycleAppealProto.Status = when (this) {
    CycleAppealStatus.PENDING -> CycleAppealProto.Status.PENDING
    CycleAppealStatus.APPROVED -> CycleAppealProto.Status.APPROVED
    CycleAppealStatus.REJECTED -> CycleAppealProto.Status.REJECTED
}

/**
 * MSRP appeals belong to MSRP_ENFORCEMENT cycles and WSP appeals to WSP_ENFORCEMENT cycles, as `CycleAppealLinker`
 * links them, so `program` follows the appeal's kind even when the appeal is unlinked.
 */
internal fun CycleAppeal.toAdminProto(): CycleAppealProto = CycleAppealProto(
    program = when (kind) {
        CycleAppealKind.MSRP -> PricingProgramEnum.PricingProgram.MSRP_ENFORCEMENT
        CycleAppealKind.WSP -> PricingProgramEnum.PricingProgram.WSP_ENFORCEMENT
    },
    msrpAppealToken = appealToken.takeIf { kind == CycleAppealKind.MSRP },
    wspAppealToken = appealToken.takeIf { kind == CycleAppealKind.WSP },
    cycleToken = cycleToken?.id,
    status = status.toAdminProto(),
    productOptionCount = itemCount.toLong(),
    decidedProductOptionCount = acceptedCount?.toLong(),
    createdAt = submittedAt.millis,
    decidedAt = decidedAt?.millis,
    decidedByName = decidedByName,
)
