package com.faire.catalogs.inventory.endpoint

import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.actions.definitions.inventory.UpdateProductInventoryMigratingAction
import com.faire.catalogs.inventory.api.ProductInventoryManager
import com.faire.catalogs.proto.inventory.CatalogsMigratingInventoryApiRPCServiceUpdateProductInventoryBlockingServer
import com.faire.catalogs.proto.inventory.UpdateInventoryRequestEnvelope
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.Transactor
import com.faire.product.EnhancedProductFetcher
import com.faire.product.ProductCreationSourceTracker
import com.faire.product.ProductInformationEnhancer
import com.faire.product.ProductOwnershipChecker
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.UpdateInventoryRequest
import com.faire.proto.data.UpdateInventoryResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.PathParam
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.INVENTORY)
@OpenForTesting
internal class UpdateProductInventoryAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val productOwnershipChecker: ProductOwnershipChecker,
    private val productInventoryManager: ProductInventoryManager,
    private val productCreationSourceTracker: ProductCreationSourceTracker,
    private val transactor: Transactor,
    private val enhancedProductFetcherDataLoader: EnhancedProductFetcher.DataLoader,
    private val productInformationEnhancer: ProductInformationEnhancer,
) : WebAction,
    UpdateProductInventoryMigratingAction,
    CatalogsMigratingInventoryApiRPCServiceUpdateProductInventoryBlockingServer {
    @Post("/api/catalogs/product-inventory/{product_token}/update")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT])
    @LogResponse
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @LogRequest
    override fun updateProductInventory(
        @PathParam("product_token") productToken: String,
        @RequestBody request: UpdateInventoryRequest,
    ): UpdateInventoryResponse {
        val sessionData = sessionDataProvider.getOrThrow()

        productOwnershipChecker.checkProductOwner(sessionData, productToken.toToken())

        requireRequest(request.quantities.isEmpty() || request.updatesByToken.isEmpty()) {
            "Expected only one of quantities or updatesByToken to be set"
        }

        val availableQuantities = request.quantities
            .mapKeys { it.key.toToken<PRODUCT_OPTION>() }
            .mapValues { InventoryQuantity.fromNullableLong(it.value) } +
            request.updatesByToken
                .mapKeys { it.key.toToken<PRODUCT_OPTION>() }
                .mapValues { InventoryQuantity.fromNullableLong(it.value.newQuantity) }

        val onHandQuantities = request.onHandUpdatesByToken
            .mapKeys { it.key.toToken<PRODUCT_OPTION>() }
            .mapValues { InventoryQuantity.fromNullableLong(it.value.newQuantity) }
        val changeSource = request.changedWith?.let { productCreationSourceTracker.getSourceForCurrentUserWith(it) }

        InventoryQuantityUpdateValidator.requireNotBothAvailableAndOnHandSet(availableQuantities, onHandQuantities)

        val typedProductToken = productToken.toToken<PRODUCT>()
        if (onHandQuantities.isNotEmpty()) {
            productInventoryManager.updateOnHandInventory(typedProductToken, onHandQuantities, changeSource)
        } else {
            productInventoryManager.updateAvailableInventory(typedProductToken, availableQuantities, changeSource)
        }

        val product = transactor.callPrimaryReadOnly { session ->
            val productContext = requireNotNull(
                enhancedProductFetcherDataLoader.fetchProductContext(
                    session = session,
                    productToken = typedProductToken,
                    localeKey = null,
                ),
            ) { "Product not found: $typedProductToken" }
            val enhanced = productInformationEnhancer.enhanceProductWithTranslationOverrides(
                session = session,
                product = productContext.product,
            )
            val optionsWithQuantities = enhanced.options.map { option ->
                val quantities = productContext.productOptionInventoryQuantities[option.token]
                val availableUnits = quantities?.availableQuantity?.quantity
                option.copy(availableUnits = availableUnits)
            }
            enhanced.copy(options = optionsWithQuantities)
        }

        return UpdateInventoryResponse(product = product)
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @LogRequest
    override fun UpdateProductInventory(request: UpdateInventoryRequestEnvelope): UpdateInventoryResponse {
        return updateProductInventory(
            productToken = requireRequestNotNull(request.productToken) { "productToken" },
            request = requireRequestNotNull(request.request) { "request" },
        )
    }
}
