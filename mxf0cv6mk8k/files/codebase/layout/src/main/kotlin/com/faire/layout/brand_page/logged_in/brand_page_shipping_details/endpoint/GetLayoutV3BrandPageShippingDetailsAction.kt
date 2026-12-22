package com.faire.layout.brand_page.logged_in.brand_page_shipping_details.endpoint

import com.faire.brand_view.GetShippingDetailsForAddressResponse
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.layout.brand_page.logged_in.brand_page_shipping_details.service.LayoutBrandPageShippingDetailsForAddressService
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
@OpenForTesting
internal class GetLayoutV3BrandPageShippingDetailsAction @Inject constructor(
    private val shippingDetailsForAddressService: LayoutBrandPageShippingDetailsForAddressService,
) : WebAction {

    @Get("/api/v3/layout/brand-page/{brand_token}/shipping-details/{address_token}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @EndpointPriority(Priority.NORMAL)
    @MonitorLatency
    fun apiGetBrandPageShippingDetails(
        @PathParam("brand_token") brandToken: Token<BRAND>,
        @PathParam("address_token") addressToken: Token<ADDRESS>,
    ): GetShippingDetailsForAddressResponse {
        return GetShippingDetailsForAddressResponse(
            shippingDetails = shippingDetailsForAddressService.get(
                brandToken = brandToken,
                addressToken = addressToken,
            ),
        )
    }
}
