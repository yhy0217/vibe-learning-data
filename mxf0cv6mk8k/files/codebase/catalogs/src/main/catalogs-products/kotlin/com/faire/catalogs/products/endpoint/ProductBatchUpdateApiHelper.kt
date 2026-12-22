package com.faire.catalogs.products.endpoint

import com.faire.api.ApiException
import com.faire.api.BadRequestException
import com.faire.api.requireRequest
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.brand_product_tags.service.BrandProductTagManager
import com.faire.catalogs.products.jobs.ProductBatchUpdateItemJob
import com.faire.catalogs.products.service.ProductBatchUpdateFailureClassifier
import com.faire.catalogs.products.service.ProductGeoRestrictionsRequestValidator
import com.faire.catalogs.products.service.ProductTaxonomyTypeSourceConfirmer
import com.faire.catalogs.products.service.ProductUpdateConverter.toValidatedProductUpdate
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.external.DbBatchOperation
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSourceTracker
import com.faire.product.ProductOwnershipChecker
import com.faire.proto.data.Product
import com.faire.proto.product.SubmitProductBatchUpdateRequest
import com.faire.proto.product.SubmitProductBatchUpdateResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Checks that all products belong to the authorized brand before validating geo patches, so the
 * editor gets row-specific validation details only for products that brand owns.
 *
 * An invalid geo patch rejects the entire save before any batch operation or item job is created.
 * The response is a 400 with field `geoRestrictions` and message
 * `Geo restrictions update failed: <productToken>: <reason>` so the editor can identify the bad row.
 * If an item job instead fails to write the restrictions, its per-product result uses the same prefix.
 */
@Singleton
@TagProductArea(ProductArea.BULK_ACTIONS)
internal class ProductBatchUpdateApiHelper @Inject constructor(
    private val transactor: Transactor,
    private val dbBatchOperationFactory: DbBatchOperation.Factory,
    private val jobPublisher: JobPublisher,
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
    private val productCreationSourceTracker: ProductCreationSourceTracker,
    private val productOwnershipChecker: ProductOwnershipChecker,
    private val brandProductTagManager: BrandProductTagManager,
    private val sessionDataProvider: SessionDataProvider,
) {
    fun submitBatchProductUpdate(
        brandToken: Token<BRAND>,
        request: SubmitProductBatchUpdateRequest,
    ): SubmitProductBatchUpdateResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        sessionData.checkEmployeeOrUserOf(brandToken)
        val userToken = sessionData.userToken!!

        validateRequest(brandToken, request)

        val localeKey = brandCatalogLocaleKeyProvider.getDefaultLocaleKey(brandToken)

        val productCreationSource = productCreationSourceTracker.getSourceForCurrentUserWith(
            // need a fallback here, but this should always be set
            request.createdWith ?: Product.CreatedWith.BULK_PRODUCT_EDITOR,
        )

        val batchOperationToken = transactor.callPrimary { session ->
            ProductTaxonomyTypeSourceConfirmer.confirmInferredTaxonomyTypes(session, request.products.map { it.token!!.toToken() })
            dbBatchOperationFactory.create(
                session = session,
                userToken = userToken,
                itemTokens = request.products.mapToSet { it.token!! },
            ).token
        }

        ensureBrandProductTagsExistForBatchUpdate(brandToken, request.products)

        jobPublisher.publishInBatch(
            request.products.map { productsWithPatchFields ->
                ProductBatchUpdateItemJob(
                    batchOperationToken = batchOperationToken,
                    validatedProductUpdate = productsWithPatchFields.toValidatedProductUpdate(
                        productToken = productsWithPatchFields.token!!.toToken(),
                    ),
                    localeKey = localeKey,
                    productCreationSource = productCreationSource,
                )
            },
        )

        return SubmitProductBatchUpdateResponse(batchOperationToken = batchOperationToken.id)
    }

    private fun ensureBrandProductTagsExistForBatchUpdate(
        brandToken: Token<BRAND>,
        products: List<SubmitProductBatchUpdateRequest.ProductUpdate>,
    ) {
        val tagNames = products
            .asSequence()
            .filter { it.patchProductTags == true }
            .flatMap { it.productTags.asSequence() }
            .mapNotNullToSet { it.name }

        if (tagNames.isNotEmpty()) {
            brandProductTagManager.ensureBrandProductTagsExist(
                brandToken = brandToken,
                tagNames = tagNames,
            )
        }
    }

    private fun validateRequest(
        brandToken: Token<BRAND>,
        request: SubmitProductBatchUpdateRequest,
    ) {
        // request must have products
        requireRequest(request.products.isNotEmpty()) { "Batch update requires products" }

        // products must belong to brand
        requireRequest(
            productOwnershipChecker.areProductsOwnedByBrand(
                brandToken = brandToken,
                productTokens = request.products.map { it.token!!.toToken() },
            ),
        ) { "Invalid products in batch update" }

        for (product in request.products.filter { it.options.isNotEmpty() }) {
            // all options must belong to the product
            requireRequest(
                productOwnershipChecker.optionsBelongToProduct(
                    productToken = product.token!!.toToken(),
                    productOptionTokens = product.options.mapToSet { it.token!!.toToken() },
                ),
            ) { "Invalid product options in batch update" }
        }

        for (product in request.products) {
            if (product.patchGeoRestrictions == true) {
                try {
                    ProductGeoRestrictionsRequestValidator.validate(product.geoRestrictions)
                } catch (ex: BadRequestException) {
                    val reason = ex.message ?: "bad request"
                    throw ApiException.badRequest(
                        message = ProductBatchUpdateFailureClassifier.geoRestrictionsMessage("${product.token}: $reason"),
                        fieldName = "geoRestrictions",
                    )
                }
            }
        }
    }
}
