package com.faire.catalogs.pricing_parity.mispricing.service

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldownService
import com.faire.catalogs.pricing_parity.issue_cycle.service.MsrpIssueProgramResolver
import com.faire.catalogs.pricing_parity.mispricing.metrics.MsrpIssueCooldownGateWouldSkipMetric
import com.faire.catalogs.settings.MsrpViolationIngestionSettings.MSRP_ISSUE_COOLDOWN_GATE_MODE
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpIssueCooldownGateMode.MSRP_ISSUE_COOLDOWN_GATE_MODE_ENFORCE
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpIssueCooldownGateMode.MSRP_ISSUE_COOLDOWN_GATE_MODE_SHADOW
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val WOULD_SKIP_PROGRAM_BLOCKED_MESSAGE = "msrp_issue_create_would_skip_program_blocked"
private const val SHADOW_LOOKUP_FAILED_MESSAGE = "msrp_issue_cooldown_gate_shadow_lookup_failed"

private const val LOGGED_BRAND_TOKEN_SAMPLE_SIZE = 5

private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.PRICING_PARITY))

/**
 * Skips MSRP issues whose brand is inside a cooldown or exemption for one of the issue's pricing programs.
 * [enforcementFor] follows [MSRP_ISSUE_COOLDOWN_GATE_MODE]: in ENFORCE mode it skips; in SHADOW mode [recordCreated]
 * counts the created issues ENFORCE would have skipped. SHADOW never blocks creation, not even when the cooldown lookup
 * fails. [alwaysEnforceFor] skips regardless of the mode, and a failed cooldown lookup propagates so the caller's
 * batch fails instead of creating issues for a brand that may be blocked.
 */
@Singleton
internal class MsrpIssueCooldownGate @Inject constructor(
    private val cooldownService: BrandPricingIssueCooldownService,
    private val settings: Settings,
) {
    /**
     * Returns the ENFORCE check for [issues], loading the blocked programs of each brand once. Outside ENFORCE mode
     * nothing is loaded and the check never skips.
     */
    fun enforcementFor(issues: List<MsrpMispricingIssue>): Enforcement {
        if (settings.get(MSRP_ISSUE_COOLDOWN_GATE_MODE) != MSRP_ISSUE_COOLDOWN_GATE_MODE_ENFORCE) {
            return Enforcement.NONE
        }
        return alwaysEnforceFor(issues)
    }

    fun alwaysEnforceFor(issues: List<MsrpMispricingIssue>): Enforcement =
        Enforcement(loadBlockedPrograms(issues.mapToSet { it.brandToken }))

    /**
     * Call with the issues just inserted in [session]. In SHADOW mode, once [session] commits, counts the ones ENFORCE
     * would have skipped in [MsrpIssueCooldownGateWouldSkipMetric] and a throttled log line. A failed cooldown lookup
     * is logged and counts nothing.
     */
    fun recordCreated(session: WriteSession, createdIssues: List<MsrpMispricingIssue>) {
        if (createdIssues.isEmpty()) return
        if (settings.get(MSRP_ISSUE_COOLDOWN_GATE_MODE) != MSRP_ISSUE_COOLDOWN_GATE_MODE_SHADOW) return
        val brandTokens = createdIssues.mapToSet { it.brandToken }
        val blockedProgramsByBrand = try {
            loadBlockedPrograms(brandTokens)
        } catch (e: Exception) {
            slowLogger.warn(
                key = SHADOW_LOOKUP_FAILED_MESSAGE,
                throwable = e,
                messageSupplier = { SHADOW_LOOKUP_FAILED_MESSAGE },
                metadataSupplier = {
                    CustomLogDetails.metadata(brandTokensMetadata(brandTokens))
                },
            )
            return
        }
        val wouldSkips = createdIssues.mapNotNull { issue ->
            blockedPrograms(issue, blockedProgramsByBrand).takeIf { it.isNotEmpty() }?.let { issue to it }
        }
        if (wouldSkips.isEmpty()) return
        session.addPostCommitTask { recordWouldSkips(wouldSkips) }
    }

    private fun loadBlockedPrograms(brandTokens: Set<Token<BRAND>>): Map<Token<BRAND>, Set<PricingProgram>> =
        brandTokens.associateWith { cooldownService.getCooldowns(it).blockedPrograms }

    class Enforcement internal constructor(
        private val blockedProgramsByBrand: Map<Token<BRAND>, Set<PricingProgram>>,
    ) {
        /** Returns [MispricingIssueCreateSkipReason.BrandProgramBlocked] when this check blocks [issue]. */
        fun validate(issue: MsrpMispricingIssue): MispricingIssueCreateSkipReason? {
            val blockedPrograms = blockedPrograms(issue, blockedProgramsByBrand)
            return if (blockedPrograms.isEmpty()) {
                null
            } else {
                MispricingIssueCreateSkipReason.BrandProgramBlocked(blockedPrograms)
            }
        }

        companion object {
            val NONE = Enforcement(mapOf())
        }
    }
}

private fun blockedPrograms(
    issue: MsrpMispricingIssue,
    blockedProgramsByBrand: Map<Token<BRAND>, Set<PricingProgram>>,
): Set<PricingProgram> =
    MsrpIssueProgramResolver.programsFor(issue).intersect(blockedProgramsByBrand[issue.brandToken].orEmpty())

private fun recordWouldSkips(wouldSkips: List<Pair<MsrpMispricingIssue, Set<PricingProgram>>>) {
    for ((issue, _) in wouldSkips) {
        MsrpIssueCooldownGateWouldSkipMetric.increment(
            MsrpIssueCooldownGateWouldSkipMetric.Labels.SOURCE withValue issue.source,
        )
    }
    slowLogger.info(
        key = WOULD_SKIP_PROGRAM_BLOCKED_MESSAGE,
        messageSupplier = { WOULD_SKIP_PROGRAM_BLOCKED_MESSAGE },
        metadataSupplier = {
            CustomLogDetails.metadata(
                brandTokensMetadata(wouldSkips.mapToSet { (issue, _) -> issue.brandToken }) + mapOf(
                    "programs" to wouldSkips.flatMapTo(mutableSetOf()) { (_, programs) -> programs }
                        .map { it.name }
                        .sorted(),
                    "sources" to wouldSkips.mapToSet { (issue, _) -> issue.source.name }.sorted(),
                    "issueCount" to wouldSkips.size,
                ),
            )
        },
    )
}

private fun brandTokensMetadata(brandTokens: Set<Token<BRAND>>): Map<String, Any> = mapOf(
    "brandTokenCount" to brandTokens.size,
    "sampleBrandTokens" to brandTokens.mapTo(sortedSetOf()) { it.id }.take(LOGGED_BRAND_TOKEN_SAMPLE_SIZE),
)
