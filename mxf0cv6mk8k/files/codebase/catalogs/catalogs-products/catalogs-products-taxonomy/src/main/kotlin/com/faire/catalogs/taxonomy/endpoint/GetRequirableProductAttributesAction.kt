package com.faire.catalogs.taxonomy.endpoint

import com.faire.api.Docs
import com.faire.catalogs.settings.RetailerProductRequirementsSettings.REQUIRABLE_TAXONOMY_ATTRIBUTE_SLUGS
import com.faire.catalogs.taxonomy.service.RequirableProductAttributesReader
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.GetRequirableProductAttributesResponse
import com.faire.proto.data.UserRole
import com.faire.settings.Settings
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

/**
 * Backs the Upmarket+ retailer product requirements settings page: the picker of taxonomy
 * attributes (and their values) a retailer can set requirements on, with locale-aware display
 * names. Only attributes on the [REQUIRABLE_TAXONOMY_ATTRIBUTE_SLUGS] allowlist are returned,
 * so the client shows the curated set rather than the full taxonomy.
 */
@Singleton
@TagProductArea(ProductArea.UPMARKET_PLUS)
@OpenForTesting
internal class GetRequirableProductAttributesAction @Inject internal constructor(
    private val requirableProductAttributesReader: RequirableProductAttributesReader,
    private val settings: Settings,
) : WebAction {

    @Docs("Returns the taxonomy attributes and their values that a retailer can require on products.")
    @Get("/api/catalogs/retailer/requirable-product-attributes")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @EndpointPriority(Priority.NORMAL)
    fun getRequirableProductAttributes(): GetRequirableProductAttributesResponse {
        val requirableSlugs = settings.get(REQUIRABLE_TAXONOMY_ATTRIBUTE_SLUGS)
        return GetRequirableProductAttributesResponse(
            attributes = requirableProductAttributesReader.getAttributesAndValuesBySlugs(requirableSlugs),
        )
    }
}
