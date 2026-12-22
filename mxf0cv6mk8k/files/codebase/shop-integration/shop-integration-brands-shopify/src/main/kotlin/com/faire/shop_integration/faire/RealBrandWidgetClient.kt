package com.faire.shop_integration.faire

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.http.executeCatching
import com.faire.crm.proto.CrmServiceClient
import com.faire.crm.proto.GetBrandWidgetInfoRequest
import com.faire.crm.proto.GetBrandWidgetInfoResponse
import com.faire.crm.proto.SetBrandWidgetAddedToSiteRequest
import com.faire.crm.proto.SetBrandWidgetAddedToSiteResponse
import com.faire.localization.LocaleKey
import com.faire.proto.brand.widget.ConfigurableWidgetStatus
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealBrandWidgetClient @Inject constructor(
    private val crmServiceClient: CrmServiceClient,
) : BrandWidgetClient {
    override fun getBrandWidgetInfo(brandToken: Token<BRAND>): GetBrandWidgetInfoResponse {
        return crmServiceClient.GetBrandWidgetInfo().executeCatching(
            GetBrandWidgetInfoRequest(brandToken = brandToken.id),
        ).getOrThrow()
    }

    override fun setBrandWidgetAddedToSite(
        brandToken: Token<BRAND>,
        targetWidgetStatus: ConfigurableWidgetStatus,
        source: SetBrandWidgetAddedToSiteRequest.Source,
        defaultCopyLocaleKey: LocaleKey?,
    ): SetBrandWidgetAddedToSiteResponse {
        return crmServiceClient.SetBrandWidgetAddedToSite().executeCatching(
            SetBrandWidgetAddedToSiteRequest(
                brandToken = brandToken.id,
                source = source,
                targetWidgetStatus = targetWidgetStatus,
                defaultCopyLocaleKey = defaultCopyLocaleKey?.toProto(),
            ),
        ).getOrThrow()
    }
}
