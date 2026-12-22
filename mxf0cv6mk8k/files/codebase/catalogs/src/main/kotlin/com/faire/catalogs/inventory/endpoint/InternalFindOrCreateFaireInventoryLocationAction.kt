package com.faire.catalogs.inventory.endpoint

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequestNotNullOrBlank
import com.faire.catalogs.inventory.api.BrandReferenceFetcher
import com.faire.catalogs.inventory.service.FaireManagedInventoryLocationCreator
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceInternalFindOrCreateFaireInventoryLocationBlockingServer
import com.faire.catalogs.proto.inventory.InternalFindOrCreateFaireInventoryLocationRequest
import com.faire.catalogs.proto.inventory.InternalFindOrCreateFaireInventoryLocationResponse
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.LogRequest
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.Transactor
import com.faire.settings.FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
@Singleton
internal class InternalFindOrCreateFaireInventoryLocationAction @Inject constructor(
    private val transactor: Transactor,
    private val brandReferenceFetcher: BrandReferenceFetcher,
    private val faireManagedInventoryLocationCreator: FaireManagedInventoryLocationCreator,
    private val settings: Settings,
) : WebAction,
    CatalogsInventoryRPCServiceInternalFindOrCreateFaireInventoryLocationBlockingServer {

    @BackendAccess
    @LogRequest
    override fun InternalFindOrCreateFaireInventoryLocation(
        request: InternalFindOrCreateFaireInventoryLocationRequest,
    ): InternalFindOrCreateFaireInventoryLocationResponse {
        val brandToken = requireRequestNotNullOrBlank(request.brandToken) { "brandToken" }
            .toValidatedToken<BRAND>()
        if (!settings.get(brandToken, ENABLE_FBF_MULTI_LOCATION_261026)) {
            logger.info(
                "Find or create FAIRE inventory location: multi-location inventory is not enabled for the brand",
                mapOf(LogMetadataKeys.BRAND_TOKEN to brandToken.id),
            )
            return InternalFindOrCreateFaireInventoryLocationResponse()
        }

        val faireManagedLocationToken = transactor.callPrimary { session ->
            if (!brandReferenceFetcher.existsWithToken(session, brandToken)) {
                throw notFound(brandToken, "Brand does not exist in catalogs")
            }
            faireManagedInventoryLocationCreator.findOrCreate(session, brandToken)?.token
        }

        return InternalFindOrCreateFaireInventoryLocationResponse(
            inventoryLocationToken = faireManagedLocationToken?.id,
        )
    }
}
