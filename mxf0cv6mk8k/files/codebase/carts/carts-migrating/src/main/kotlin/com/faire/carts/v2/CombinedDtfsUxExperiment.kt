package com.faire.carts.v2

import com.faire.carts.migrating.CartsMigratingSetting.ENABLE_COMBINED_DTFS_UX_260727
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class CombinedDtfsUxExperiment @Inject internal constructor(
    private val settings: Settings,
    private val sessionDataProvider: SessionDataProvider,
) {
    /**
     * Records an assignment, so it must only be called once the cart is known to have duties, taxes
     * or fees to show. Calling it from a code path that runs on every cart would enroll retailers
     * who can never see the treatment and dilute the experiment.
     */
    fun isEnabledAndRecordAssignment(): Boolean {
        val retailerSessionData = retailerSessionData() ?: return false
        return settings.getAndRecordAssignment(retailerSessionData, ENABLE_COMBINED_DTFS_UX_260727)
    }

    /** Resolves the bucket without recording an assignment, for code paths that run on every cart. */
    fun isEnabled(): Boolean {
        val retailerSessionData = retailerSessionData() ?: return false
        return settings.get(retailerSessionData, ENABLE_COMBINED_DTFS_UX_260727)
    }

    private fun retailerSessionData(): RetailerSessionData? {
        return RetailerSessionData.fromSessionData(sessionDataProvider.get())
    }
}
