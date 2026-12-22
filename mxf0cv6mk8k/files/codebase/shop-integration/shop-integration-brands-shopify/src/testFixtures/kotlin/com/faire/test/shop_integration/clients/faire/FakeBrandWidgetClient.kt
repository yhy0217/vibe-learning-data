package com.faire.test.shop_integration.clients.faire

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.test.ResettableFake
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.crm.proto.GetBrandWidgetInfoResponse
import com.faire.crm.proto.SetBrandWidgetAddedToSiteRequest
import com.faire.crm.proto.SetBrandWidgetAddedToSiteResponse
import com.faire.localization.LocaleKey
import com.faire.proto.brand.widget.ConfigurableWidgetStatus
import com.faire.shop_integration.faire.BrandWidgetClient
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.CopyOnWriteArrayList

@Singleton
@TagProductArea(ProductArea.FAIRESYNC)
internal class FakeBrandWidgetClient @Inject internal constructor() : BrandWidgetClient, ResettableFake {
    val setBrandWidgetAddedToSiteCalls: MutableList<SetBrandWidgetAddedToSiteCall> = CopyOnWriteArrayList()
    var setBrandWidgetAddedToSiteException: Exception? = null
    var setBrandWidgetAddedToSiteStatus: ConfigurableWidgetStatus? = null
    var getBrandWidgetInfoException: Exception? = null
    var getBrandWidgetInfoStatus: ConfigurableWidgetStatus = ConfigurableWidgetStatus.NOT_ADDED

    override fun getBrandWidgetInfo(brandToken: Token<BRAND>): GetBrandWidgetInfoResponse {
        val exception = getBrandWidgetInfoException
        if (exception != null) {
            throw exception
        }
        return GetBrandWidgetInfoResponse(
            brandWidgetToken = "bw_default_test_widget",
            brandName = "Test Brand",
            widgetStatus = getBrandWidgetInfoStatus,
        )
    }

    override fun setBrandWidgetAddedToSite(
        brandToken: Token<BRAND>,
        targetWidgetStatus: ConfigurableWidgetStatus,
        source: SetBrandWidgetAddedToSiteRequest.Source,
        defaultCopyLocaleKey: LocaleKey?,
    ): SetBrandWidgetAddedToSiteResponse {
        val exception = setBrandWidgetAddedToSiteException
        if (exception != null) {
            throw exception
        }
        setBrandWidgetAddedToSiteCalls.add(
            SetBrandWidgetAddedToSiteCall(brandToken, targetWidgetStatus, source, defaultCopyLocaleKey),
        )
        return SetBrandWidgetAddedToSiteResponse(widgetStatus = setBrandWidgetAddedToSiteStatus ?: targetWidgetStatus)
    }

    override fun reset() {
        setBrandWidgetAddedToSiteCalls.clear()
        setBrandWidgetAddedToSiteException = null
        setBrandWidgetAddedToSiteStatus = null
        getBrandWidgetInfoException = null
        getBrandWidgetInfoStatus = ConfigurableWidgetStatus.NOT_ADDED
    }

    data class SetBrandWidgetAddedToSiteCall(
        val brandToken: Token<BRAND>,
        val targetWidgetStatus: ConfigurableWidgetStatus,
        val source: SetBrandWidgetAddedToSiteRequest.Source,
        val defaultCopyLocaleKey: LocaleKey? = null,
    )
}
