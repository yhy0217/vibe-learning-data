package com.faire.layout.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.recommendations.recommenders.product.filter_applier.RetailerPreSignupProductFetcher
import com.faire.retailers.pre_signup_activities.RetailerPreSignUpActivity
import com.faire.retailers.pre_signup_activities.RetailerPreSignupActivitiesService
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val RECENTLY_VIEWED_PRODUCTS_LOOK_BACK_DAYS = 30

internal class LayoutRetailerPreSignupProductFetcher(
    private val retailerPreSignupActivitiesService: RetailerPreSignupActivitiesService,
    private val retailerPreSignUpActivity: RetailerPreSignUpActivity,
) : RetailerPreSignupProductFetcher {
    override fun fetchDataSource(
        sourceName: String,
    ): List<Token<PRODUCT>> {
        return retailerPreSignupActivitiesService.fetchLoggedOutSignalProducts(
            retailerPreSignUpActivity = retailerPreSignUpActivity,
            lookBackDays = RECENTLY_VIEWED_PRODUCTS_LOOK_BACK_DAYS,
        )
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val retailerPreSignupActivitiesService: RetailerPreSignupActivitiesService,
    ) : RetailerPreSignupProductFetcher.Factory {
        override fun create(
            audience: Unit,
            data: RetailerPreSignupProductFetcher.RetailerPreSignupProductFetcherData,
        ): RetailerPreSignupProductFetcher {
            return LayoutRetailerPreSignupProductFetcher(
                retailerPreSignupActivitiesService,
                data.retailerPreSignUpActivity,
            )
        }
    }
}
