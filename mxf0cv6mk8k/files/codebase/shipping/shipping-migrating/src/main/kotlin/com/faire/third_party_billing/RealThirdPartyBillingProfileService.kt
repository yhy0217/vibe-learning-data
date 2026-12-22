package com.faire.third_party_billing

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.THIRD_PARTY_BILLING_PROFILE
import com.faire.core.cache.WireAdapter
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.proto.shipping.ThirdPartyBillingProfile
import com.faire.proto.shipping.ThirdPartyBillingProfileState
import com.faire.proto.shipping.ThirdPartyBillingProfileState.ACTIVE
import com.faire.settings.Settings
import com.faire.settings.ShipmentSetting.THIRD_PARTY_BILLING_SUNSET_260805
import com.faire.shipments.DbThirdPartyBillingProfile
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ThirdPartyBillingProfileQueries
import com.faire.shipments.third_party_billing.ThirdPartyBillingProfileService
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.EntityNotFoundException

@Singleton
class RealThirdPartyBillingProfileService @Inject internal constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val dbThirdPartyBillingProfileFactory: DbThirdPartyBillingProfile.Factory,
    private val clock: Clock,
    private val settings: Settings,
) : ThirdPartyBillingProfileService {
    override fun getThirdPartyBillingProfiles(brandToken: Token<BRAND>): List<ThirdPartyBillingProfile> {
        return transactor.callPrimaryReadOnly { session ->
            val dbProfiles = ThirdPartyBillingProfileQueries.findActiveAndInactiveProfilesByBrandToken(
                session = session,
                brandToken = brandToken,
            )
            dbProfiles.map { dbProfile ->
                wireAdapter.toWire(dbProfile)
            }
        }
    }

    override fun createThirdPartyBillingProfile(
        brandToken: Token<BRAND>,
        shipmentCarrier: ShipmentCarrier,
        brandAccountNumber: String,
        thirdPartyBillingAccountNumber: String?,
    ): ThirdPartyBillingProfile {
        return transactor.callPrimary { session ->
            val dbProfile = dbThirdPartyBillingProfileFactory.create(
                session = session,
                brandToken = brandToken,
                shipmentCarrier = shipmentCarrier,
                brandAccountNumber = brandAccountNumber,
                thirdPartyBillingAccountNumber = thirdPartyBillingAccountNumber,
            )
            wireAdapter.toWire(dbProfile)
        }
    }

    override fun updateThirdPartyBillingProfile(
        brandToken: Token<BRAND>,
        thirdPartyBillingProfileToken: Token<THIRD_PARTY_BILLING_PROFILE>,
        newState: ThirdPartyBillingProfileState,
    ): ThirdPartyBillingProfile {
        return transactor.callPrimary { session ->
            val dbProfile = ThirdPartyBillingProfileQueries.findActiveOrInactiveProfileByThirdPartyBillingProfileToken(
                session = session,
                brandToken = brandToken,
                thirdPartyBillingProfileToken = thirdPartyBillingProfileToken,
            )

            if (dbProfile == null) {
                throw EntityNotFoundException(
                    "No Active or Inactive Third Party Billing Profile found for [$thirdPartyBillingProfileToken]",
                )
            }

            dbProfile.setState(session, newState)
            session.update(dbProfile)
            wireAdapter.toWire(dbProfile)
        }
    }

    override fun deleteThirdPartyBillingProfile(
        brandToken: Token<BRAND>,
        thirdPartyBillingProfileToken: Token<THIRD_PARTY_BILLING_PROFILE>,
    ) {
        transactor.callPrimary { session ->
            val dbProfile = ThirdPartyBillingProfileQueries.findActiveOrInactiveProfileByThirdPartyBillingProfileToken(
                session = session,
                brandToken = brandToken,
                thirdPartyBillingProfileToken = thirdPartyBillingProfileToken,
            )

            if (dbProfile == null) {
                throw EntityNotFoundException(
                    "No Active or Inactive Third Party Billing Profile found for [$thirdPartyBillingProfileToken]",
                )
            }

            dbProfile.delete(session, clock.currentDateTime())
            session.update(dbProfile)
        }
    }

    override fun getActiveThirdPartyBillingProfiles(brandToken: Token<BRAND>): List<ThirdPartyBillingProfile> {
        if (settings.get(brandToken, THIRD_PARTY_BILLING_SUNSET_260805)) {
            return listOf()
        }

        return getThirdPartyBillingProfiles(brandToken)
            .filter { it.thirdPartyBillingProfileState == ACTIVE }
    }
}
