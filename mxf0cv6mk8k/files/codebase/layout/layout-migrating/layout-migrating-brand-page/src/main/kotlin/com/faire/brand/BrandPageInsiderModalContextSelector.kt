package com.faire.brand

import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.proto.data.Brand
import com.faire.proto.insider.InsiderModalRequest.InsiderModalContext
import com.faire.proto.insider.InsiderModalRequest.InsiderModalContext.BRAND_PAGE
import com.faire.proto.insider.InsiderModalRequest.InsiderModalContext.FAIRE_SOURCE_BRAND_PAGE
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class BrandPageInsiderModalContextSelector @Inject internal constructor(
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
) {
    fun getBrandPageInsiderModalContext(brand: Brand, isFbfBenefitsRetailer: Boolean): InsiderModalContext {
        return if (isFbfBenefitsRetailer && faireFulfillmentEligibilityChecker.isFaireSourceBrand(brand)) {
            FAIRE_SOURCE_BRAND_PAGE
        } else {
            BRAND_PAGE
        }
    }
}
