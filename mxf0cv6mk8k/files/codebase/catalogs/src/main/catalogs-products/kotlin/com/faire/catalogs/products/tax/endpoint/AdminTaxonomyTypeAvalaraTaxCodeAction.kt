package com.faire.catalogs.products.tax.endpoint

import com.faire.api.ApiException.Companion.badRequest
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.products.tax.service.AdminTaxCodeService
import com.faire.catalogs.proto.AdminGetTaxonomyTypeAvalaraTaxCodesResponse
import com.faire.catalogs.proto.AdminUpsertTaxonomyTypeAvalaraTaxCodeRequest
import com.faire.catalogs.proto.AdminUpsertTaxonomyTypeAvalaraTaxCodeResponse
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
import misk.web.Get
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.TAXES)
internal class AdminTaxonomyTypeAvalaraTaxCodeAction @Inject internal constructor(
    private val adminTaxCodeService: AdminTaxCodeService,
) : WebAction {

    @Get("/api/catalogs/admin/taxonomy-type/get-avalara-tax-codes")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_MANAGE_TAX_INFORMATION])
    fun getTaxonomyTypeAvalaraTaxCodes(): AdminGetTaxonomyTypeAvalaraTaxCodesResponse {
        val mappings = adminTaxCodeService.getTaxonomyTypeTaxCodeMappings()
        return AdminGetTaxonomyTypeAvalaraTaxCodesResponse(mappings = mappings)
    }

    @Post("/api/catalogs/admin/taxonomy-type/upsert-avalara-tax-code")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_MANAGE_TAX_INFORMATION])
    @LogRequest
    fun upsertTaxonomyTypeAvalaraTaxCode(
        @RequestBody request: AdminUpsertTaxonomyTypeAvalaraTaxCodeRequest,
    ): AdminUpsertTaxonomyTypeAvalaraTaxCodeResponse {
        val taxonomyTypeToken = request.taxonomyTypeToken ?: throw badRequest("taxonomyTypeToken must be provided")
        val avalaraTaxCode = request.avalaraTaxCode ?: throw badRequest("avalaraTaxCode must be provided")
        val isRisky = request.isRisky ?: throw badRequest("isRisky must be provided")
        val mapping = try {
            adminTaxCodeService.upsertTaxonomyTypeTaxCodeMapping(
                taxonomyTypeToken = taxonomyTypeToken.toToken<TokenType.TAXONOMY_TYPE>(),
                avalaraTaxCode = avalaraTaxCode,
                isRisky = isRisky,
            )
        } catch (e: IllegalArgumentException) {
            throw badRequest(e.message ?: "Invalid taxonomy type token provided!")
        }

        return AdminUpsertTaxonomyTypeAvalaraTaxCodeResponse(mapping = mapping)
    }
}
