package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.isValidTokenOf
import com.faire.common.toToken
import com.faire.core.gson.GsonField
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.retrofit.safeExecute
import com.faire.core.retrofit.safeExecuteOrThrowBasedOnFailure
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.service.FulfillmentCreatePrepackProductRequest
import com.faire.shipping.fulfillment.service.FulfillmentCreateProductRequest
import com.faire.shipping.fulfillment.service.FulfillmentPrepackProductResponse
import com.faire.shipping.fulfillment.service.FulfillmentProductOptionResponse
import com.faire.shipping.fulfillment.service.FulfillmentProductResponse
import com.faire.shipping.fulfillment.service.FulfillmentSearchProductsResponse
import com.faire.shipping.fulfillment.service.FulfillmentSearchQuery
import com.faire.shipping.fulfillment.service.FulfillmentUpdateProductOption
import com.faire.shipping.fulfillment.service.FulfillmentUpdateProductRequest
import com.faire.shipping.fulfillment.service.FulfillmentVendorClientException
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.vendor.shipbob.ForShipbob
import com.faire.vendor.shipbob.ShipbobServiceApi
import com.faire.vendor.shipbob.models.ShipbobDeactivateVariant
import com.faire.vendor.shipbob.models.ShipbobDeactivateVariant.Companion.STATUS_ID_ACTIVE
import com.faire.vendor.shipbob.models.ShipbobDeactivateVariant.Companion.STATUS_ID_INACTIVE
import com.faire.vendor.shipbob.models.ShipbobDeactivateVariantRequest
import com.faire.vendor.shipbob.models.ShipbobProductResponse
import com.faire.vendor.shipbob.models.ShipbobProductVariantResponse
import com.faire.vendor.shipbob.models.ShipbobReturnPreferences
import com.faire.vendor.shipbob.models.ShipbobReturnPreferences.Companion.QUARANTINE_PRIMARY_ACTION_ID
import com.faire.vendor.shipbob.models.ShipbobUpdateProductRequest
import com.faire.vendor.shipbob.models.ShipbobUpdateProductResponse
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.util.Date

private val logger = Logger.getLogger(ProductArea.SHIPBOB)

@Singleton
@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobProductClient @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val shipbobServiceApi: ShipbobServiceApi,
    private val shipbobAuthorizationResolver: ShipbobAuthorizationResolver,
    private val productRequestFactory: ShipbobProductRequestFactory,
    @ForShipbob private val gson: Gson,
) {
    fun createProduct(
        brandToken: Token<BRAND>,
        product: FulfillmentCreateProductRequest,
        authorization: String,
    ): FulfillmentProductResponse {
        val response = shipbobServiceApi.createProduct(
            authorization = authorization,
            request = productRequestFactory.buildCreateProductRequest(
                brandToken = brandToken,
                product = product,
            ),
        ).safeExecuteOrThrowFulfillmentError(gson)

        // If any of the product options have testers, we need to create a separate ShipBob product for them.
        if (product.options.any { it.hasTesters }) {
            shipbobServiceApi.createProduct(
                authorization = authorization,
                request = productRequestFactory.buildTesterProductRequest(
                    brandToken = brandToken,
                    product = product,
                ),
            ).safeExecuteOrThrowFulfillmentError(gson)
        }

        return buildFulfillmentProductResponse(
            vendorId = response.id.toString(),
            name = response.name,
            variants = response.variants,
            createdAt = response.createdOn,
            updatedAt = response.updatedOn,
        )
    }

    fun createPrepackProduct(
        brandToken: Token<BRAND>,
        prepack: FulfillmentCreatePrepackProductRequest,
        authorization: String,
    ): FulfillmentPrepackProductResponse {
        val response = shipbobServiceApi.createProduct(
            authorization = authorization,
            request = productRequestFactory.buildCreatePrepackProductRequest(
                brandToken = brandToken,
                prepack = prepack,
            ),
        ).safeExecuteOrThrowFulfillmentError(gson)

        val variant = response.variants.singleOrNull()
            ?: throw FulfillmentVendorClientException.Unknown(
                "Expected single variant in ShipBob prepack product response for ${prepack.vendorMatchToken}, " +
                    "got ${response.variants.size}",
            )

        return FulfillmentPrepackProductResponse(
            vendorMatchToken = prepack.vendorMatchToken,
            vendorProductId = response.id.toString(),
            vendorInventoryId = variant.inventory.inventoryId.toString(),
            name = response.name,
            sku = variant.sku ?: ShipbobPrepackProductResolver.buildPrepackSku(prepack.vendorMatchToken),
            createdAt = DateTime(response.createdOn),
            updatedAt = DateTime(response.updatedOn),
        )
    }

    fun updateProduct(
        brandToken: Token<BRAND>,
        product: FulfillmentUpdateProductRequest,
        authorization: String,
    ): FulfillmentProductResponse {
        val response = executeUpdateProduct(
            authorization = authorization,
            request = productRequestFactory.buildUpdateProductRequest(
                brandToken = brandToken,
                product = product,
            ),
        )

        return buildFulfillmentProductResponse(
            vendorId = response.id.toString(),
            name = response.name,
            variants = response.variants,
            createdAt = response.createdOn,
            updatedAt = response.updatedOn,
        )
    }

    fun deactivateVariant(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        optionName: String?,
        brandCode: String?,
    ) {
        // Primary read: a null match terminates this path without retry, so we can't tolerate
        // replica lag in the read-after-write window right after vendor sync writes the mapping.
        val (shipbobProductId, shipbobVariantId) = transactor.callPrimaryReadOnly { session ->
            val productId = FulfillmentProductVendorMatchesQueries.findVendorProductIdByTokenAndVendor(
                session = session,
                productToken = productToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
            val variantId = FulfillmentProductVendorMatchesQueries.findVendorIdsByProductOptionTokensAndVendor(
                session = session,
                productOptionTokens = setOf(productOptionToken),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )[productOptionToken]
            productId to variantId
        }

        if (shipbobProductId == null || shipbobVariantId == null) {
            logger.info(
                message = "Skipping ShipBob deactivate - no vendor match",
                metadata = mapOf(
                    "brandToken" to brandToken,
                    "productToken" to productToken,
                    "productOptionToken" to productOptionToken,
                ),
            )
            return
        }

        val authorization = shipbobAuthorizationResolver.forBrand(brandToken)
        val deletedVariantName = listOfNotNull("deleted", optionName, brandCode, productOptionToken.id).joinToString(" | ")

        try {
            patchVariant(authorization, shipbobProductId, shipbobVariantId, STATUS_ID_INACTIVE, deletedVariantName)
        } catch (e: FulfillmentVendorClientException.VariantHasInventory) {
            patchVariant(authorization, shipbobProductId, shipbobVariantId, STATUS_ID_ACTIVE, deletedVariantName)
            throw e
        }
    }

    private fun patchVariant(
        authorization: String,
        shipbobProductId: String,
        shipbobVariantId: String,
        statusId: Int,
        name: String,
    ) {
        shipbobServiceApi.deactivateVariants(
            authorization = authorization,
            vendorProductId = shipbobProductId,
            request = ShipbobDeactivateVariantRequest(
                id = shipbobProductId.toLong(),
                variants = listOf(
                    ShipbobDeactivateVariant(
                        id = shipbobVariantId.toLong(),
                        statusId = statusId,
                        name = name,
                    ),
                ),
            ),
        ).safeExecuteOrThrowFulfillmentError(gson)
    }

    fun searchProducts(
        query: FulfillmentSearchQuery?,
        cursor: String?,
        authorization: String,
    ): FulfillmentSearchProductsResponse {
        val response = shipbobServiceApi.listProducts(
            authorization = authorization,
            sku = query?.sku,
            cursor = cursor,
        ).safeExecuteOrThrowBasedOnFailure { error(it) }
        val nextCursor = response.next?.extractCursorParam()

        return FulfillmentSearchProductsResponse(
            products = response.items.map { product ->
                buildFulfillmentProductResponse(
                    vendorId = product.id.toString(),
                    name = product.name,
                    variants = product.variants,
                    createdAt = product.createdOn,
                    updatedAt = product.updatedOn,
                )
            },
            cursor = nextCursor,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
        )
    }

    fun syncTesterProductIfNeeded(
        authorization: String,
        brandToken: Token<BRAND>,
        product: FulfillmentUpdateProductRequest,
    ) {
        val testerOptions = product.options.filter { it.hasTesters }
        if (testerOptions.isEmpty()) {
            return
        }

        val holdingProductByOption = findProductsHoldingTesterVariants(authorization, testerOptions)
        if (holdingProductByOption.isEmpty()) {
            createTesterProduct(authorization, brandToken, product)
            return
        }

        planTesterProductUpdates(testerOptions, holdingProductByOption).forEach { update ->
            executeUpdateProduct(
                authorization = authorization,
                request = productRequestFactory.buildTesterUpdateProductRequest(
                    brandToken = brandToken,
                    product = product,
                    existingTesterProduct = update.existingProduct,
                    testerOptions = update.options,
                ),
            )
        }
    }

    private fun findProductsHoldingTesterVariants(
        authorization: String,
        testerOptions: List<FulfillmentUpdateProductOption>,
    ): Map<FulfillmentUpdateProductOption, ShipbobProductResponse> {
        return testerOptions.mapNotNull { option ->
            findProductHoldingTesterVariant(authorization, option)?.let { holdingProduct -> option to holdingProduct }
        }.toMap()
    }

    private fun findProductHoldingTesterVariant(
        authorization: String,
        option: FulfillmentUpdateProductOption,
    ): ShipbobProductResponse? {
        val testerSku = ShipbobTesterNameResolver.buildTesterSku(option.productOptionToken)
        val response = shipbobServiceApi.listProducts(
            authorization = authorization,
            sku = testerSku,
        ).safeExecuteOrThrowFulfillmentError(gson)

        return response.items.firstOrNull { shipbobProduct ->
            shipbobProduct.variants.any { it.sku == testerSku }
        }
    }

    private fun planTesterProductUpdates(
        testerOptions: List<FulfillmentUpdateProductOption>,
        holdingProductByOption: Map<FulfillmentUpdateProductOption, ShipbobProductResponse>,
    ): List<TesterProductUpdate> {
        val updatesPerHoldingProduct = holdingProductByOption.entries
            .groupBy { (_, holdingProduct) -> holdingProduct.id }
            .values
            .map { entries ->
                TesterProductUpdate(
                    existingProduct = entries.first().value,
                    options = entries.map { it.key },
                )
            }
        val optionsWithoutTesterVariant = testerOptions - holdingProductByOption.keys

        return updatesPerHoldingProduct.mapIndexed { index, update ->
            if (index == 0) {
                update.copy(options = update.options + optionsWithoutTesterVariant)
            } else {
                update
            }
        }
    }

    private fun createTesterProduct(
        authorization: String,
        brandToken: Token<BRAND>,
        product: FulfillmentUpdateProductRequest,
    ) {
        try {
            shipbobServiceApi.createProduct(
                authorization = authorization,
                request = productRequestFactory.buildTesterProductRequest(
                    brandToken = brandToken,
                    product = product,
                ),
            ).safeExecuteOrThrowFulfillmentError(gson)
        } catch (e: FulfillmentVendorClientException.ProductAlreadyExists) {
            logger.warn(
                message = "Tester product create hit existing SKUs the lookup did not find " +
                    "(likely ShipBob search lag or a concurrent sync), skipping tester sync until the next update",
                metadata = mapOf(
                    "brandToken" to brandToken,
                    "productToken" to product.productToken,
                    "existingSkus" to e.existingSkus,
                ),
            )
        }
    }

    private fun buildFulfillmentProductResponse(
        vendorId: String,
        name: String,
        variants: List<ShipbobProductVariantResponse>,
        createdAt: Date,
        updatedAt: Date,
    ): FulfillmentProductResponse {
        return FulfillmentProductResponse(
            vendorId = vendorId,
            name = name,
            options = variants.mapNotNull { variant ->
                // SKU was set to product option token during creation, but double check for safety
                val productOptionToken = if (variant.sku.isValidTokenOf(PRODUCT_OPTION)) {
                    variant.sku!!.toToken<PRODUCT_OPTION>()
                } else {
                    return@mapNotNull null
                }

                FulfillmentProductOptionResponse(
                    id = variant.id,
                    name = variant.name,
                    productOptionToken = productOptionToken,
                    vendorInventoryId = variant.inventory.inventoryId.toString(),
                    vendorOnHandQuantity = variant.inventory.onHandQty,
                    gtin = variant.gtin,
                    sku = variant.sku,
                    createdAt = DateTime(variant.createdOn),
                    updatedAt = DateTime(variant.updatedOn),
                )
            },
            createdAt = DateTime(createdAt),
            updatedAt = DateTime(updatedAt),
        )
    }

    private fun executeUpdateProduct(
        authorization: String,
        request: ShipbobUpdateProductRequest,
    ): ShipbobUpdateProductResponse {
        val initialResult = shipbobServiceApi.updateProduct(
            authorization = authorization,
            vendorProductId = request.id.toString(),
            request = request,
        ).safeExecute()
        if (initialResult.isSuccess()) {
            return initialResult.success!!
        }

        if (ShipbobRetrofitErrors.isLotProductRestockReturnPreferencesError(initialResult, gson)) {
            logger.info(
                message = "Retrying ShipBob product PATCH with quarantine return preferences after lot-product restock validation error",
                metadata = mapOf("shipbobProductId" to request.id),
            )
            val retryRequest = request.withQuarantineReturnPreferencesOnAllVariants()
            val retryResult = shipbobServiceApi.updateProduct(
                authorization = authorization,
                vendorProductId = request.id.toString(),
                request = retryRequest,
            ).safeExecute()
            return retryResult.getOrThrowFulfillmentError(gson)
        }

        return initialResult.getOrThrowFulfillmentError(gson)
    }

    private fun ShipbobUpdateProductRequest.withQuarantineReturnPreferencesOnAllVariants(): ShipbobUpdateProductRequest {
        val quarantineReturnPreferences = ShipbobReturnPreferences(
            primaryActionId = QUARANTINE_PRIMARY_ACTION_ID,
            backupActionId = GsonField.Null,
        )
        return copy(
            variants = variants.map { variant ->
                variant.copy(returnPreferences = quarantineReturnPreferences)
            },
        )
    }

    private data class TesterProductUpdate(
        val existingProduct: ShipbobProductResponse,
        val options: List<FulfillmentUpdateProductOption>,
    )
}
