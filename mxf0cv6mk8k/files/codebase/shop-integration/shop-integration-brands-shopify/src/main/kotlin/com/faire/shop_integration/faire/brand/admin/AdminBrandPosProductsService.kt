package com.faire.shop_integration.faire.brand.admin

import com.faire.common.mapToSet
import com.faire.core.Page
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.data.PaginationData
import com.faire.proto.measurements.Weight
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_INVENTORY_SYNC_BY_CASE_SIZING_250617
import com.faire.shop_integration.AdminPosProduct
import com.faire.shop_integration.AdminPosProductOption
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus.MATCHED
import com.faire.shop_integration.GetPosProductDetailsResponse
import com.faire.shop_integration.GetPosProductsResponse
import com.faire.shop_integration.IncludeLinkState
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.faire.brand.sync.inventory.SyncedPosLocationResolver
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.ShopifyProductCaseSizeResolver
import com.faire.shop_integration.syncpos.common.persistence.DbPosLocation
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.InventoryCountQueries
import com.faire.shop_integration.syncpos.common.persistence.PosLocationQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val EXTERNAL_OPTION_ID_CHUNK_SIZE = 50

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class AdminBrandPosProductsService @Inject internal constructor(
    private val transactor: Transactor,
    private val linkScoping: BrandLinkScoping,
    private val shopifyCaseSizeResolver: ShopifyProductCaseSizeResolver,
    private val settings: Settings,
) {
    fun getPosProductsPaginated(
        query: String?,
        oneBasedPageNumber: Int,
        pageSize: Int,
        onlyIncludeDeleted: Boolean,
        includeLinkState: IncludeLinkState,
    ): GetPosProductsResponse {
        return transactor.callReplicaReadOnly { session ->
            val posProductsPage = AdminBrandPosProductQueries.findPosProductsPaginated(
                session = session,
                posLinkId = linkScoping.posLinkId,
                brandLinkId = linkScoping.brandLinkId,
                query = query,
                onlyIncludeDeleted = onlyIncludeDeleted,
                pageNumber = oneBasedPageNumber - 1,
                pageSize = pageSize,
                linkState = includeLinkState,
            )

            val paginationData = PaginationData(
                pageNumber = oneBasedPageNumber.toLong(),
                pageSize = pageSize.toLong(),
                pageCount = Page.calculatePageCount(posProductsPage.totalResults, pageSize.toLong()),
                totalResults = posProductsPage.totalResults,
            )

            val posProductIdToAdminProductOptions = getAdminPosProductOptions(
                session = session,
                dbPosProducts = posProductsPage.results,
                onlyIncludeDeletedOptions = onlyIncludeDeleted,
            )

            val adminPosProducts = posProductsPage.results.map { dbPosProduct ->
                val adminPosProductOptions = posProductIdToAdminProductOptions[dbPosProduct.id] ?: listOf()

                dbPosProduct.toAdminPosProduct(
                    session = session,
                    adminPosProductOptions = adminPosProductOptions,
                )
            }

            return@callReplicaReadOnly GetPosProductsResponse(
                paginationData = paginationData,
                posProducts = adminPosProducts,
            )
        }
    }

    fun getPosProductDetails(
        externalId: String,
        onlyIncludeDeletedOptions: Boolean,
    ): GetPosProductDetailsResponse {
        return transactor.callReplicaReadOnly { session ->
            val dbPosProduct = PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = linkScoping.posLinkId,
                externalId = externalId,
            )

            val adminPosProductOptions = getAdminPosProductOptions(
                session = session,
                dbPosProduct = dbPosProduct,
                onlyIncludeDeletedOptions = onlyIncludeDeletedOptions,
            )

            val adminPosProduct = dbPosProduct.toAdminPosProduct(
                session = session,
                adminPosProductOptions = adminPosProductOptions,
            )

            return@callReplicaReadOnly GetPosProductDetailsResponse(
                posProduct = adminPosProduct,
            )
        }
    }

    private fun getAdminPosProductOptions(
        session: ReadSession,
        dbPosProduct: DbPosProduct,
        onlyIncludeDeletedOptions: Boolean,
    ): List<AdminPosProductOption> = getAdminPosProductOptions(
        session = session,
        dbPosProducts = listOf(dbPosProduct),
        onlyIncludeDeletedOptions = onlyIncludeDeletedOptions,
    ).values.single()

    private fun getAdminPosProductOptions(
        session: ReadSession,
        dbPosProducts: List<DbPosProduct>,
        onlyIncludeDeletedOptions: Boolean,
    ): Map<Id<DbPosProduct>, List<AdminPosProductOption>> {
        val dbPosProductOptionIds = dbPosProducts.flatMap { dbPosProduct ->
            dbPosProduct.options.map { it.id }
        }

        val dbBrandProductOptionMatches = BrandProductOptionMatchQueries.findByPosOptionIdsAndDeleted(
            session = session,
            brandLinkId = linkScoping.brandLinkId,
            posOptionIds = dbPosProductOptionIds,
            onlyIncludeDeleted = onlyIncludeDeletedOptions,
        )

        val posProductOptionIdToBrandProductOptionMatch = dbBrandProductOptionMatches
            .associateBy { it.pos_product_option?.id }

        val externalIds = dbPosProducts
            .flatMap { it.options }
            .filter { it.deleted == onlyIncludeDeletedOptions }
            .mapToSet { it.external_id }

        val dbBrandLink = session.load<DbBrandLink>(linkScoping.brandLinkId)
        val syncedLocationExternalIds = SyncedPosLocationResolver.resolve(
            inventorySyncMode = dbBrandLink.inventorySyncMode,
            brandLinkToken = dbBrandLink.token,
            selectedLocations = {
                dbBrandLink.inventorySyncPosLocations.map {
                    SyncedPosLocationResolver.SelectedLocation(
                        externalId = it.external_id,
                        isActive = it.status == DbPosLocation.Status.ACTIVE,
                    )
                }
            },
            activeLocationExternalIds = { PosLocationQueries.findActiveExternalIds(session, linkScoping.posLinkId).toSet() },
        )
        val activeLocationExternalIds = PosLocationQueries.findActiveExternalIds(session, linkScoping.posLinkId).toSet()

        val syncedLocationQuantities = getLocationQuantities(session, externalIds, syncedLocationExternalIds)
        val allLocationQuantities = getLocationQuantities(session, externalIds, activeLocationExternalIds)

        val useLegacyCasePackLogic = dbBrandLink.shopifySellingMethodUpdatedAt == null &&
            settings.get(linkScoping.faireBrandToken, ENABLE_SHOPIFY_INVENTORY_SYNC_BY_CASE_SIZING_250617)

        return dbPosProducts
            .associateBy({ it.id }) { dbPosProduct ->
                dbPosProduct.options
                    .asSequence()
                    .filter { it.deleted == onlyIncludeDeletedOptions }
                    .map { dbPosProductOption ->
                        val dbBrandProductOptionMatch = posProductOptionIdToBrandProductOptionMatch[dbPosProductOption.id]
                        val inventoryValues = AdminPosProductInventoryResolver.resolve(
                            trackInventory = dbPosProductOption.track_inventory,
                            isMatched = dbBrandProductOptionMatch?.isMatched() == true,
                            syncedLocationQuantity = syncedLocationQuantities[dbPosProductOption.external_id],
                            allLocationQuantity = allLocationQuantities[dbPosProductOption.external_id],
                            unitMultiplier = dbBrandProductOptionMatch?.faire_product_option?.product?.unitMultiplier,
                            shopifySellingMethod = dbBrandLink.shopifySellingMethod,
                            defaultCaseSize = dbBrandLink.defaultCaseSize.toLong(),
                            useLegacyCasePackLogic = useLegacyCasePackLogic,
                            shopifyCaseSizeResolver = shopifyCaseSizeResolver,
                        )
                        dbPosProductOption.toAdminPosProductOption(session, dbBrandProductOptionMatch, inventoryValues)
                    }
                    .toList()
            }
    }

    private fun getLocationQuantities(
        session: ReadSession,
        externalIds: Set<String>,
        locationExternalIds: Set<String>,
    ): Map<String, Long> {
        if (externalIds.isEmpty() || locationExternalIds.isEmpty()) return mapOf()

        val quantities = mutableMapOf<String, Long>()
        for (externalIdChunk in externalIds.chunked(EXTERNAL_OPTION_ID_CHUNK_SIZE)) {
            quantities.putAll(
                InventoryCountQueries.getTotalQuantitiesByPosProductOptionExternalIds(
                    session = session,
                    posLinkId = linkScoping.posLinkId,
                    selectedLocationExternalIds = locationExternalIds,
                    posProductOptionExternalIds = externalIdChunk,
                ),
            )
        }
        return quantities
    }

    private fun DbPosProduct.toAdminPosProduct(
        session: ReadSession,
        adminPosProductOptions: List<AdminPosProductOption>,
    ): AdminPosProduct {
        return AdminPosProduct(
            externalId = external_id,
            externalUpdatedAt = external_updated_at.toEpochMilli(),
            name = name,
            description = description,
            status = status,
            taxable = taxable,
            posProductCategory = pos_product_category?.toWire(),
            published = published,
            options = adminPosProductOptions,
            tags = tags_v2.map { it.toProto() },
            variationOrderings = variation_orderings.map { it.toPosVariationOrdering() },
            images = imagesV2.mapIndexed { sequence, dbPosImageV2 -> dbPosImageV2.toPosImage(sequence.toLong()) },
            linked = adminPosProductOptions.any { it.match?.matchStatus == MATCHED },
        )
    }

    private fun DbPosProductOption.toAdminPosProductOption(
        session: ReadSession,
        dbBrandProductOptionMatch: DbBrandProductOptionMatch?,
        inventoryValues: AdminPosProductInventoryValues,
    ): AdminPosProductOption {
        return AdminPosProductOption(
            externalId = external_id,
            externalUpdatedAt = external_updated_at.toEpochMilli(),
            name = name,
            sku = sku,
            gtin = upc,
            costAmount = cost_amount,
            trackInventory = track_inventory,
            requiresShipping = requires_shipping,
            match = dbBrandProductOptionMatch?.toBrandProductOptionMatch(),
            weight = Weight(mass, mass_unit),
            tariffCode = harmonized_system_code,
            shopifyInventoryItemExternalId = shopify_inventory_item_external_id,
            taxable = taxable,
            images = imagesV2.mapIndexed { sequence, dbPosImageV2 -> dbPosImageV2.toPosImage(sequence.toLong()) },
            prices = prices.map { moneyOf(it.price_minor, it.currency_code) },
            variations = variations.map { it.toPosVariation() },
            shopifyInventoryQuantity = inventoryValues.shopifyInventoryQuantity,
            shopifyInventoryQuantityAllLocations = inventoryValues.shopifyInventoryQuantityAllLocations,
            effectiveCaseSize = inventoryValues.effectiveCaseSize,
        )
    }
}
