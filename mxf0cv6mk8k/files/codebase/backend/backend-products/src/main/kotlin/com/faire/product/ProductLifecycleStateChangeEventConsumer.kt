// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.brand.BrandStateManager
import com.faire.brands.proto.BrandsRPCServiceOnboardingMigratingApisServiceClient
import com.faire.brands.proto.RecordCatalogBuilderRequest
import com.faire.catalogs.products.ProductLifecycleStateChangeEvent
import com.faire.core.event.SingleEventConsumer
import com.faire.core.http.safeExecute
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
internal class ProductLifecycleStateChangeEventConsumer @Inject constructor(
    private val brandStateManager: BrandStateManager,
    private val transactor: Transactor,
    private val brandsRPCServiceOnboardingMigratingApisServiceClient: BrandsRPCServiceOnboardingMigratingApisServiceClient,
    private val backendProductEventConsumer: BackendProductEventConsumer,
) : SingleEventConsumer<ProductLifecycleStateChangeEvent> {
    override fun consume(event: ProductLifecycleStateChangeEvent) {
        // Sync DbBackendProduct first so the count read below sees the just-published product.
        val productEventJson = event.productEventJson
        if (productEventJson != null) {
            backendProductEventConsumer.consumeSingleEventJson(productEventJson)
        }

        val currentSessionData = event.actionUserContext.currentSessionData?.let { sessionData ->
            BrandStateManager.ActionUserContext.SessionData(
                userToken = sessionData.userToken,
                impersonatorUserToken = sessionData.impersonatorUserToken,
                editingAsBrandToken = sessionData.editingAsBrandToken,
            )
        }

        val isValidBrandStateTransition = transactor.callPrimary { session ->
            brandStateManager.onProductLifecycleUpdate(
                session = session,
                brandToken = event.brandToken,
                isCustomProduct = event.isCustomProduct,
                newState = event.lifecycleState,
                actionUserContext = BrandStateManager.ActionUserContext(
                    productCreatedSourceUserToken = event.actionUserContext.productCreatedSourceUserToken,
                    currentSessionData = currentSessionData,
                ),
            )
        }

        if (isValidBrandStateTransition) {
            val userToken = currentSessionData?.let { it.impersonatorUserToken ?: it.userToken }
                ?: return
            brandsRPCServiceOnboardingMigratingApisServiceClient.RecordCatalogBuilder().safeExecute(
                request = RecordCatalogBuilderRequest(
                    brandToken = event.brandToken.id,
                    userToken = userToken.id,
                ),
            ) { _, e -> throw e }
        }
    }
}
