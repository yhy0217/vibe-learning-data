// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.api

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.actions.definitions.client.CatalogsServiceMigratingBulkProductEditorApisClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.localization.StringTranslator
import com.faire.product.ForBulkUpdateProductLifecycleState
import com.faire.proto.data.Product
import com.faire.proto.data.UpdateBrandProductRequest
import com.faire.proto.product.BrandProductUpdate
import com.faire.service.ServiceException
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService

@Singleton
internal class BulkUpdateProductLifecycleStateHelper @Inject constructor(
    private val catalogsServiceMigratingBulkProductEditorApisClient: CatalogsServiceMigratingBulkProductEditorApisClient,
    private val stringTranslator: StringTranslator,
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
    @ForBulkUpdateProductLifecycleState private val executorService: ExecutorService,
) {
    fun bulkUpdateProductLifecycleState(
        brandToken: Token<BRAND>,
        productTokens: Collection<Token<PRODUCT>>,
        productState: Product.LifecycleState,
    ): Map<Token<PRODUCT>, String> {
        val futures = productTokens.map { productToken ->
            executorService.submit(
                Callable {
                    updateProductLifecycleStateForSingleProduct(
                        brandToken = brandToken,
                        productToken = productToken,
                        productState = productState,
                    )
                },
            )
        }

        // using a sequence here removes parallelism
        val updateResults = futures.map { it.get() }

        return updateResults
            .asSequence()
            .filter { it is UpdateResult.Error }
            .associate { updateResult ->
                updateResult as UpdateResult.Error
                updateResult.productToken to updateResult.errorMessage
            }
    }

    private fun updateProductLifecycleStateForSingleProduct(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productState: Product.LifecycleState,
    ): UpdateResult {
        return try {
            val updatedProduct = catalogsServiceMigratingBulkProductEditorApisClient.updateBrandProductUpdate(
                UpdateBrandProductRequest(
                    product = BrandProductUpdate(
                        token = productToken.id,
                        brandToken = brandToken.id,
                        lifecycleState = productState,
                        updateMask = FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::lifecycleState).build(),
                    ),
                ),
            ).product!!
            if (updatedProduct.lifecycleState != productState) {
                UpdateResult.Error(
                    productToken = productToken,
                    errorMessage = "Unable to publish this product due to errors, please go to the product page for details.",
                )
            } else {
                UpdateResult.Success
            }
        } catch (exception: ServiceException) {
            UpdateResult.Error(
                productToken = productToken,
                errorMessage = exception.localizedMessage!!.let {
                    stringTranslator.get(it.localizationKey, *it.formatArgs)
                },
            )
        } catch (exception: Exception) {
            val localeKey = brandCatalogLocaleKeyProvider.getDefaultLocaleKey(brandToken)
            val activateDeletedMessage = stringTranslator.get(localeKey, "product_manager.errors.activate_deleted")
            val activateNoImagesMessage = stringTranslator.get(localeKey, "product_manager.errors.activate_no_images")

            when (exception.message) {
                activateDeletedMessage -> UpdateResult.Error(
                    productToken = productToken,
                    errorMessage = "Cannot make a SOFT_DELETED product $productState",
                )
                activateNoImagesMessage -> UpdateResult.Error(
                    productToken = productToken,
                    errorMessage = "A published product needs at least one product image",
                )
                else -> UpdateResult.Error(
                    productToken = productToken,
                    errorMessage = exception.message ?: "Missing exception message",
                )
            }
        }
    }

    private sealed interface UpdateResult {
        data object Success : UpdateResult

        data class Error(
            val productToken: Token<PRODUCT>,
            val errorMessage: String,
        ) : UpdateResult
    }
}
