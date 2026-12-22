package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.isValidTokenOf
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.retrofit.safeExecuteOrThrowBasedOnFailure
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient.Companion.PAGE_SIZE_DEFAULT
import com.faire.shipping.fulfillment.service.InventoryItem
import com.faire.shipping.fulfillment.service.VendorBundle
import com.faire.shipping.fulfillment.service.VendorBundleComponent
import com.faire.shipping.fulfillment.service.VendorProductMeasurement
import com.faire.shipping.fulfillment.service.shipbob.ShipbobTesterNameResolver.TESTER_SKU_PREFIX
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.vendor.shipbob.ForShipbob
import com.faire.vendor.shipbob.ShipbobServiceApi
import com.faire.vendor.shipbob.models.ShipbobBundleVariant
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val BUNDLE_PRODUCTS_PAGE_SIZE = 250
private const val BUNDLE_PRODUCT_TYPE_ID = 2

private val logger = Logger.getLogger(ProductArea.SHIPBOB)

@Singleton
@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobVendorInventoryFetcher @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val shipbobServiceApi: ShipbobServiceApi,
    private val shipbobAuthorizationResolver: ShipbobAuthorizationResolver,
    @ForShipbob private val gson: Gson,
) {
    fun fetchVendorInventory(
        brandToken: Token<BRAND>,
        pageSize: Int,
        block: (List<InventoryItem>) -> Unit,
    ) {
        val authorization = shipbobAuthorizationResolver.forBrand(brandToken)

        var cursor: String? = null
        do {
            val response = shipbobServiceApi.getInventoryLevels(
                authorization = authorization,
                pageSize = pageSize,
                cursor = cursor,
                isActive = true,
            ).safeExecuteOrThrowBasedOnFailure { error(it) }

            val items = response.items.map { item ->
                InventoryItem(
                    vendorInventoryId = item.inventoryId.toString(),
                    sku = item.sku,
                    onHandQuantity = item.totalOnHandQuantity.toLong(),
                    committedQuantity = item.totalCommittedQuantity.toLong(),
                    fulfillableQuantity = item.totalFulfillableQuantity?.toLong(),
                    exceptionQuantity = item.totalExceptionQuantity?.toLong(),
                )
            }.filter { it.sku?.startsWith(TESTER_SKU_PREFIX) != true }

            block(items)

            cursor = response.next?.extractCursorParam()
        } while (cursor != null)
    }

    fun fetchVendorInventoryByIds(brandToken: Token<BRAND>, inventoryIds: List<String>): List<InventoryItem> {
        require(inventoryIds.size <= PAGE_SIZE_DEFAULT) {
            "Shipbob accepts at most $PAGE_SIZE_DEFAULT inventoryids on their endpoint. ${inventoryIds.size} provided."
        }
        val authorization = shipbobAuthorizationResolver.forBrand(brandToken)
        return fetchVendorInventoryByIds(authorization, inventoryIds)
    }

    fun fetchVendorProductMeasurements(
        brandToken: Token<BRAND>,
        updatedSince: String?,
        pageSize: Int,
        block: (List<VendorProductMeasurement>) -> Unit,
    ) {
        val authorization = shipbobAuthorizationResolver.forBrand(brandToken)

        val variantCountByRawUnits = mutableMapOf<String, Int>()
        var cursor: String? = null
        do {
            val response = shipbobServiceApi.listProducts(
                authorization = authorization,
                pageSize = pageSize,
                cursor = cursor,
                lastUpdatedTimestamp = updatedSince,
            ).safeExecuteOrThrowFulfillmentError(gson)

            val measurements = response.items
                .flatMap { it.variants }
                .map { variant ->
                    val rawUnits = "source=${variant.dimension?.source}, " +
                        "lengthUnit=${variant.dimension?.unit}, weightUnit=${variant.weight?.unit}"
                    variantCountByRawUnits.merge(rawUnits, 1, Int::plus)
                    VendorProductMeasurement(
                        vendorInventoryId = variant.inventory.inventoryId.toString(),
                        sku = variant.sku,
                        caseMeasurements = ShipbobCaseMeasurementsMapper.map(
                            sku = variant.sku,
                            dimension = variant.dimension,
                            weight = variant.weight,
                        ),
                    )
                }

            block(measurements)

            cursor = response.next?.extractCursorParam()
        } while (cursor != null)

        logger.info(
            message = "ShipBob variant measurement sources and units",
            metadata = CustomLogDetails.metadata(
                "brandToken" to brandToken.id,
                "variantCountByRawUnits" to variantCountByRawUnits.toString(),
            ),
        )
    }

    fun fetchBundleVendorInventoryIds(brandToken: Token<BRAND>): Set<String> {
        val authorization = shipbobAuthorizationResolver.forBrand(brandToken)

        val bundleInventoryIds = mutableSetOf<String>()
        var cursor: String? = null
        do {
            val response = shipbobServiceApi.listBundleProducts(
                authorization = authorization,
                productTypeId = BUNDLE_PRODUCT_TYPE_ID,
                pageSize = BUNDLE_PRODUCTS_PAGE_SIZE,
                cursor = cursor,
            ).safeExecuteOrThrowFulfillmentError(gson)

            for (product in response.items) {
                for (variant in product.variants) {
                    bundleInventoryIds.add(variant.inventory.inventoryId.toString())
                }
            }

            cursor = response.next?.extractCursorParam()
        } while (cursor != null)

        return bundleInventoryIds
    }

    fun fetchBundleComponentInventory(brandToken: Token<BRAND>): List<VendorBundle> {
        val authorization = shipbobAuthorizationResolver.forBrand(brandToken)

        val bundleVariants = listBundleVariantsWithComponents(authorization)
        if (bundleVariants.isEmpty()) {
            return listOf()
        }

        val inventoryIdBySku = resolveComponentInventoryIds(authorization, bundleVariants)
        val onHandByInventoryId = fetchOnHandByInventoryId(authorization, inventoryIdBySku.values.toSet())

        return bundleVariants.map { variant ->
            VendorBundle(
                bundleVendorInventoryId = variant.inventory.inventoryId.toString(),
                bundleVendorSku = variant.sku,
                components = variant.bundleDefinition.orEmpty().map { component ->
                    val inventoryId = component.variantSku?.let { inventoryIdBySku[it] }
                    if (inventoryId == null) {
                        logger.warn(
                            message = "Could not resolve bundle component inventory; treating its on-hand as 0",
                            metadata = mapOf(
                                "bundleVendorSku" to (variant.sku ?: "null"),
                                "componentVendorSku" to (component.variantSku ?: "null"),
                            ),
                        )
                    }
                    VendorBundleComponent(
                        quantityPerBundle = component.quantity,
                        onHandQuantity = inventoryId?.let { onHandByInventoryId[it] } ?: 0L,
                        vendorSku = component.variantSku,
                    )
                },
            )
        }
    }

    private fun fetchVendorInventoryByIds(authorization: String, inventoryIds: List<String>): List<InventoryItem> {
        val response = shipbobServiceApi.getInventoryLevels(
            authorization = authorization,
            pageSize = inventoryIds.size,
            cursor = null,
            inventoryIds = inventoryIds.joinToString(","),
            isActive = true,
        ).safeExecuteOrThrowBasedOnFailure { error(it) }
        val items = response.items.map { item ->
            InventoryItem(
                vendorInventoryId = item.inventoryId.toString(),
                sku = item.sku,
                onHandQuantity = item.totalOnHandQuantity.toLong(),
                committedQuantity = item.totalCommittedQuantity.toLong(),
                fulfillableQuantity = item.totalFulfillableQuantity?.toLong(),
                exceptionQuantity = item.totalExceptionQuantity?.toLong(),
            )
        }.filter { it.sku?.startsWith(TESTER_SKU_PREFIX) != true }
        return items
    }

    private fun listBundleVariantsWithComponents(authorization: String): List<ShipbobBundleVariant> {
        val bundleVariants = mutableListOf<ShipbobBundleVariant>()
        var cursor: String? = null
        do {
            val response = shipbobServiceApi.listBundleProducts(
                authorization = authorization,
                productTypeId = BUNDLE_PRODUCT_TYPE_ID,
                pageSize = BUNDLE_PRODUCTS_PAGE_SIZE,
                cursor = cursor,
            ).safeExecuteOrThrowFulfillmentError(gson)

            response.items.forEach { product ->
                bundleVariants.addAll(product.variants.filter { !it.bundleDefinition.isNullOrEmpty() })
            }

            cursor = response.next?.extractCursorParam()
        } while (cursor != null)

        return bundleVariants
    }

    private fun resolveComponentInventoryIds(
        authorization: String,
        bundleVariants: List<ShipbobBundleVariant>,
    ): Map<String, String> {
        val distinctSkus = bundleVariants.asSequence()
            .flatMap { it.bundleDefinition.orEmpty() }
            .mapNotNullToSet { it.variantSku }
        val (faireOptionSkus, otherSkus) = distinctSkus.partition { it.isValidTokenOf(PRODUCT_OPTION) }

        val inventoryIdBySku = mutableMapOf<String, String>()

        if (faireOptionSkus.isNotEmpty()) {
            val inventoryIdByOptionToken = transactor.callReplicaReadOnly { session ->
                FulfillmentProductVendorMatchesQueries.findVendorInventoryIdsByProductOptionTokensAndVendor(
                    session = session,
                    productOptionTokens = faireOptionSkus.mapToSet { it.toToken<PRODUCT_OPTION>() },
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                )
            }
            for (sku in faireOptionSkus) {
                val inventoryId = inventoryIdByOptionToken[sku.toToken<PRODUCT_OPTION>()]
                if (inventoryId != null) {
                    inventoryIdBySku[sku] = inventoryId
                }
            }
        }

        for (sku in otherSkus) {
            val inventoryId = lookupInventoryIdBySku(authorization, sku)
            if (inventoryId != null) {
                inventoryIdBySku[sku] = inventoryId
            }
        }

        return inventoryIdBySku
    }

    private fun lookupInventoryIdBySku(authorization: String, sku: String): String? {
        val response = shipbobServiceApi.listProducts(
            authorization = authorization,
            sku = sku,
        ).safeExecuteOrThrowFulfillmentError(gson)

        return response.items
            .asSequence()
            .flatMap { it.variants.asSequence() }
            .firstOrNull { it.sku == sku }
            ?.inventory
            ?.inventoryId
            ?.toString()
    }

    private fun fetchOnHandByInventoryId(authorization: String, inventoryIds: Set<String>): Map<String, Long> {
        if (inventoryIds.isEmpty()) {
            return mapOf()
        }
        return inventoryIds
            .asSequence()
            .chunked(PAGE_SIZE_DEFAULT)
            .flatMap { fetchVendorInventoryByIds(authorization, it) }
            .associate { it.vendorInventoryId to it.onHandQuantity }
    }
}
