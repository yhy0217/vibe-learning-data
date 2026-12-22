package com.faire.shop_integration.faire.brand

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_DISCOUNT
import com.faire.common.TokenType.ORDER_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.BrandOrderFulfillmentState
import com.faire.retailers.internal_service.InternalBrandDiscount
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.retailers.internal_service.InternalShipment
import com.faire.shop_integration.exception.EntityNotFoundException
import com.faire.shop_integration.faire.DbFaireAddress
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class FaireBrandOrderPersistor @Inject internal constructor(
    private val faireBrandOrderValidator: FaireBrandOrderValidator,
) {

    fun saveBrandOrder(
        session: WriteSession,
        brandToken: Token<BRAND>,
        order: InternalBrandOrder,
    ): DbFaireBrandOrder? {
        if (!faireBrandOrderValidator.isValid(order)) {
            return null
        }

        val dbBillingAddress = DbFaireAddress.Factory.syncOrCreate(session, order.billingAddress!!, order.retailerName)
        val dbShippingAddress = DbFaireAddress.Factory.syncOrCreate(session, order.shippingAddress!!, order.retailerName)

        val externalOrderState = getExternalOrderState(order)

        val dbFaireBrandOrder = FaireBrandOrderQueries.findByTokenOrNull(
            session,
            order.token!!.toToken(),
        )?.apply {
            state = externalOrderState
            shippingAddress = dbShippingAddress
            billingAddress = dbBillingAddress
            retailerEmail = order.customer?.email
            retailerPhoneNumber = order.customer?.phoneNumber
            faire_updated_at = Instant.ofEpochMilli(order.updatedAt!!)
            commission_cents = order.commission?.amount?.amountCents
            commission_bps = order.commission?.bps
            commissionRateAmountCents = order.commission?.rateAmount?.amountCents
            commissionBaseCents = order.commission?.amountBase?.amountCents
            payoutFeeCents = order.payoutFee?.amount?.amountCents
            payoutFeeBps = order.payoutFee?.bps
            payoutFeeBaseCents = order.payoutFee?.amountBase?.amountCents
            processing_at = order.processingAt?.let { Instant.ofEpochMilli(it) }
            cancelReason = order.cancelReason
            sourceVersion = order.version!!
            brandInsiderPartnerShippingCostCents = order.insiderInformation?.brandInsiderPartnerShippingCost?.amountCents
            brandInsiderPartnerWillingnessToPay = order.insiderInformation?.brandInsiderPartnerWillingnessToPay
            estimatedShippingCostCents = order.estimateShippingCost?.amountCents
            freeShippingReason = order.freeShippingReason
            fulfilledBy = order.fulfilledBy
        } ?: DbFaireBrandOrder(
            token = order.token!!.toToken(),
            retailerToken = order.retailerToken!!.toToken(),
            brandToken = brandToken,
            state = externalOrderState,
            currency = order.brandCurrency!!,
            retailerFirstName = order.customer?.firstName,
            retailerLastName = order.customer?.lastName,
            retailerEmail = order.customer?.email,
            retailerPhoneNumber = order.customer?.phoneNumber,
            shareRetailerEmailOptIn = order.customer?.shareEmailOptIn == true,
            brandContactedAt = Instant.ofEpochMilli(order.brandContactedAt!!),
            faireUpdatedAt = Instant.ofEpochMilli(order.updatedAt!!),
            processingAt = order.processingAt?.let { Instant.ofEpochMilli(it) },
            expectedShipDate = order.expectedShipDate?.let { Instant.ofEpochMilli(it) },
            requestedShipDate = order.requestedShipDate?.let { Instant.ofEpochMilli(it) },
            originalBrandOrderToken = order.originalBrandOrderToken?.toToken(),
            commissionCents = order.commission?.amount?.amountCents,
            commissionBps = order.commission?.bps,
            commissionRateAmountCents = order.commission?.rateAmount?.amountCents,
            commissionBaseCents = order.commission?.amountBase?.amountCents,
            payoutFeeCents = order.payoutFee?.amount?.amountCents,
            payoutFeeBps = order.payoutFee?.bps,
            payoutFeeBaseCents = order.payoutFee?.amountBase?.amountCents,
            isPreorder = order.isPreorder,
            dbShippingAddress = dbShippingAddress,
            dbBillingAddress = dbBillingAddress,
            cancelReason = order.cancelReason,
            sourceVersion = order.version!!,
            brandInsiderPartnerShippingCostCents = order.insiderInformation?.brandInsiderPartnerShippingCost?.amountCents,
            brandInsiderPartnerWillingnessToPay = order.insiderInformation?.brandInsiderPartnerWillingnessToPay,
            estimatedShippingCostCents = order.estimateShippingCost?.amountCents,
            freeShippingReason = order.freeShippingReason,
            fulfilledBy = order.fulfilledBy,
        )
        session.save(dbFaireBrandOrder)

        saveOrderItems(session, order.items, dbFaireBrandOrder)
        saveShipments(session, order.shipments, dbFaireBrandOrder)
        saveDiscounts(session, order.discounts, dbFaireBrandOrder)

        return dbFaireBrandOrder
    }

    private fun getExternalOrderState(
        order: InternalBrandOrder,
    ): FaireBrandOrderExternalState = when (order.state!!) {
        BrandOrder.State.NEW,
        BrandOrder.State.WAITING_ON_REVIEW,
        BrandOrder.State.BRAND_CONTACTED,
        BrandOrder.State.WAITING_ON_RELEASE,
        -> FaireBrandOrderExternalState.NEW
        BrandOrder.State.PROCESSING,
        BrandOrder.State.PENDING_RETAILER_SHIPPING_COST_ADJUSTMENT_CONFIRMATION,
        -> if (order.fulfillmentState == BrandOrderFulfillmentState.UNFULFILLED) {
            FaireBrandOrderExternalState.PROCESSING
        } else {
            FaireBrandOrderExternalState.PRE_TRANSIT
        }
        BrandOrder.State.SHIPPED,
        BrandOrder.State.SHIPPED_WAITING_ON_CARRIER_DATA,
        -> FaireBrandOrderExternalState.IN_TRANSIT
        BrandOrder.State.DELIVERED -> FaireBrandOrderExternalState.DELIVERED
        BrandOrder.State.BACKORDERED,
        BrandOrder.State.PENDING_RETAILER_CONFIRMATION,
        -> FaireBrandOrderExternalState.BACKORDERED
        BrandOrder.State.CANCELED -> FaireBrandOrderExternalState.CANCELED
    }

    private fun saveOrderItems(
        session: WriteSession,
        orderItems: List<InternalOrderItem>,
        dbBrandOrder: DbFaireBrandOrder,
    ) {
        softDeleteOrphanedOrderItems(session, dbBrandOrder.getItems(includeDeleted = false), orderItems)

        val upsertedItems = mutableListOf<DbFaireBrandOrderItem>()

        val dbOrderItemsByToken = FaireBrandOrderItemQueries.findByTokens(
            session,
            dbBrandOrder,
            orderItems.mapNotNull { it.token?.toToken() },
        ).associateBy { it.token }

        val dbProductOptionsByToken = FaireBrandProductOptionQueries.findByTokens(
            session,
            orderItems.mapNotNull { it.productOptionToken?.toToken() },
        ).associateBy { it.token }

        for (item in orderItems) {
            val dbOrderItem = saveOrderItem(session, item, dbBrandOrder, dbOrderItemsByToken, dbProductOptionsByToken)
            upsertedItems.add(dbOrderItem)
        }
        dbBrandOrder.setItems(upsertedItems)
    }

    private fun saveShipments(
        session: WriteSession,
        shipments: List<InternalShipment>,
        dbBrandOrder: DbFaireBrandOrder,
    ) {
        val dbExistingShipments = dbBrandOrder.getShipments(includeDeleted = false)
        val dbShipmentsByToken = dbBrandOrder.getShipments(includeDeleted = true).associateBy { it.token }

        softDeleteOrphanedShipments(session, dbExistingShipments, shipments)

        val upsertedShipments = mutableListOf<DbFaireBrandShipment>()
        for (shipment in shipments) {
            val dbFaireBrandShipment = saveShipment(session, shipment, dbBrandOrder, dbShipmentsByToken)
            upsertedShipments.add(dbFaireBrandShipment)
        }

        dbBrandOrder.setShipments(upsertedShipments)
        session.update(dbBrandOrder)
    }

    private fun saveDiscounts(
        session: WriteSession,
        discounts: List<InternalBrandDiscount>,
        dbBrandOrder: DbFaireBrandOrder,
    ) {
        softDeleteOrphanedDiscounts(session, dbBrandOrder.getDiscounts(includeDeleted = false), discounts)

        val upsertedDbDiscounts = mutableSetOf<DbFaireDiscount>()
        val dbDiscountsByToken = FaireDiscountQueries.findByTokens(
            session,
            discounts.mapNotNull { it.token?.toToken() },
        ).associateBy { it.token }
        for (discount in discounts) {
            val dbFaireDiscount = saveDiscount(session, discount, dbBrandOrder, dbDiscountsByToken)
            upsertedDbDiscounts.add(dbFaireDiscount)
        }
        dbBrandOrder.setDiscounts(upsertedDbDiscounts)
    }

    private fun saveItemDiscounts(
        session: WriteSession,
        discounts: List<InternalBrandDiscount>,
        dbBrandOrderItem: DbFaireBrandOrderItem,
    ) {
        softDeleteOrphanedItemDiscounts(session, dbBrandOrderItem.getDiscounts(includeDeleted = false), discounts)

        val upsertedDbDiscounts = mutableSetOf<DbFaireBrandOrderItemDiscount>()
        for (discount in discounts) {
            upsertedDbDiscounts.add(saveItemDiscount(session, discount, dbBrandOrderItem))
        }
        dbBrandOrderItem.setDiscounts(upsertedDbDiscounts)
    }

    private fun saveOrderItem(
        session: WriteSession,
        orderItem: InternalOrderItem,
        dbBrandOrder: DbFaireBrandOrder,
        dbOrderItemsByToken: Map<Token<ORDER_ITEM>, DbFaireBrandOrderItem>,
        dbProductOptionsByToken: Map<Token<PRODUCT_OPTION>, DbFaireBrandProductOption>,
    ): DbFaireBrandOrderItem {
        val brandProductOption = dbProductOptionsByToken[orderItem.productOptionToken!!.toToken()]
            ?: throw EntityNotFoundException("Not found DbFaireBrandProductOption [${orderItem.productOptionToken}]")

        var dbOrderItem = dbOrderItemsByToken[orderItem.token!!.toToken()]

        if (dbOrderItem == null) {
            dbOrderItem = DbFaireBrandOrderItem(
                orderItem,
                dbBrandOrder,
                brandProductOption,
            )
            session.save(dbOrderItem)
        }

        saveCustomizations(session, orderItem.customizations, dbOrderItem)
        saveTaxItems(session, orderItem.taxItems, dbOrderItem, dbBrandOrder)
        saveItemDiscounts(session, orderItem.discounts, dbOrderItem)

        dbOrderItem.product_token = orderItem.productToken!!.toToken()
        dbOrderItem.product_option_token = orderItem.productOptionToken!!.toToken()
        dbOrderItem.product_name = orderItem.productName!!
        dbOrderItem.product_option_name = orderItem.productOptionName!!
        dbOrderItem.quantity = orderItem.quantity!!
        dbOrderItem.sku = orderItem.sku
        dbOrderItem.price = moneyOf(orderItem.brandPriceCents!!, dbBrandOrder.currency)
        dbOrderItem.includes_tester = orderItem.includesTester!!
        dbOrderItem.testerPrice = orderItem.testerPriceCents?.let { moneyOf(it, dbBrandOrder.currency) }
        dbOrderItem.faire_updated_at = Instant.ofEpochMilli(orderItem.updatedAt!!)
        dbOrderItem.deleted = false
        dbOrderItem.sourceVersion = orderItem.version!!

        return dbOrderItem
    }

    private fun saveShipment(
        session: WriteSession,
        shipment: InternalShipment,
        dbBrandOrder: DbFaireBrandOrder,
        dbShipmentsByToken: Map<Token<SHIPMENT>, DbFaireBrandShipment>,
    ): DbFaireBrandShipment {
        val dbExistingShipment = dbShipmentsByToken[shipment.token!!.toToken()]

        if (dbExistingShipment == null) {
            val dbNewShipment = DbFaireBrandShipment(
                token = shipment.token!!.toToken(),
                dbBrandOrder = dbBrandOrder,
                trackingCode = shipment.trackingCode,
                provider = shipment.provider,
            )
            session.save(dbNewShipment)
            return dbNewShipment
        }

        dbExistingShipment.trackingCode = shipment.trackingCode
        dbExistingShipment.provider = shipment.provider
        dbExistingShipment.deleted = false
        session.update(dbExistingShipment)

        return dbExistingShipment
    }

    private fun saveTaxItems(
        session: WriteSession,
        taxItems: List<InternalOrderItem.InternalTaxItem>,
        dbOrderItem: DbFaireBrandOrderItem,
        dbBrandOrder: DbFaireBrandOrder,
    ) {
        softDeleteOrphanedTaxItems(session, dbOrderItem.getTaxes(includeDeleted = true), taxItems)

        for (taxItem in taxItems) {
            saveOrderItemTax(session, taxItem, dbBrandOrder, dbOrderItem)
        }
    }

    private fun saveOrderItemTax(
        session: WriteSession,
        orderItemTax: InternalOrderItem.InternalTaxItem,
        dbBrandOrder: DbFaireBrandOrder,
        dbOrderItem: DbFaireBrandOrderItem,
    ): DbFaireTaxItem {
        var dbOrderItemTax = FaireBrandOrderItemTaxQueries.findOrNull(
            session = session,
            name = orderItemTax.name!!,
            dbFaireBrandOrderItemId = dbOrderItem.id,
        )

        val country = orderItemTax.country?.let { Country.Companion.fromIsoCode(it) }
        val state = LegacyStateOrProvince.Companion.from(orderItemTax.state)

        if (dbOrderItemTax == null) {
            dbOrderItemTax = DbFaireTaxItem(
                name = orderItemTax.name!!,
                retailerAmount = orderItemTax.retailerAmount!!,
                brandAmount = orderItemTax.brandAmount!!,
                brandAdjustmentAmountMinor = orderItemTax.brandAdjustmentAmountMinor!!,
                adjustmentAmountCents = orderItemTax.adjustmentAmountCents!!,
                country = country,
                state = state,
                informationalOnly = orderItemTax.informationalOnly!!,
                faireBrandOrderItem = dbOrderItem,
                refundedAmountCents = orderItemTax.refundedAmountCents!!,
                taxRate = orderItemTax.taxRate!!.toBigDecimal(),
                taxType = orderItemTax.taxType!!,
                taxableItemType = orderItemTax.taxableItemType!!,
                faireBrandOrder = dbBrandOrder,
                initialBrandOrderToken = orderItemTax.initialBrandOrderToken?.toToken(),
                brandTaxTreatment = orderItemTax.brandTaxTreatment!!,
            )
            session.save(dbOrderItemTax)
            dbOrderItem.addTax(dbOrderItemTax)
        } else {
            dbOrderItemTax.retailerAmount = orderItemTax.retailerAmount!!
            dbOrderItemTax.brandAmount = orderItemTax.brandAmount!!
            dbOrderItemTax.brandAdjustmentAmountMinor = orderItemTax.brandAdjustmentAmountMinor!!
            dbOrderItemTax.adjustmentAmountCents = orderItemTax.adjustmentAmountCents!!
            dbOrderItemTax.country = country
            dbOrderItemTax.state = state
            dbOrderItemTax.informationalOnly = orderItemTax.informationalOnly!!
            dbOrderItemTax.refundedAmountCents = orderItemTax.refundedAmountCents!!
            dbOrderItemTax.taxRate = orderItemTax.taxRate!!.toBigDecimal()
            dbOrderItemTax.taxType = orderItemTax.taxType
            dbOrderItemTax.taxableItemType = orderItemTax.taxableItemType!!
            dbOrderItemTax.initialBrandOrderToken = orderItemTax.initialBrandOrderToken?.toToken()

            session.update(dbOrderItemTax)
        }
        return dbOrderItemTax
    }

    private fun softDeleteOrphanedTaxItems(
        session: WriteSession,
        existingItems: List<DbFaireTaxItem>,
        newItems: List<InternalOrderItem.InternalTaxItem>,
    ) {
        val orphanedItems = findOrphanedTaxItems(session, existingItems, newItems)

        for (orphanedItem in orphanedItems) {
            orphanedItem.deleted = true
            session.save(orphanedItem)
        }
    }

    private fun findOrphanedTaxItems(
        session: ReadSession,
        existingItems: List<DbFaireTaxItem>,
        newItems: List<InternalOrderItem.InternalTaxItem>,
    ): List<DbFaireTaxItem> {
        if (existingItems.isEmpty()) {
            return listOf()
        }

        val newTokenSet = newItems.mapToSet { Pair(it.name, it.taxType) }
        return existingItems.filterNot { Pair(it.name, it.taxType) in newTokenSet }
    }

    private fun saveCustomizations(
        session: WriteSession,
        customizations: List<InternalOrderItem.Customization>,
        dbBrandOrderItem: DbFaireBrandOrderItem,
    ) {
        softDeleteOrphanedCustomizations(
            session,
            dbBrandOrderItem.getCustomizations(includeDeleted = false),
            customizations,
        )

        val upsertedCustomizations = mutableListOf<DbFaireBrandOrderItemCustomization>()
        for (customization in customizations) {
            upsertedCustomizations.add(saveCustomization(session, customization, dbBrandOrderItem))
        }
        dbBrandOrderItem.setCustomizations(upsertedCustomizations)
    }

    private fun saveCustomization(
        session: WriteSession,
        customization: InternalOrderItem.Customization,
        dbOrderItem: DbFaireBrandOrderItem,
    ): DbFaireBrandOrderItemCustomization {
        val dbCustomization = FaireBrandOrderItemCustomizationQueries.findByTokenOrNull(
            session,
            customization.token!!.toToken(),
        )?.apply {
            this.type = customization.type!!
            this.value = customization.value_!!
            this.label = customization.label
            this.fileUrl = customization.fileUrl
            this.deleted = false // undelete in case we find deleted customization is undeleted on Faire side.
        } ?: DbFaireBrandOrderItemCustomization(
            customization.token!!.toToken(),
            customization.type!!,
            customization.value_!!,
            customization.label,
            customization.fileUrl,
            dbOrderItem,
        )

        session.save(dbCustomization)
        return dbCustomization
    }

    private fun saveDiscount(
        session: WriteSession,
        discount: InternalBrandDiscount,
        dbBrandOrder: DbFaireBrandOrder,
        dbDiscountsByToken: Map<Token<BRAND_DISCOUNT>, DbFaireDiscount>,
    ): DbFaireDiscount {
        val dbDiscount = dbDiscountsByToken[discount.token?.toToken()] ?: DbFaireDiscount(
            InternalBrandDiscount(
                token = discount.token!!,
                type = discount.type,
                includesFreeShipping = discount.includesFreeShipping!!,
            ),
            dbBrandOrder,
        )

        dbDiscount.apply {
            type = discount.type!!
            code = discount.code
            flatAmount = discount.amount?.amountCents?.let { moneyOf(it, dbBrandOrder.currency) }
            percentage = discount.bps?.div(100.0)
            includes_free_shipping = discount.includesFreeShipping!!
            deleted = false
        }
        session.save(dbDiscount)

        return dbDiscount
    }

    private fun saveItemDiscount(
        session: WriteSession,
        discount: InternalBrandDiscount,
        dbBrandOrderItem: DbFaireBrandOrderItem,
    ): DbFaireBrandOrderItemDiscount {
        val dbDiscount = FaireOrderItemDiscountQueries.findByTokenOrNull(
            session,
            discount.token!!,
        ) ?: DbFaireBrandOrderItemDiscount(discount, dbBrandOrderItem)
        session.save(dbDiscount)

        return dbDiscount
    }

    private fun softDeleteOrphanedOrderItems(
        session: WriteSession,
        existingItems: List<DbFaireBrandOrderItem>,
        newItems: List<InternalOrderItem>,
    ) {
        val orphanedItems = findOrphanedOrderItems(session, existingItems, newItems)

        for (orphanedItem in orphanedItems) {
            orphanedItem.deleted = true
            session.save(orphanedItem)
        }
    }

    private fun softDeleteOrphanedShipments(
        session: WriteSession,
        dbExistingShipments: List<DbFaireBrandShipment>,
        newShipments: List<InternalShipment>,
    ) {
        val orphanedShipments = findOrphanedShipments(session, dbExistingShipments, newShipments)

        for (orphanedShipment in orphanedShipments) {
            orphanedShipment.deleted = true
            session.update(orphanedShipment)
        }
    }

    private fun softDeleteOrphanedCustomizations(
        session: WriteSession,
        existingCustomizations: List<DbFaireBrandOrderItemCustomization>,
        newCustomization: List<InternalOrderItem.Customization>,
    ) {
        val orphanedCustomizations = findOrphanedCustomizations(session, existingCustomizations, newCustomization)

        for (orphanedCustomization in orphanedCustomizations) {
            orphanedCustomization.deleted = true
            session.save(orphanedCustomization)
        }
    }

    private fun softDeleteOrphanedDiscounts(
        session: WriteSession,
        existingDiscounts: Set<DbFaireDiscount>,
        newDiscounts: List<InternalBrandDiscount>,
    ) {
        val orphanedDiscounts = findOrphanedDiscounts(session, existingDiscounts, newDiscounts)

        for (orphanedDiscount in orphanedDiscounts) {
            orphanedDiscount.deleted = true
            session.save(orphanedDiscount)
        }
    }

    private fun softDeleteOrphanedItemDiscounts(
        session: WriteSession,
        existingDiscounts: Set<DbFaireBrandOrderItemDiscount>,
        newDiscounts: List<InternalBrandDiscount>,
    ) {
        val orphanedDiscounts = findOrphanedItemDiscounts(session, existingDiscounts, newDiscounts)

        for (orphanedDiscount in orphanedDiscounts) {
            orphanedDiscount.deleted = true
            session.save(orphanedDiscount)
        }
    }

    private fun findOrphanedOrderItems(
        session: ReadSession,
        existingItems: List<DbFaireBrandOrderItem>,
        newItems: List<InternalOrderItem>,
    ): List<DbFaireBrandOrderItem> {
        if (existingItems.isEmpty()) {
            return listOf()
        }

        val newTokenSet = newItems.mapToSet { it.token }
        return existingItems.filterNot { it.token.id in newTokenSet }
    }

    private fun findOrphanedShipments(
        session: ReadSession,
        existingShipments: List<DbFaireBrandShipment>,
        newShipments: List<InternalShipment>,
    ): List<DbFaireBrandShipment> {
        if (existingShipments.isEmpty()) {
            return listOf()
        }

        val newTokenSet = newShipments.mapToSet { it.token }
        return existingShipments.filterNot { it.token.id in newTokenSet }
    }

    private fun findOrphanedCustomizations(
        session: ReadSession,
        existingCustomizations: List<DbFaireBrandOrderItemCustomization>,
        newCustomizations: List<InternalOrderItem.Customization>,
    ): List<DbFaireBrandOrderItemCustomization> {
        if (existingCustomizations.isEmpty()) {
            return listOf()
        }

        val newTokenSet = newCustomizations.mapToSet { it.token }
        return existingCustomizations.filterNot { it.token.id in newTokenSet }
    }

    private fun findOrphanedDiscounts(
        session: ReadSession,
        existingDiscounts: Set<DbFaireDiscount>,
        newDiscounts: List<InternalBrandDiscount>,
    ): List<DbFaireDiscount> {
        if (existingDiscounts.isEmpty()) {
            return listOf()
        }

        val newTokenSet = newDiscounts.mapToSet { it.token }
        return existingDiscounts.filterNot { it.token.id in newTokenSet }
    }

    private fun findOrphanedItemDiscounts(
        session: ReadSession,
        existingDiscounts: Set<DbFaireBrandOrderItemDiscount>,
        newDiscounts: List<InternalBrandDiscount>,
    ): List<DbFaireBrandOrderItemDiscount> {
        if (existingDiscounts.isEmpty()) {
            return listOf()
        }

        val newTokenSet = newDiscounts.mapToSet { it.token }
        return existingDiscounts.filterNot { it.token.id in newTokenSet }
    }
}
