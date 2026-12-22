package com.faire.catalogs.products.tax.endpoint

import com.faire.api.ApiException.Companion.badRequest
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.products.tax.service.AdminTaxCodeService
import com.faire.catalogs.proto.AdminGetProductOptionAvalaraTaxCodesRequest
import com.faire.catalogs.proto.AdminGetProductOptionAvalaraTaxCodesResponse
import com.faire.catalogs.proto.AdminUpsertProductOptionAvalaraTaxCodeRequest
import com.faire.catalogs.proto.AdminUpsertProductOptionAvalaraTaxCodeResponse
import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.TAXES)
internal class AdminProductOptionAvalaraTaxCodeAction @Inject internal constructor(
    private val adminTaxCodeService: AdminTaxCodeService,
) : WebAction {

    @Post("/api/catalogs/admin/product-option/get-avalara-tax-codes")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_MANAGE_TAX_INFORMATION])
    @LogRequest
    fun getProductOptionAvalaraTaxCodes(
        @RequestBody request: AdminGetProductOptionAvalaraTaxCodesRequest,
    ): AdminGetProductOptionAvalaraTaxCodesResponse {
        val productToken = request.productToken
        val productOptionToken = request.productOptionToken
        val mappings = when {
            productToken != null ->
                adminTaxCodeService.getProductOptionTaxCodeMappingsByProductToken(
                    productToken = productToken.toToken<TokenType.PRODUCT>(),
                )
            productOptionToken != null ->
                adminTaxCodeService.getProductOptionTaxCodeMappingsByProductOptionToken(
                    productOptionToken = productOptionToken.toToken<TokenType.PRODUCT_OPTION>(),
                )
            else -> throw badRequest("One of productToken or productOptionToken must be provided")
        }
        return AdminGetProductOptionAvalaraTaxCodesResponse(mappings = mappings)
    }

    @Post("/api/catalogs/admin/product-option/upsert-avalara-tax-code")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_MANAGE_TAX_INFORMATION])
    @LogRequest
    fun upsertProductOptionAvalaraTaxCode(
        @RequestBody request: AdminUpsertProductOptionAvalaraTaxCodeRequest,
    ): AdminUpsertProductOptionAvalaraTaxCodeResponse {
        val avalaraTaxCode = request.avalaraTaxCode ?: throw badRequest("avalaraTaxCode must be provided")
        val productToken = request.productToken
        val productOptionToken = request.productOptionToken
        val mappings = when {
            productToken != null ->
                adminTaxCodeService.upsertProductOptionTaxCodeMappingByProductToken(
                    productToken = productToken.toToken<TokenType.PRODUCT>(),
                    avalaraTaxCode = avalaraTaxCode,
                )
            productOptionToken != null ->
                adminTaxCodeService.upsertProductOptionTaxCodeMappingByProductOptionToken(
                    productOptionToken = productOptionToken.toToken<TokenType.PRODUCT_OPTION>(),
                    avalaraTaxCode = avalaraTaxCode,
                )
            else -> throw badRequest("One of productToken or productOptionToken must be provided")
        }
        return AdminUpsertProductOptionAvalaraTaxCodeResponse(mappings = mappings)
    }
}
