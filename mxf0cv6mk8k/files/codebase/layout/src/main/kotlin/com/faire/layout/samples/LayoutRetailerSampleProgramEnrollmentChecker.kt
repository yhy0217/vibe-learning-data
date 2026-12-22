package com.faire.layout.samples

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.layout.LayoutEntitiesProvider
import com.faire.proto.data.RetailerAudienceInfo.RetailerCategory.FOOD_AND_BEVERAGE
import com.faire.retailers.category.RetailerCategoryProvider
import com.faire.samples.RetailerSampleProgramEnrollmentChecker
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class LayoutRetailerSampleProgramEnrollmentChecker @Inject internal constructor(
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val retailerCategoryProvider: RetailerCategoryProvider,
) : RetailerSampleProgramEnrollmentChecker() {
    override fun isRetailerEligibleForSamples(retailerToken: Token<RETAILER>): Boolean {
        val retailer = layoutEntitiesProvider.getLayoutRetailer(retailerToken) ?: return false
        return retailer.identityConfirmed == true && retailer.blacklisted != true
    }

    override fun isFoodAndBeverageRetailer(retailerToken: Token<RETAILER>): Boolean {
        return retailerCategoryProvider.getRetailerCategory(retailerToken) == FOOD_AND_BEVERAGE
    }
}
