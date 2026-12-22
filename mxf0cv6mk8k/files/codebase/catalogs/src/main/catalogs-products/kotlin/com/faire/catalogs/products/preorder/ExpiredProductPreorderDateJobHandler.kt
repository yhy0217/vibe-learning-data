package com.faire.catalogs.products.preorder

import com.faire.api.BadRequestException
import com.faire.api.ForbiddenException
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.product_based_collections.exceptions.ProductBasedCollectionValidationException
import com.faire.catalogs.products.preorder.jobs.ExpiredProductPreorderDateJob
import com.faire.catalogs.products.preorder.service.ExpiredPreorderDeactivationCalculator
import com.faire.catalogs.products.preorder.service.OptionLevelDeactivationAction
import com.faire.catalogs.products.preorder.service.ProductLevelDeactivationAction
import com.faire.catalogs.products.service.InternalProductManager
import com.faire.catalogs.products.service.ProductOptionOrderabilityUtils
import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductCreationSource.Companion.PRODUCT_MANAGEMENT_SYSTEM_SOURCE
import com.faire.product.ProductUpdate
import com.faire.product.exceptions.ProductValidationException
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.Product.State.NOT_FOR_SALE
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.product.BrandProductUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PREORDERS)

private const val PRODUCT_TOKEN = "productToken"
private const val BRAND_TOKEN = "brandToken"

/**
 * This job handler processes deactivations of products that have expired pre order dates
 */
@Singleton
@TagProductArea(ProductArea.PREORDERS)
internal class ExpiredProductPreorderDateJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val internalProductManager: InternalProductManager,
    private val wireAdapter: WireAdapter,
    private val clock: Clock,
) : JobHandler<ExpiredProductPreorderDateJob> {

    override fun handle(job: ExpiredProductPreorderDateJob): JobRun {
        job.productTokens.chunked(PRODUCT_BATCH_SIZE) { productTokensChunk ->
            transactor.callPrimary { session ->
                val dbProducts = fetchProducts(session, job.brandToken, productTokensChunk)

                for (dbProduct in dbProducts) {
                    val mdcMap = mapOf(
                        BRAND_TOKEN to job.brandToken,
                        PRODUCT_TOKEN to dbProduct.token,
                    )

                    if (ProductOptionOrderabilityUtils.isProductMixed(session, dbProduct)) {
                        processOptionLevel(session, dbProduct, mdcMap)
                    } else {
                        processProductLevel(session, dbProduct, mdcMap)
                    }
                }
            }
        }

        return JobRun.done()
    }

    private fun fetchProducts(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productTokens: List<Token<PRODUCT>>,
    ): List<DbCatalogProduct> {
        return session.createYawnCriteria(DbCatalogProductTable) { products ->
            addEq(products.brandToken, brandToken)
            addEq(products.states.lifecycleState, PUBLISHED)
            addEq(products.orderability.isPreorderable, true)
            // List size is limited to 10 by enqueuing task
            addIn(products.token, productTokens)
        }.list()
    }

    private fun processOptionLevel(session: WriteSession, dbProduct: DbCatalogProduct, mdcMap: Map<String, Any>) {
        val possibleOptionsToUpdate = dbProduct.getNonDeletedOptions()
            .filter { it.states.isPublished }
        val now = clock.currentDateTime()
        val dbProductOptionsToDeactivateMap = possibleOptionsToUpdate.filter { option ->
            ExpiredPreorderDeactivationCalculator.isOptionPastExpiration(
                expectedShipDate = option.orderability.expectedShipDate,
                expectedShipWindowDays = option.orderability.expectedShipWindowDays,
                stopSellingAt = option.stopSellingAt,
                now = now,
            )
        }.associateBy { it.token }

        if (dbProductOptionsToDeactivateMap.isEmpty()) {
            logger.info("Skipping product which does not meet any expiration criteria", mdcMap)
        } else {
            deactivateOptionLevel(session, dbProductOptionsToDeactivateMap, dbProduct, mdcMap)
        }
    }

    private fun processProductLevel(session: WriteSession, dbProduct: DbCatalogProduct, mdcMap: Map<String, Any>) {
        val stopSellingAt = dbProduct.getNonDeletedOptions().first().stopSellingAt
        if (stopSellingAt == null
            || ExpiredPreorderDeactivationCalculator.isPastStopSellingAt(stopSellingAt, clock.currentDateTime())
        ) {
            deactivateProductLevel(session, dbProduct, mdcMap)
        } else {
            logger.info("Skipping product which does not meet any expiration criteria", mdcMap)
        }
    }

    private fun deactivateProductLevel(session: WriteSession, dbProduct: DbCatalogProduct, mdcMap: Map<String, Any>) {
        val product = wireAdapter.toWire(dbProduct).toBrandProductUpdate()

        val action = ExpiredPreorderDeactivationCalculator.determineProductLevelAction(
            keepActivePastOrderByDate = product.keepActivePastOrderByDate == true,
            expectedShipDate = product.expectedShipDate?.let { DateTimes.fromMillis(it) },
            expectedShipWindowDays = product.expectedShipWindowDays?.toInt(),
            now = clock.currentDateTime(),
        )

        val productUpdate = when (action) {
            ProductLevelDeactivationAction.SKIP_FUTURE_SHIP_WINDOW_END -> {
                // Ship window end is still in the future - no update needed to avoid validation errors on past start date
                logger.info("Skipping product with future ship window end", mdcMap)
                return
            }

            ProductLevelDeactivationAction.CONVERT_TO_IMMEDIATE -> {
                // Products that are marked to keep active need to transition from preorder to immediate order instead
                // of deactivation.
                val updatedOptions = product.options.map { option ->
                    option.copy(
                        orderabilityType = IMMEDIATE,
                        expectedShipDate = null,
                        stopSellingAt = null,
                    )
                }

                ProductUpdate(
                    product = product.copy(
                        preorderable = false,
                        keepActivePastOrderByDate = null,
                    ),
                    optionsToCreate = listOf(),
                    optionsToUpdate = updatedOptions,
                    clearExpectedShipDate = true,
                    clearOrderByDate = true,
                )
            }

            ProductLevelDeactivationAction.UNPUBLISH -> {
                product.copy(
                    state = NOT_FOR_SALE, // TODO (Raf): remove
                    lifecycleState = UNPUBLISHED,
                )
                    .toProductOnlyUpdate()
            }
        }

        try {
            // don't let 1 bad product stop the backfill
            internalProductManager.updateProductInSessionInternal(
                session = session,
                updateProductRequest = productUpdate,
                source = PRODUCT_MANAGEMENT_SYSTEM_SOURCE,
            )
        } catch (e: BadRequestException) {
            logger.error(e, "Cannot deactivate product", mdcMap)
        } catch (fe: ForbiddenException) {
            logger.info(fe, "Cannot deactivate product - brand invoice constraint", mdcMap)
        } catch (pve: ProductValidationException) {
            logger.info(pve, "Cannot deactivate product - product validation constraint", mdcMap)
        } catch (pbcv: ProductBasedCollectionValidationException) {
            logger.info(pbcv, "Cannot deactivate product - product based collection constraint", mdcMap)
        }
    }

    private fun deactivateOptionLevel(
        session: WriteSession,
        dbProductOptionMap: Map<Token<PRODUCT_OPTION>, DbCatalogProductOption>,
        dbProduct: DbCatalogProduct,
        mdcMap: Map<String, Any>,
    ) {
        val product = wireAdapter.toWire(dbProduct).toBrandProductUpdate()
        val productOptions = product.options

        var unpublishedProductOptionCount = 0
        val updatedProductOptions = productOptions.filter { it.token?.toToken() in dbProductOptionMap }.mapNotNull { option ->
            val action = ExpiredPreorderDeactivationCalculator.determineOptionLevelAction(
                hasStopSellingAt = option.stopSellingAt != null,
                orderabilityType = option.orderabilityType,
                expectedShipDate = option.expectedShipDate?.let { DateTimes.fromMillis(it) },
                expectedShipWindowDays = option.expectedShipWindowDays?.toInt(),
                now = clock.currentDateTime(),
            )

            when (action) {
                // Keep PREORDER and avoid updating to prevent modifying dates.
                OptionLevelDeactivationAction.NO_CHANGE -> null

                // Options that have no stopSellingAt need to transition from preorder to immediate order
                // instead of deactivation.
                OptionLevelDeactivationAction.CONVERT_TO_IMMEDIATE -> option.copy(
                    orderabilityType = IMMEDIATE,
                    expectedShipDate = null,
                    expectedShipWindowDays = 0,
                    stopSellingAt = null,
                )

                OptionLevelDeactivationAction.UNPUBLISH -> {
                    unpublishedProductOptionCount++
                    option.copy(lifecycleState = UNPUBLISHED)
                }
            }
        }

        val publishedOptionCount = productOptions.count { it.lifecycleState == PUBLISHED }
        val shouldUnpublishProduct = publishedOptionCount == unpublishedProductOptionCount

        val productUpdate = if (shouldUnpublishProduct) {
            product.copy(lifecycleState = UNPUBLISHED)
                .toProductOnlyUpdate()
        } else {
            ProductUpdate(
                product = product.copy(
                    keepActivePastOrderByDate = null,
                ),
                optionsToUpdate = updatedProductOptions,
                clearExpectedShipDate = false,
                clearOrderByDate = false,
            )
        }

        try {
            // don't let 1 bad product stop the backfill
            internalProductManager.updateProductInSessionInternal(
                session = session,
                updateProductRequest = productUpdate,
                source = PRODUCT_MANAGEMENT_SYSTEM_SOURCE,
            )
        } catch (e: BadRequestException) {
            logger.error(e, "Cannot deactivate product", mdcMap)
        } catch (fe: ForbiddenException) {
            logger.info(fe, "Cannot deactivate product - brand invoice constraint", mdcMap)
        } catch (pve: ProductValidationException) {
            logger.info(pve, "Cannot deactivate product - product validation constraint", mdcMap)
        }
    }

    companion object {
        const val PRODUCT_BATCH_SIZE = 10
    }
}

private fun BrandProductUpdate.toProductOnlyUpdate(): ProductUpdate {
    return ProductUpdate(
        product = copy(options = listOf()),
        optionsToCreate = listOf(),
        optionsToUpdate = listOf(),
        clearExpectedShipDate = false,
        clearOrderByDate = false,
    )
}
