package com.faire.test.shop_integration.brands_shopify

import com.faire.shop_integration.CheckShopifyBannerDismissalResponse
import com.faire.shop_integration.DismissShopifyBannerRequest
import com.faire.shop_integration.DismissShopifyBannerResponse
import com.faire.shop_integration.GetBrandInfoResponse
import com.faire.shop_integration.GetBrandOnboardingInformationResponse
import com.faire.shop_integration.GetMissingRequiredInfoPosProductExternalIdsResponse
import com.faire.shop_integration.GetPosProductCountSummaryResponse
import com.faire.shop_integration.GetShopifySalesChannelBannersResponse
import com.faire.shop_integration.RetryShopifySalesChannelBrandSetupJobResponse
import com.faire.shop_integration.ShopifySalesChannelBannerType
import com.faire.shop_integration.ShowShopifySalesChannelBannerRequest
import com.faire.shop_integration.ShowShopifySalesChannelBannerResponse
import com.faire.shop_integration.UnlinkFaireBrandFromShopifySalesChannelResponse
import com.faire.shop_integration.shopify_sales_channel.CheckShopifyBannerDismissalAction
import com.faire.shop_integration.shopify_sales_channel.DismissShopifySalesChannelBannerAction
import com.faire.shop_integration.shopify_sales_channel.GetBrandInfoAction
import com.faire.shop_integration.shopify_sales_channel.GetBrandOnboardingInformationAction
import com.faire.shop_integration.shopify_sales_channel.GetMissingRequiredInfoPosProductExternalIdsAction
import com.faire.shop_integration.shopify_sales_channel.GetPosProductCountSummaryAction
import com.faire.shop_integration.shopify_sales_channel.GetShopifySalesChannelBannersAction
import com.faire.shop_integration.shopify_sales_channel.RetryShopifySalesChannelBrandSetupJobAction
import com.faire.shop_integration.shopify_sales_channel.ShowShopifySalesChannelBannerAction
import com.faire.shop_integration.shopify_sales_channel.UnlinkFaireBrandFromShopifySalesChannelAction
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandsShopifySalesChannelActionDelegates @Inject internal constructor(
    private val getBrandOnboardingInformationAction: GetBrandOnboardingInformationAction,
    private val dismissShopifySalesChannelBannerAction: DismissShopifySalesChannelBannerAction,
    private val checkShopifyBannerDismissalAction: CheckShopifyBannerDismissalAction,
    private val getBrandInfoAction: GetBrandInfoAction,
    private val showShopifySalesChannelBannerAction: ShowShopifySalesChannelBannerAction,
    private val getShopifySalesChannelBannersAction: GetShopifySalesChannelBannersAction,
    private val getMissingRequiredInfoPosProductExternalIdsAction: GetMissingRequiredInfoPosProductExternalIdsAction,
    private val getPosProductCountSummaryAction: GetPosProductCountSummaryAction,
    private val retryShopifySalesChannelBrandSetupJobAction: RetryShopifySalesChannelBrandSetupJobAction,
    private val unlinkFaireBrandFromShopifySalesChannelAction: UnlinkFaireBrandFromShopifySalesChannelAction,
) {
    fun getBrandOnboardingInformation(): GetBrandOnboardingInformationResponse {
        return getBrandOnboardingInformationAction.getBrandOnboardingInformation()
    }

    fun dismissShopifySalesChannelBanner(request: DismissShopifyBannerRequest): DismissShopifyBannerResponse {
        return dismissShopifySalesChannelBannerAction.handleRequest(request)
    }

    fun checkShopifyBannerDismissal(bannerType: ShopifySalesChannelBannerType): CheckShopifyBannerDismissalResponse {
        return checkShopifyBannerDismissalAction.handleRequest(bannerType)
    }

    fun showBannerForShopifySalesChannel(
        request: ShowShopifySalesChannelBannerRequest,
    ): ShowShopifySalesChannelBannerResponse {
        return showShopifySalesChannelBannerAction.showBannerForShopifySalesChannel(request)
    }

    fun getShopifySalesChannelBanners(): GetShopifySalesChannelBannersResponse {
        return getShopifySalesChannelBannersAction.getBanners()
    }

    fun getBrandInfo(): GetBrandInfoResponse {
        return getBrandInfoAction.getBrandInfo()
    }

    fun getMissingRequiredInfoPosProductExternalIds(
        bannerType: ShopifySalesChannelBannerType,
    ): GetMissingRequiredInfoPosProductExternalIdsResponse {
        return getMissingRequiredInfoPosProductExternalIdsAction.handleRequest(bannerType)
    }

    fun getPosProductCountSummary(): GetPosProductCountSummaryResponse {
        return getPosProductCountSummaryAction.handleRequest()
    }

    fun retryShopifySalesChannelBrandSetupJob(): RetryShopifySalesChannelBrandSetupJobResponse {
        return retryShopifySalesChannelBrandSetupJobAction.retrySetupJob()
    }

    fun unlinkFaireBrandFromShopifySalesChannel(): UnlinkFaireBrandFromShopifySalesChannelResponse {
        return unlinkFaireBrandFromShopifySalesChannelAction.unlink()
    }
}
