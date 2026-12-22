package com.faire.catalogs.pricing_parity.issue_cycle.service

import com.faire.catalogs.persistence.pricing_parity.deadline_extension.entities.DbBrandPricingIssueDeadlineExtension
import com.faire.catalogs.persistence.pricing_parity.deadline_extension.queries.BrandPricingIssueDeadlineExtensionQueries
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.queries.UserQueries
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementDeadlineResolver
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementDeadlineSource
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.pricing_parity.pricing_enforcement_deadlines.PricingEnforcementDeadline
import com.faire.proto.pricing_parity.pricing_enforcement_deadlines.PricingEnforcementDeadlineExtension
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.proto.pricing_parity.pricing_enforcement_deadlines.PricingEnforcementDeadline.PricingProgram as ProtoPricingProgram
import com.faire.proto.pricing_parity.pricing_enforcement_deadlines.PricingEnforcementDeadline.Source as ProtoSource

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class PricingEnforcementDeadlineFetcher @Inject constructor(
    private val transactor: Transactor,
    private val brandPricingIssuesCycleService: BrandPricingIssuesCycleService,
    private val deadlineResolver: MsrpEnforcementDeadlineResolver,
) {
    fun fetch(brandToken: Token<BRAND>): PricingEnforcementDeadline? = transactor.callPrimaryReadOnly { session ->
        val openCycle = brandPricingIssuesCycleService.getOpenCycle(session, brandToken)
            ?.takeIf { it.program.hasActionDeadline() }
            ?: return@callPrimaryReadOnly null
        val deadline = deadlineResolver.deadlineFor(session, brandToken)
        val dbExtensions = BrandPricingIssueDeadlineExtensionQueries.findByCycleToken(
            session = session,
            cycleToken = openCycle.token,
            maxResults = MAX_EXTENSIONS_PER_CYCLE,
        )
        val grantedByNames = UserQueries.findFullNamesByTokens(
            session = session,
            userTokens = dbExtensions.mapToSet { it.grantedByUserToken },
        )
        PricingEnforcementDeadline(
            program = openCycle.program.toProto(),
            deadlineAt = deadline?.deadlineAt?.millis,
            source = deadline?.source?.toProto(),
            extensions = dbExtensions.map { it.toProto(grantedByName = grantedByNames[it.grantedByUserToken]) },
        )
    }

    companion object {
        const val MAX_EXTENSIONS_PER_CYCLE = 100
    }
}

private fun DbBrandPricingIssueDeadlineExtension.toProto(
    grantedByName: String?,
): PricingEnforcementDeadlineExtension = PricingEnforcementDeadlineExtension(
    previousDeadlineAt = previousDeadlineAt.millis,
    newDeadlineAt = newDeadlineAt.millis,
    reason = reason,
    grantedByUserToken = grantedByUserToken.id,
    grantedByName = grantedByName,
    createdAt = createdAt.millis,
)

private fun PricingProgram.toProto(): ProtoPricingProgram = when (this) {
    PricingProgram.MSRP_ENFORCEMENT -> ProtoPricingProgram.MSRP_ENFORCEMENT
    PricingProgram.AMAZON_ENFORCEMENT -> ProtoPricingProgram.AMAZON_ENFORCEMENT
    PricingProgram.WSP_ENFORCEMENT,
    PricingProgram.OVERPRICE_REMEDIATION,
    PricingProgram.UNDERPRICE_REMEDIATION,
    -> ProtoPricingProgram.PRICING_PROGRAM_UNKNOWN
}

private fun MsrpEnforcementDeadlineSource.toProto(): ProtoSource = when (this) {
    MsrpEnforcementDeadlineSource.STORED -> ProtoSource.STORED
    MsrpEnforcementDeadlineSource.DERIVED -> ProtoSource.DERIVED
}
