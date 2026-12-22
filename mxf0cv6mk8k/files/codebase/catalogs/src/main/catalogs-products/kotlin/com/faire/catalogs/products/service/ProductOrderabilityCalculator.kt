package com.faire.catalogs.products.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.products.ProductOrderabilityConstants.PREORDER_FROM_OPTIONS_EXCLUDED_SOURCES
import com.faire.catalogs.products.entities.ProductUpdateStatus
import com.faire.catalogs.products.entities.ProductUpdateStatus.Companion.OnlyProductUpdates
import com.faire.catalogs.products.entities.ProductUpdateStatus.NoUpdates
import com.faire.catalogs.products.validation.service.ValidatedProductData
import com.faire.common.DateTimes
import com.faire.common.toDateTime
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ShippingWindow
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.persistence.WriteSession
import com.faire.product.StopSellingAtCalculator
import com.faire.product.setTimeForPreorderDates
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.Days

private val logger = Logger.getLogger(ProductArea.PREORDERS)

@Singleton
internal class ProductOrderabilityCalculator @Inject constructor() {
    /**
     * Sets the Option-level orderability fields based off the either the Product-level fields or off of the
     * ProductOption proto. This needs to be called after the Product-level orderability fields are set
     * i.e [Product.expectedShipDate]. This is because we need info from [DbCatalogProduct] to set [ProductOption.stopSellingAt]
     */
    fun setProductOptionOrderabilityFields(
        session: WriteSession,
        protoOption: BrandProductOptionUpdate,
        dbProduct: DbCatalogProduct,
        dbProductOption: DbCatalogProductOption,
        createdWith: Product.CreatedWith?,
        updateMask: FieldMaskTree<BrandProductOptionUpdate>,
    ) {
        if (shouldSetOrderabilityFieldsFromOptions(createdWith)) {
            setProductOptionOrderabilityFieldsFromProto(session, protoOption, dbProductOption, updateMask)
        } else {
            setProductOptionOrderabilityFieldsFromProduct(session, dbProduct, dbProductOption)
        }
    }

    fun setProductOrderabilityFields(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        product: ValidatedProductData,
        createdWith: Product.CreatedWith?,
        updateMask: FieldMaskTree<BrandProductUpdate>,
    ) {
        if (updateMask.contains(BrandProductUpdate::orderByDate)) {
            if (product.orderByDate != null) {
                logger.warn("OrderByDate is not supported for product ${dbProduct.token} updated with $createdWith")
            }
            dbProduct.brandAvailability.orderByDate = product.orderByDate?.toDateTime()?.setTimeForPreorderDates()
        }
        if (!shouldSetOrderabilityFieldsFromOptions(createdWith)) {
            setProductExpectedShipWindow(
                session = session,
                dbProduct = dbProduct,
                expectedShipDate = product.expectedShipDate,
                expectedShipWindowDays = product.expectedShipWindowDays,
                updateMask = updateMask,
            )
        }
        // if we should set the orderability fields from the options, then we need to wait until the options are merged.
        // [recomputeProductOrderabilityFields] will handle this.
    }

    /**
     * Must run after the options are updated.
     */
    fun maybeRecomputeProductOrderabilityFields(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
    ): ProductUpdateStatus {
        if (!shouldSetOrderabilityFieldsFromOptions(createdWith = null)) return NoUpdates
        return recomputeProductOrderAbilityFields(session, dbProduct)
    }

    private fun recomputeProductOrderAbilityFields(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
    ): ProductUpdateStatus {
        // [ProductOption.state] is set to null if it is not backordered.
        val preorderOptions = dbProduct.getNonDeletedOptions()
            .asSequence()
            .filter { it.states.state != SALES_PAUSED && it.states.lifecycleState == PUBLISHED }
            .filter { it.orderability.isPreorder() }
            .toList()

        return if (preorderOptions.isEmpty()) {
            setImmediateProductOptionOrderabilityFields(session, dbProduct)
        } else {
            setPreorderProductOptionOrderabilityFields(
                session = session,
                dbProduct = dbProduct,
                preorderOptions = preorderOptions,
                getShippingWindow = { it.orderability.getExpectedShipWindow() },
                getStopSellingAt = { it.stopSellingAt?.millis },
            )
        }
    }

    private fun shouldSetOrderabilityFieldsFromOptions(
        createdWith: Product.CreatedWith?,
    ): Boolean {
        return createdWith !in PREORDER_FROM_OPTIONS_EXCLUDED_SOURCES
    }

    private fun setProductOptionOrderabilityFieldsFromProduct(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        dbProductOption: DbCatalogProductOption,
    ) {
        val preorderable = dbProduct.orderability.isPreorderable

        dbProductOption.orderability.orderabilityType = if (preorderable) PREORDER else IMMEDIATE
        dbProductOption.orderability.expectedShipDate =
            dbProduct.orderability.expectedShipDate.takeIf { preorderable }
        dbProductOption.orderability.expectedShipWindowDays =
            dbProduct.orderability.expectedShipWindowDays.takeIf { preorderable }
        dbProductOption.stopSellingAt = StopSellingAtCalculator.calculateStopSellingAt(
            preorderable = preorderable,
            keepActivePastOrderByDate = dbProduct.brandAvailability.keepActivePastOrderByDate,
            expectedShipDate = dbProduct.orderability.expectedShipDate,
            orderByDate = dbProduct.brandAvailability.orderByDate,
        )
    }

    private fun setProductOptionOrderabilityFieldsFromProto(
        session: WriteSession,
        protoOption: BrandProductOptionUpdate,
        dbProductOption: DbCatalogProductOption,
        updateMask: FieldMaskTree<BrandProductOptionUpdate>,
    ) {
        val preorderable = if (updateMask.contains(BrandProductOptionUpdate::orderabilityType)) {
            protoOption.orderabilityType == PREORDER
        } else {
            dbProductOption.orderability.isPreorder()
        }
        if (updateMask.contains(BrandProductOptionUpdate::orderabilityType)) {
            dbProductOption.orderability.orderabilityType = protoOption.orderabilityType ?: IMMEDIATE
        }

        if (updateMask.contains(BrandProductOptionUpdate::expectedShipDate) ||
            updateMask.contains(BrandProductOptionUpdate::expectedShipWindowDays)
        ) {
            val expectedShipDate = if (updateMask.contains(BrandProductOptionUpdate::expectedShipDate)) {
                protoOption.expectedShipDate.takeIf { preorderable }
            } else {
                dbProductOption.orderability.expectedShipDate?.millis
            }

            val expectedShipWindowDays = if (updateMask.contains(BrandProductOptionUpdate::expectedShipWindowDays)) {
                protoOption.expectedShipWindowDays.takeIf { preorderable }
            } else {
                dbProductOption.orderability.expectedShipWindowDays?.toLong()
            }
            setProductOptionExpectedShipWindow(session, dbProductOption, expectedShipDate, expectedShipWindowDays)
        }

        if (updateMask.contains(BrandProductOptionUpdate::stopSellingAt)) {
            val stopSellingAt = protoOption.stopSellingAt.takeIf { preorderable }
            dbProductOption.stopSellingAt = stopSellingAt?.let { DateTimes.fromMillis(it).setTimeForPreorderDates() }
        }
    }

    private fun setImmediateProductOptionOrderabilityFields(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
    ): ProductUpdateStatus {
        val orderability = dbProduct.orderability
        if (!orderability.isPreorderable &&
            orderability.expectedShipDate == null &&
            orderability.expectedShipWindowDays == null
        ) {
            return NoUpdates
        }

        dbProduct.orderability.isPreorderable = false
        dbProduct.orderability.expectedShipDate = null
        dbProduct.orderability.expectedShipWindowDays = null
        return OnlyProductUpdates
    }

    private fun <T> setPreorderProductOptionOrderabilityFields(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        preorderOptions: List<T>,
        getShippingWindow: (T) -> ShippingWindow?,
        getStopSellingAt: (T) -> Long?,
    ): ProductUpdateStatus {
        val firstPreorderOption = preorderOptions.first()
        val firstPreorderOptionShippingWindow = getShippingWindow(firstPreorderOption)
        var earliestShippingWindow: ShippingWindow? = firstPreorderOptionShippingWindow
        var latestShippingWindow: ShippingWindow? = firstPreorderOptionShippingWindow
        var shouldKeepSelling = getStopSellingAt(firstPreorderOption) == null

        for (optionIdx in 1 until preorderOptions.size) {
            val preorderOption = preorderOptions[optionIdx]
            shouldKeepSelling = shouldKeepSelling && getStopSellingAt(preorderOption) == null

            val shippingWindow = getShippingWindow(preorderOption) ?: continue

            if (earliestShippingWindow != null && shippingWindow < earliestShippingWindow) {
                earliestShippingWindow = shippingWindow
            } else if (latestShippingWindow != null && shippingWindow > latestShippingWindow) {
                latestShippingWindow = shippingWindow
            }
        }

        val earliestExpectedShipDate = earliestShippingWindow?.start?.setTimeForPreorderDates()
        val latestExpectedShipDate = latestShippingWindow?.end?.setTimeForPreorderDates()

        val expectedShipWindowDays = if (earliestExpectedShipDate == null || latestExpectedShipDate == null) {
            null
        } else {
            Days.daysBetween(earliestExpectedShipDate, latestExpectedShipDate).days
        }

        val orderability = dbProduct.orderability
        if (orderability.isPreorderable &&
            orderability.expectedShipDate == earliestExpectedShipDate &&
            orderability.expectedShipWindowDays == expectedShipWindowDays &&
            dbProduct.brandAvailability.keepActivePastOrderByDate == shouldKeepSelling
        ) {
            return NoUpdates
        }
        dbProduct.brandAvailability.orderByDate = preorderOptions.mapNotNull { getStopSellingAt(it) }.minOrNull()
            ?.toDateTime()?.setTimeForPreorderDates()
        dbProduct.orderability.isPreorderable = true
        dbProduct.orderability.expectedShipDate = earliestExpectedShipDate
        dbProduct.orderability.expectedShipWindowDays = expectedShipWindowDays
        dbProduct.brandAvailability.keepActivePastOrderByDate = shouldKeepSelling
        return OnlyProductUpdates
    }

    private fun setProductOptionExpectedShipWindow(
        session: WriteSession,
        dbProductOption: DbCatalogProductOption,
        expectedShipDate: Long?,
        expectedShipWindowDays: Long?,
    ) {
        if (expectedShipDate == null) {
            dbProductOption.orderability.expectedShipDate = null
            dbProductOption.orderability.expectedShipWindowDays = null
        } else {
            val normalized = DateTimes.fromMillis(expectedShipDate).setTimeForPreorderDates()
            ExpectedShipDateStorageValidator.requireStorableExpectedShipDate(
                normalized.millis,
                dbProductOption.orderability.expectedShipDate?.millis,
            )
            dbProductOption.orderability.expectedShipDate = normalized
            dbProductOption.orderability.expectedShipWindowDays = expectedShipWindowDays?.toInt() ?: 0
        }
    }

    private fun setProductExpectedShipWindow(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        expectedShipDate: Long?,
        expectedShipWindowDays: Long?,
        updateMask: FieldMaskTree<BrandProductUpdate>,
    ) {
        if (updateMask.contains(BrandProductUpdate::expectedShipDate) && expectedShipDate == null) {
            if (updateMask.contains(BrandProductUpdate::expectedShipWindowDays) && expectedShipWindowDays != null) {
                logger.warn("expectedShipWindowDays can only be set if expectedShipDate is non-null; ignoring")
            }
            dbProduct.orderability.expectedShipDate = null
            dbProduct.orderability.expectedShipWindowDays = null
            return
        }

        if (updateMask.contains(BrandProductUpdate::expectedShipDate)) {
            val normalized = DateTimes.fromMillis(expectedShipDate!!).setTimeForPreorderDates()
            ExpectedShipDateStorageValidator.requireStorableExpectedShipDate(
                normalized.millis,
                dbProduct.orderability.expectedShipDate?.millis,
            )
            dbProduct.orderability.expectedShipDate = normalized
        }

        if (updateMask.contains(BrandProductUpdate::expectedShipWindowDays)) {
            dbProduct.orderability.expectedShipWindowDays = expectedShipWindowDays?.toInt() ?: 0
        }
    }
}
