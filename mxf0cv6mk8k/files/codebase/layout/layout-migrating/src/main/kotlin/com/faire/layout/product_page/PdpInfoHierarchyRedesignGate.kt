package com.faire.layout.product_page

import com.faire.core.session.RetailerSessionData
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_ATF_260810
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_BTF_260810
import com.faire.settings.Settings

object PdpInfoHierarchyRedesignGate {
    /**
     * The above-the-fold half of the relaunched redesign. Mirrors the product details page module's gate of
     * the same name, so a producer ported from there keeps reading the same experiment.
     *
     * Like [isBelowTheFoldEnabled], this does not branch on client type: the experiment targets web, Android
     * and iOS, and the minimum app versions are enforced by the setting's own audience config.
     */
    fun isAboveTheFoldEnabled(
        settings: Settings,
        retailerSessionData: RetailerSessionData,
    ): Boolean {
        return settings.get(retailerSessionData, PDP_INFO_HIERARCHY_REDESIGN_ATF_260810)
    }

    /**
     * The below-the-fold half of the relaunched redesign: the brand mini shop and the responsive
     * breakpoint changes that go with it. The above-the-fold half is gated separately, on
     * [isAboveTheFoldEnabled].
     *
     * This experiment targets retailer web, Android and iOS, so the mobile apps are arms of the
     * experiment and must be allowed to reach the treatment; version eligibility is handled by the
     * setting's own audience config.
     */
    fun isBelowTheFoldEnabled(
        settings: Settings,
        retailerSessionData: RetailerSessionData,
    ): Boolean {
        return settings.get(retailerSessionData, PDP_INFO_HIERARCHY_REDESIGN_BTF_260810)
    }
}
