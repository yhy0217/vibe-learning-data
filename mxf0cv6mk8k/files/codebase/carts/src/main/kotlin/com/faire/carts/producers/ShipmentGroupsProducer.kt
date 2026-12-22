package com.faire.carts.producers

import com.faire.carts.CartSetting.MOBILE_FS_CART_BRAND_LEVEL_INTERACTIONS_260722
import com.faire.carts.producers.qualifiers.DisplayedBrandCarts
import com.faire.carts.producers.qualifiers.IsFbfBenefitsRetailer
import com.faire.carts.v2.BrandCartShipment
import com.faire.carts.v2.BrandCartShipments
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartProductOptionForCartRetrieval
import com.faire.carts.v2.CartRetailer
import com.faire.carts.v2.partitionPrepacksAndOpenSizingItems
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.protos.getIdentifyingCartItem
import com.faire.core.protos.isSelected
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.fulfilled_by_faire.FaireSourceLeadTimeService
import com.faire.orders.brand_orders.CoreBrandOrderSetting.AUTO_CONSOLIDATE_PREORDERS_RETAILER_260914
import com.faire.orders.brand_orders.PreorderConsolidationResolver
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product.LeadTimeBounds
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.ShipmentGroup
import com.faire.proto.data.CartItem
import com.faire.proto.data.FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ShipmentGroupsProducer @Inject constructor(
    private val settings: Settings,
    private val sessionDataProvider: SessionDataProvider,
    private val preorderConsolidationResolver: PreorderConsolidationResolver,
    private val shipmentGroupFactory: ShipmentGroupFactory,
) : Producer {
    @Produces
    fun produces(
        retailer: CartRetailer,
        retailerShipToAddress: ResolvedRetailerShipToAddress,
        cartBrands: Map<Token<BRAND>, CartBrand>,
        @DisplayedBrandCarts brandCarts: List<BrandCart>,
        products: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
        productOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval>,
        cartProductLeadTimes: Map<Token<PRODUCT>, LeadTimeBounds>,
        @IsFbfBenefitsRetailer isFaireSourceEligibleRetailer: Boolean,
        openSizingStyleKeys: OpenSizingStyleKeys,
        brandStatsByBrandToken: Map<Token<BRAND>, BrandStats>,
    ): Map<Token<BRAND>, List<ShipmentGroup>> {
        val useSimplifiedShipmentFormatting = isSimplifiedShipmentFormattingEnabled()
        // Resolved at most once per request, and only for a retailer who actually has preorder
        // shipments somewhere in their cart: the setting depends only on the retailer, so a cart with
        // nothing to consolidate should never pay for the read nor record an exposure.
        val isAutoConsolidationEnabled = lazy {
            settings.get(retailer.token, AUTO_CONSOLIDATE_PREORDERS_RETAILER_260914)
        }

        return brandCarts.associate { brandCart ->
            val brandToken = brandCart.brandToken!!.toToken<BRAND>()
            val brand = cartBrands.getValue(brandToken)

            val shipmentGroup = createShipmentGroupsFromCartItems(
                context = shipmentGroupFactory.createContext(
                    brandCart = brandCart,
                    brand = brand,
                    retailer = retailer,
                    retailerShipToAddress = retailerShipToAddress,
                    cartProductLeadTimes = cartProductLeadTimes,
                    useSimplifiedShipmentFormatting = useSimplifiedShipmentFormatting,
                ),
                products = products,
                productOptions = productOptions,
                openSizingStyleKeys = openSizingStyleKeys,
                isFaireSourceBrand =
                brandCart.fulfilledByFaireBenefitsType == FULFILLED_BY_FAIRE_LAUNCH_BENEFITS,
                isFaireSourceEligibleRetailer = isFaireSourceEligibleRetailer,
                isAutoConsolidationEnabled = isAutoConsolidationEnabled,
                brandStats = brandStatsByBrandToken[brandToken],
            )

            brandToken to shipmentGroup
        }
    }

    private fun createShipmentGroupsFromCartItems(
        context: ShipmentGroupContext,
        products: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
        productOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval>,
        openSizingStyleKeys: OpenSizingStyleKeys,
        isFaireSourceBrand: Boolean,
        isFaireSourceEligibleRetailer: Boolean,
        isAutoConsolidationEnabled: Lazy<Boolean>,
        brandStats: BrandStats?,
    ): List<ShipmentGroup> {
        val brandCart = context.brandCart
        // Only include items with positive quantity - filters out auto-removed items
        val activeCartItems = brandCart.items.filter { (it.quantity ?: 0) > 0 }
        val (singleCartItems, cartItemsByCollectionToken, cartItemsByStyleWithOptionShipDates) =
            activeCartItems.partitionPrepacksAndOpenSizingItems(
                products = products,
                productOptions = productOptions,
                styleKeysByProductOptionToken = openSizingStyleKeys.byProductOptionToken,
            )

        val cartItems = singleCartItems +
            cartItemsByCollectionToken.map { it.value.getIdentifyingCartItem() } +
            cartItemsByStyleWithOptionShipDates.map { it.value.getIdentifyingCartItem() }

        val itemsByShipment = brandStats?.shipments?.let { matchItemsToShipments(it, cartItems) }
        if (brandStats != null && itemsByShipment != null) {
            return shipmentGroupFactory.createShipmentGroups(context, brandStats, itemsByShipment)
        }

        val (regularItems, ungroupedItems) = cartItems.partition { cartItem ->
            cartItem.preordered != true &&
                // Items carrying their own ship window keep it: it is a real BrandAndShippingWindow with its
                // own free shipping threshold GMV and its own estimated delivery date.
                cartItem.expectedShipWindowDays == null &&
                // Set from the live brand status upstream, so it also guards against this producer reading a
                // stale brandCart.fulfilledByFaireBenefitsType and swallowing a Faire Source item.
                cartItem.faireSourceCustomLeadTime != true &&
                !FaireSourceLeadTimeService.cartItemHasFaireSourceLeadTime(
                    isFaireSourceEligibleRetailer = isFaireSourceEligibleRetailer,
                    isFbfBenefitsBrand = isFaireSourceBrand,
                    requestedShipDate = brandCart.requestedShipDate,
                    cartItem = cartItem,
                )
        }

        val ungroupedBuckets = ungroupedItems
            .groupBy { it.groupName to (it.preordered == true) } // Preorder items go in their own group
            .map { (groupNameAndPreordered, cartItemsForGroupName) ->
                val (groupName, preordered) = groupNameAndPreordered
                // Use any cart item since all items in the group have the same ship date
                val identifyingCartItem = cartItemsForGroupName.first()
                val isCustom = cartItemsForGroupName.any { it.faireSourceCustomLeadTime == true }

                ShipmentBucket(
                    groupName = groupName,
                    isPreorder = preordered,
                    isFaireSourceLeadTime = FaireSourceLeadTimeService.cartItemHasFaireSourceLeadTime(
                        isFaireSourceEligibleRetailer = isFaireSourceEligibleRetailer,
                        isFbfBenefitsBrand = isFaireSourceBrand,
                        requestedShipDate = brandCart.requestedShipDate,
                        cartItem = identifyingCartItem,
                    ) && !isCustom,
                    isFaireSourceCustomLeadTime = isCustom,
                    identifyingCartItem = identifyingCartItem,
                    items = cartItemsForGroupName,
                )
            }

        val (preorderItemsMergedIntoInStock, remainingBuckets) = consolidatePreorderBuckets(
            buckets = ungroupedBuckets,
            brand = context.brand,
            hasInStockItems = regularItems.isNotEmpty(),
            hasSelectedInStockItems = regularItems.any { it.isSelected() },
            isAutoConsolidationEnabled = isAutoConsolidationEnabled,
        )

        val ungroupedShipmentGroups = remainingBuckets.map { shipmentGroupFactory.createShipmentGroup(context, it) }

        val consolidatedShipmentGroup = shipmentGroupFactory.createInStockShipmentGroup(
            context = context,
            regularItems = regularItems,
            mergedPreorderItems = preorderItemsMergedIntoInStock,
        )

        // Consolidated items ship soonest, so they lead among groups with no expected ship date.
        return (listOfNotNull(consolidatedShipmentGroup) + ungroupedShipmentGroups)
            .sortedBy { it.expectedShipDate ?: 0L }
    }

    private fun matchItemsToShipments(
        shipments: BrandCartShipments,
        cartItems: List<CartItem>,
    ): List<Pair<BrandCartShipment, List<CartItem>>>? {
        val shipmentByCartItemToken = shipments.shipments
            .flatMap { shipment -> shipment.cartItemTokens.map { it to shipment } }
            .toMap()
        val cartItemsByShipment = cartItems.groupBy { shipmentByCartItemToken[it.token!!.toToken<CART_ITEM>()] }
        if (null in cartItemsByShipment || cartItemsByShipment.size != shipments.shipments.size) {
            return null
        }

        return shipments.shipments.map { it to cartItemsByShipment.getValue(it) }
    }

    /**
     * Applies [PreorderConsolidationResolver], the same rule checkout uses to split a cart into brand orders, to
     * the cart's preorder shipments. A preorder shipment first tries to merge into the brand's in-stock shipment;
     * whatever is left over then clusters with the other leftover preorder shipments.
     *
     * Checkout only sees the selected items, so the selected items alone decide the shipments: they merge into the
     * in-stock shipment only when an in-stock item is also selected, and they cluster with each other exactly as
     * checkout clusters them. That way every selected item shows the ship date its brand order will actually get.
     *
     * Unselected items are then placed for display only, and never move a cluster's earliest member or its date:
     * - An unselected preorder joins the in-stock shipment under the same threshold rule, since the merged
     *   shipment keeps the in-stock dates whatever joins it.
     * - Otherwise it joins the selected cluster whose ship dates span its own, from the cluster's earliest member
     *   to its latest. With an unselected preorder on day 0 and selected ones on days 6 and 12, the cart shows
     *   {0} and {6, 12}, matching the brand order checkout creates for 6 and 12.
     * - Unselected preorders that fit no selected cluster cluster among themselves.
     * Selecting or unselecting an item can therefore move preorders between shipments.
     *
     * Returns the preorder items absorbed into the in-stock shipment, paired with the buckets that
     * remain shipments of their own. Absorbed items are only ever returned when there is an in-stock
     * shipment to absorb them.
     */
    private fun consolidatePreorderBuckets(
        buckets: List<ShipmentBucket>,
        brand: CartBrand,
        hasInStockItems: Boolean,
        hasSelectedInStockItems: Boolean,
        isAutoConsolidationEnabled: Lazy<Boolean>,
    ): Pair<List<CartItem>, List<ShipmentBucket>> {
        val (consolidatable, unconsolidatable) = buckets.partition { it.isConsolidatable }
        if (consolidatable.isEmpty() || !isAutoConsolidationEnabled.value) {
            return listOf<CartItem>() to buckets
        }

        // Only a cart that also has in-stock items has an in-stock shipment to merge into.
        val inStockShipDate = if (hasInStockItems) {
            preorderConsolidationResolver.resolveInStockShipDate(
                shipsFrom = brand.shipsFrom ?: brand.inferredShipsFrom,
                upperBoundLeadTimeDays = brand.upperBoundLeadTimeDays,
                leadTimeDays = brand.leadTimeDays,
            )
        } else {
            null
        }

        val selected = consolidatable.mapNotNull { bucket -> bucket.withItemsMatching { it.isSelected() } }
        val unselected = consolidatable.mapNotNull { bucket -> bucket.withItemsMatching { !it.isSelected() } }

        val (selectedMergedIntoInStock, selectedLeftOver) = selected.partition {
            hasSelectedInStockItems &&
                preorderConsolidationResolver.shipsWithinThresholdOf(it.shipDate, inStockShipDate)
        }
        val (unselectedMergedIntoInStock, unselectedLeftOver) = unselected.partition {
            preorderConsolidationResolver.shipsWithinThresholdOf(it.shipDate, inStockShipDate)
        }

        val selectedClusters = preorderConsolidationResolver.clusterByShipDate(selectedLeftOver) { it.shipDate }
        val (unselectedInSelectedClusters, unselectedOnTheirOwn) = unselectedLeftOver.partition { bucket ->
            selectedClusters.any { bucket.shipsWithinSpanOf(it) }
        }
        val unselectedClusters = preorderConsolidationResolver.clusterByShipDate(unselectedOnTheirOwn) { it.shipDate }

        // Each cluster is presented as its latest-shipping member, so the cart never promises a retailer an
        // earlier arrival than the merged shipment can manage. Unselected items joining a selected cluster
        // ship within its span, so they never change which member that is.
        val clustered = selectedClusters.map { cluster ->
            val joined = unselectedInSelectedClusters.filter { it.shipsWithinSpanOf(cluster) }
            cluster.last().copy(items = (cluster + joined).flatMap { it.items })
        } + unselectedClusters.map { cluster -> cluster.last().copy(items = cluster.flatMap { it.items }) }

        val mergedIntoInStock = selectedMergedIntoInStock + unselectedMergedIntoInStock
        return mergedIntoInStock.flatMap { it.items } to (clustered + unconsolidatable)
    }

    private fun isSimplifiedShipmentFormattingEnabled(): Boolean {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get()) ?: return false
        return settings.get(retailerSessionData, MOBILE_FS_CART_BRAND_LEVEL_INTERACTIONS_260722)
    }
}
