package com.faire.shop_integration.match

import com.faire.core.logging.LogRequest
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.shop_integration.RetailerPosRunSkuMatcherResponse
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatcher
import com.faire.shop_integration.link.brand.BrandLinkSettingsCRUDService
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.BadRequestException
import misk.web.Post
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private val logger = Logger.getLogger(ProductArea.BRAND_INTEGRATIONS)

@Singleton
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class RunSkuMatcherAction @Inject constructor(
    private val linkScoping: BrandLinkScoping,
    private val brandLinkSettingsCRUDService: BrandLinkSettingsCRUDService,
    private val brandProductOptionMatcher: BrandProductOptionMatcher,
) : WebAction {

    @Post("$API_BRAND_PATH/automatch-by-sku")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @LogRequest
    fun autoMatchBySku(): RetailerPosRunSkuMatcherResponse {
        if (linkScoping.linkState != BrandLinkState.LINKED) {
            throw BadRequestException("Something went wrong, the account is not connected.")
        }

        if (brandLinkSettingsCRUDService.getBrandSettings(linkScoping.brandLinkId).automatic_sku_matching != true) {
            throw BadRequestException("Must enable automatic SKU-matching to manually trigger SKU-matcher")
        }

        logger.info { "Running automatic SKU-matcher for [link=${linkScoping.posLinkId}]" }

        brandProductOptionMatcher.runAutomaticSkuMatcher(linkScoping.brandLinkId)

        return RetailerPosRunSkuMatcherResponse()
    }
}
