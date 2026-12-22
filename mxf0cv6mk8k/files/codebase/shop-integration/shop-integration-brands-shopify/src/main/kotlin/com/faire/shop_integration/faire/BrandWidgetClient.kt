package com.faire.shop_integration.faire

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.crm.proto.GetBrandWidgetInfoResponse
import com.faire.crm.proto.SetBrandWidgetAddedToSiteRequest
import com.faire.crm.proto.SetBrandWidgetAddedToSiteResponse
import com.faire.localization.LocaleKey
import com.faire.proto.brand.widget.ConfigurableWidgetStatus

internal interface BrandWidgetClient {
    fun getBrandWidgetInfo(
        brandToken: Token<BRAND>,
    ): GetBrandWidgetInfoResponse

    fun setBrandWidgetAddedToSite(
        brandToken: Token<BRAND>,
        targetWidgetStatus: ConfigurableWidgetStatus,
        source: SetBrandWidgetAddedToSiteRequest.Source,
        defaultCopyLocaleKey: LocaleKey? = null,
    ): SetBrandWidgetAddedToSiteResponse
}
