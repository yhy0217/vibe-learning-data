package com.faire.catalogs.products.inventory.fake

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequestNotNullOrBlank
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.products.inventory.createFaireInventoryLocation
import com.faire.catalogs.products.inventory.getInventoryLocations
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceClient
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceInternalFindOrCreateFaireInventoryLocationBlockingServer
import com.faire.catalogs.proto.inventory.InternalFindOrCreateFaireInventoryLocationRequest
import com.faire.catalogs.proto.inventory.InternalFindOrCreateFaireInventoryLocationResponse
import com.faire.common.TokenType.BRAND
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.test.ResettableFake
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026
import com.faire.settings.Settings
import com.google.inject.Injector
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@TagProductArea(ProductArea.INVENTORY)
@Singleton
internal class FakeCatalogsInventoryRPCServiceInternalFindOrCreateFaireInventoryLocationBlockingServer
@Inject internal constructor(
    @Named("CatalogInventoryRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
    private val serviceEventFixture: ServiceEventFixture,
    private val injector: Injector,
) : CatalogsInventoryRPCServiceInternalFindOrCreateFaireInventoryLocationBlockingServer,
    ResettableFake {
    @Volatile
    var faireShippingOriginMissing: Boolean = false

    override fun reset() {
        faireShippingOriginMissing = false
    }

    override fun InternalFindOrCreateFaireInventoryLocation(
        request: InternalFindOrCreateFaireInventoryLocationRequest,
    ): InternalFindOrCreateFaireInventoryLocationResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            CatalogsInventoryRPCServiceClient::InternalFindOrCreateFaireInventoryLocation,
            request,
        )

        val brandToken = requireRequestNotNullOrBlank(request.brandToken) { "brandToken" }
            .toValidatedToken<BRAND>()
        if (
            faireShippingOriginMissing ||
            !injector.getInstance(Settings::class.java).get(brandToken, ENABLE_FBF_MULTI_LOCATION_261026)
        ) {
            return InternalFindOrCreateFaireInventoryLocationResponse()
        }
        val faireLocation = serviceEventFixture.getInventoryLocations(brandToken)
            .firstOrNull { it.managedBy == InventoryLocationManagedBy.FAIRE }
            ?: serviceEventFixture.createFaireInventoryLocation(brandToken)

        return InternalFindOrCreateFaireInventoryLocationResponse(
            inventoryLocationToken = faireLocation.token.id,
        )
    }
}
