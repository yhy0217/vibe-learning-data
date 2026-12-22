package com.faire.catalogs.pricing_parity.enforcement.service
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailSendTrackingService
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailType
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEnforcementOutreachBrandsFetcher @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val clock: Clock,
    private val msrpEmailSendTrackingService: MsrpEmailSendTrackingService,
) {

    fun loadBrandTokens(): Set<Token<BRAND>> {
        val candidates = transactor.callReplicaReadOnly { session ->
            MsrpEnforcementEligibilityResolver.enforcementEnabledBrandsWithPendingIssues(
                session = session,
                settings = settings,
                clock = clock,
            )
        }
        return MsrpEnforcementEligibilityResolver.excludeBrandsSentWithinCap(
            settings = settings,
            clock = clock,
            msrpEmailSendTrackingService = msrpEmailSendTrackingService,
            brandTokens = candidates,
            emailType = MsrpEmailType.ENFORCEMENT_OUTREACH,
        )
    }
}
