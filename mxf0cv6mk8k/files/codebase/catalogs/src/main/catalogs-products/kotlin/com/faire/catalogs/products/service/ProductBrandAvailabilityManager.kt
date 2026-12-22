package com.faire.catalogs.products.service

import com.faire.catalogs.inventory.api.CombinedInventoryQuantityReader
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries.PrepackItemOfProduct
import com.faire.catalogs.persistence.prepack.queries.ProductPrepackSettingsQueries
import com.faire.catalogs.prepack.service.CatalogPrepackMembershipResolver
import com.faire.catalogs.products.entities.ProductOptionUpdateStatus
import com.faire.catalogs.products.entities.ProductUpdateStatus
import com.faire.catalogs.products.service.ProductBrandAvailabilityCalculator.ProductAvailabilityData
import com.faire.catalogs.products.service.ProductBrandAvailabilityCalculator.ProductOptionAvailabilityData
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product.BrandAvailability
import com.faire.proto.data.Product.BrandAvailability.IN_STOCK
import com.faire.proto.data.ProductCollection
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.Hibernate
import org.joda.time.DateTime

@Singleton
internal class ProductBrandAvailabilityManager @Inject constructor(
    private val productBrandAvailabilityCalculator: ProductBrandAvailabilityCalculator,
    private val combinedInventoryQuantityReader: CombinedInventoryQuantityReader,
) {
    /**
     * Should be called after brand availability has been recomputed for product options
     * May recalculate brand availability of product options for products sold via open sizing or prepacks
     *
     * [availableQuantities] is inventory the caller already read in this transaction. Options missing from it are
     * read here, together, in one query.
     *
     * Pass [prepackItems] when the caller already read the product's PUBLISHED and DRAFT prepack items
     * ([CatalogPrepackMembershipResolver.MEMBERSHIP_STATES]) in this transaction and they're still current; otherwise
     * they're read here. Recomputing sale state can deactivate prepacks, so items read before it may no longer be.
     *
     * return HAS_UPDATES if there is any updates on the DbProduct, NO_UPDATES otherwise
     */
    fun recomputeProductAvailability(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        availableQuantities: Map<Token<PRODUCT_OPTION>, InventoryQuantity> = mapOf(),
        prepackItems: List<PrepackItemOfProduct>? = null,
    ): ProductUpdateStatus {
        val productAvailabilityData = convertDbProductToAvailabilityData(
            session = session,
            dbProduct = dbProduct,
            includeOptions = true,
            knownAvailableQuantities = availableQuantities,
            knownPrepackItems = prepackItems,
        )

        val result = productBrandAvailabilityCalculator.computeProductAvailability(productAvailabilityData)

        val dbOptionsByToken = dbProduct.getNonDeletedOptions().associateBy { it.token }
        for ((dbProductOption, brandAvailability) in result.optionAvailability
            .mapKeys { (token, _) -> dbOptionsByToken.getValue(token) }) {
            dbProductOption.setAvailability(brandAvailability == IN_STOCK)
        }

        if (result.availability != dbProduct.brandAvailability.availability) {
            dbProduct.brandAvailability.setAvailability(result.availability == IN_STOCK)
            return ProductUpdateStatus.OnlyProductUpdates
        }

        return ProductUpdateStatus.NoUpdates
    }

    /**
     * Whether each non-deleted option of [dbProduct] can currently be bought, computed from its inventory
     * rather than read from the stored `brandAvailability`.
     *
     * Use this over the column whenever the caller is reacting to an inventory write: paths such as
     * `LocalInventoryServiceClient` update the replicated units without recomputing availability in the same
     * transaction, so the column can still describe the pre-write inventory.
     */
    fun computeOptionAvailabilities(
        session: ReadSession,
        dbProduct: DbCatalogProduct,
    ): Map<Token<PRODUCT_OPTION>, BrandAvailability> = productBrandAvailabilityCalculator.computeOptionAvailabilities(
        convertDbProductToAvailabilityData(session = session, dbProduct = dbProduct, includeOptions = true),
    )

    /**
     * [computeOptionAvailabilities] for a single option, without paying for its siblings when they cannot
     * affect the answer.
     *
     * Open sizing decides a style from the sum of its options, and prepacks need the active-pack lookup, so
     * both still load the whole product. Case-pack and single-item products resolve from product-level fields
     * plus this one option — which matters because option recompute jobs are published one per option, so the
     * full-product path would repeat the same work once per sibling.
     */
    fun computeOptionAvailability(
        session: ReadSession,
        dbProduct: DbCatalogProduct,
        dbProductOption: DbCatalogProductOption,
    ): BrandAvailability {
        if (dbProduct.orderability.isOpenSizing || hasPublishedPrepack(session, dbProduct)) {
            return computeOptionAvailabilities(session, dbProduct)[dbProductOption.token]
                ?: BrandAvailability.OUT_OF_STOCK
        }

        val available = combinedInventoryQuantityReader.getCombinedQuantitiesInSession(
            session = session,
            productOptionTokens = setOf(dbProductOption.token),
        )[dbProductOption.token]?.available ?: InventoryQuantity.Untracked

        return productBrandAvailabilityCalculator.computeProductOptionAvailability(
            convertDbProductToAvailabilityData(
                session = session,
                dbProduct = dbProduct,
                includeOptions = false,
                includePrepackState = true,
            ),
            ProductOptionAvailabilityData.fromDbProductOption(
                session = session,
                dbProductOption = dbProductOption,
                backorderedUntilDate = dbProductOption.states.backorderedUntilDate,
                activePrepackUnitsPerPack = null,
                availableQuantity = available,
            ),
        )
    }

    /**
     * A product option is [IN_STOCK] if it has sufficient inventory and no restock date
     *
     * Pass [availableQuantity] when the caller has already read the option's inventory, so a loop over a product's
     * options reads it once rather than once per option. When it is null, the inventory is read here.
     *
     * return HAS_UPDATES if there is any updates on the DbProductOption, NO_UPDATES otherwise
     */
    fun recomputeProductOptionAvailability(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        dbProductOption: DbCatalogProductOption,
        backorderedUntilDate: DateTime?,
        availableQuantity: InventoryQuantity? = null,
    ): ProductOptionUpdateStatus {
        val product = convertDbProductToAvailabilityData(
            session = session,
            dbProduct = dbProduct,
            includeOptions = false,
        )
        val available = availableQuantity ?: combinedInventoryQuantityReader.getCombinedAvailableQuantitiesInSession(
            session = session,
            productOptionTokens = setOf(dbProductOption.token),
        ).getValue(dbProductOption.token)
        val productOption = ProductOptionAvailabilityData.fromDbProductOption(
            session = session,
            dbProductOption = dbProductOption,
            backorderedUntilDate = backorderedUntilDate,
            activePrepackUnitsPerPack = null,
            availableQuantity = available,
        )
        val availability = productBrandAvailabilityCalculator.computeProductOptionAvailability(product, productOption)

        if (availability != dbProductOption.brandAvailability) {
            dbProductOption.setAvailability(availability == IN_STOCK)
            return ProductOptionUpdateStatus.HasUpdates
        }

        return ProductOptionUpdateStatus.NoUpdates
    }

    /**
     * Recompute the brand availability of every non-deleted option of [dbProduct] from its inventory. Used when a
     * product-level field affecting option availability changes without `options` in the update mask, where the
     * per-option update loop (which calls [recomputeProductOptionAvailability]) is skipped.
     *
     * Pass [availableQuantities] when the caller already read every non-deleted option's inventory in this
     * transaction; otherwise it's read here in one query.
     */
    fun recomputeOptionAvailabilities(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        availableQuantities: Map<Token<PRODUCT_OPTION>, InventoryQuantity>? = null,
    ) {
        val dbProductOptions = dbProduct.getNonDeletedOptions()
        val optionQuantities = availableQuantities
            ?: combinedInventoryQuantityReader.getCombinedAvailableQuantitiesInSession(
                session = session,
                productOptionTokens = dbProductOptions.mapToSet { it.token },
            )
        for (dbProductOption in dbProductOptions) {
            recomputeProductOptionAvailability(
                session = session,
                dbProduct = dbProduct,
                dbProductOption = dbProductOption,
                backorderedUntilDate = dbProductOption.states.backorderedUntilDate,
                availableQuantity = optionQuantities.getValue(dbProductOption.token),
            )
        }
    }

    /**
     * [includePrepackState] loads the prepack-membership state needed to decide which options are unsellable-only.
     * Kept separate from [includeOptions] because the write paths must not pay for it: the query auto-flushes the
     * Hibernate session, which would split a single option update into two `@Version` bumps. They do not need it
     * either — [recomputeProductAvailability] is authoritative for the persisted per-option availability and
     * re-applies the exclusion over every option.
     *
     * [knownAvailableQuantities] is inventory the caller already read in this transaction; only the options missing
     * from it are read here.
     *
     * [knownPrepackItems] is the product's prepack items the caller already read; [includePrepackState] only decides
     * whether to read them when they aren't given.
     */
    private fun convertDbProductToAvailabilityData(
        session: ReadSession,
        dbProduct: DbCatalogProduct,
        includeOptions: Boolean,
        includePrepackState: Boolean = includeOptions,
        knownAvailableQuantities: Map<Token<PRODUCT_OPTION>, InventoryQuantity> = mapOf(),
        knownPrepackItems: List<PrepackItemOfProduct>? = null,
    ): ProductAvailabilityData {
        val prepackItems = when {
            knownPrepackItems != null -> knownPrepackItems
            includePrepackState -> ProductCollectionQueries.prepackItemsOfProductByStates(
                session = session,
                brandToken = dbProduct.brandToken,
                productToken = dbProduct.token,
                states = CatalogPrepackMembershipResolver.MEMBERSHIP_STATES,
            )
            else -> listOf()
        }
        val nonDeletedOptions = if (includeOptions) dbProduct.getNonDeletedOptions() else listOf()
        // Batch-load variations before the inventory read: it can flush the session, and a flush clears Hibernate's
        // batch-fetch queue, so each option's style name would otherwise load its variations in a separate query.
        if (dbProduct.orderability.isOpenSizing) {
            for (dbProductOption in nonDeletedOptions) {
                Hibernate.initialize(dbProductOption.variations)
            }
        }
        val optionTokens = nonDeletedOptions.mapToSet { it.token } + prepackItems.mapToSet { it.optionToken }
        val knownQuantities = knownAvailableQuantities.filterKeys { it in optionTokens }
        val availableByOption = knownQuantities +
            combinedInventoryQuantityReader.getCombinedAvailableQuantitiesInSession(
                session = session,
                productOptionTokens = optionTokens - knownQuantities.keys,
            )
        val prepackMembership = CatalogPrepackMembershipResolver.resolveMembership(
            prepackItems = prepackItems,
            availableQuantityByOptionToken = availableByOption,
            allowSalesWhenOutOfStock = dbProduct.brandAvailability.allowSalesWhenOutOfStock,
        )
        val enableOpenSizingForUnpublishedPrePacks = if (prepackMembership.unsellableOnlyOptionTokens.isNotEmpty()) {
            ProductPrepackSettingsQueries.findByProductToken(session, dbProduct.token)
                ?.enableOpenSizingForUnpublishedPrePacks
        } else {
            null
        }

        val unitsPerPackByOptionToken = prepackMembership.minUnitsPerSellablePackByOptionToken
        val options = nonDeletedOptions.map { dbProductOption ->
            ProductOptionAvailabilityData.fromDbProductOption(
                session = session,
                dbProductOption = dbProductOption,
                backorderedUntilDate = dbProductOption.states.backorderedUntilDate,
                activePrepackUnitsPerPack = unitsPerPackByOptionToken[dbProductOption.token],
                availableQuantity = availableByOption.getValue(dbProductOption.token),
            )
        }

        return ProductAvailabilityData(
            isOpenSizing = dbProduct.orderability.isOpenSizing,
            hasPublishedPrepack = prepackMembership.hasPublishedPrepack,
            perStyleMinOrderQuantity = dbProduct.orderability.perStyleMinOrderQuantity,
            minOrderQuantity = dbProduct.orderability.minOrderQuantity,
            unitMultiplier = dbProduct.orderability.unitMultiplier,
            nonDeletedOptionData = options,
            unsellableOnlyPrepackOptionTokens = prepackMembership.unsellableOnlyOptionTokens,
            enableOpenSizingForUnpublishedPrePacks = enableOpenSizingForUnpublishedPrePacks,
        )
    }

    private fun hasPublishedPrepack(session: ReadSession, dbProduct: DbCatalogProduct): Boolean =
        ProductCollectionQueries.prepackItemsOfProductByStates(
            session = session,
            brandToken = dbProduct.brandToken,
            productToken = dbProduct.token,
            states = listOf(ProductCollection.State.PUBLISHED),
        ).isNotEmpty()
}
