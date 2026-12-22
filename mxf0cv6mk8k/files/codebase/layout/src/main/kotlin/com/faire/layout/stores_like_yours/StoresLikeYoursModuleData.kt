@file:TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)

package com.faire.layout.stores_like_yours

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.LayoutServiceSetting.STORES_LIKE_YOURS_XP_261126
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.layout.LayoutRetailer
import com.faire.proto.layout.StoresLikeYoursArm
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

data class StoresLikeYoursBanner(
    val arm: StoresLikeYoursArm,
    val products: List<Token<PRODUCT>>,
    val signals: StoresLikeYoursSignals?,
)

/** The retailer of the request, or null when it is not a retailer session or not in a Stores Like Yours treatment arm. */
internal fun StoresLikeYoursModuleData.treatedRetailer(context: LayoutCompilerContext): RetailerSessionData? {
    return RetailerSessionData.fromSessionData(context.sessionData)?.takeIf { isInTreatment(it) }
}

@Singleton
class StoresLikeYoursModuleData @Inject internal constructor(
    private val bannerProductsFetcher: StoresLikeYoursBannerProductsFetcher,
    private val signalsFetcher: StoresLikeYoursSignalsFetcher,
    private val settings: Settings,
) {
    fun isInTreatment(sessionData: RetailerSessionData): Boolean {
        return isTreatmentArm(settings.get(sessionData, STORES_LIKE_YOURS_XP_261126))
    }

    /**
     * The banner of the retailer's arm. Control reads the same products as the treatments so that all arms drop the same
     * retailers, but carries no signals, which only the treatments show.
     */
    fun banner(sessionData: RetailerSessionData, retailer: LayoutRetailer?): StoresLikeYoursBanner? {
        val arm = settings.get(sessionData, STORES_LIKE_YOURS_XP_261126)
        if (arm == StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_UNKNOWN) return null

        val retailerToken = sessionData.retailerToken
        val products = bannerProductsFetcher.products(retailerToken, retailer)
            as? StoresLikeYoursModuleResult.Available
            ?: return null
        val signals = if (isTreatmentArm(arm)) {
            signalsFetcher.signals(retailerToken) as? StoresLikeYoursModuleResult.Available
        } else {
            null
        }
        return StoresLikeYoursBanner(arm = arm, products = products.data, signals = signals?.data)
    }

    private fun isTreatmentArm(arm: StoresLikeYoursArm): Boolean {
        return when (arm) {
            StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS,
            StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_MATCHED_COPY,
            -> true

            StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_UNKNOWN,
            StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_CONTROL,
            -> false
        }
    }
}
