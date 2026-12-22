package com.faire.carts.v2

import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.shipments.guaranteed_dtf.RetailerUpfrontDtfEligibilityChecker
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class CombinedDtfsUxResolver @Inject internal constructor(
    private val combinedDtfsUxExperiment: CombinedDtfsUxExperiment,
    private val retailerUpfrontDtfEligibilityChecker: RetailerUpfrontDtfEligibilityChecker,
    private val sessionDataProvider: SessionDataProvider,
) {
    fun isEnabled(): Boolean {
        return isStreamlinedDtfEnabledForRetailer() || combinedDtfsUxExperiment.isEnabled()
    }

    fun recordAssignment() {
        if (!isStreamlinedDtfEnabledForRetailer()) {
            combinedDtfsUxExperiment.isEnabledAndRecordAssignment()
        }
    }

    private fun isStreamlinedDtfEnabledForRetailer(): Boolean {
        val retailerToken = RetailerSessionData.fromSessionData(sessionDataProvider.get())?.retailerToken
            ?: return false
        return retailerUpfrontDtfEligibilityChecker.isStreamlinedDtfEnabledForRetailer(retailerToken)
    }
}
