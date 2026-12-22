package com.faire.catalogs.products.sale_state.service

import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.service.ProductBrandAvailabilityManager
import com.faire.catalogs.products.service.ProductLifecycleStateService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.accessReplicatedAsNotNull
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.RETAILER_BACKORDERS)

@Singleton
internal class CatalogsProductBackorderer @Inject constructor(
    private val productBrandAvailabilityManager: ProductBrandAvailabilityManager,
    private val productLifecycleStateService: ProductLifecycleStateService,
    private val productSaleStateManager: ProductSaleStateManager,
    private val productSaleAndOrderabilityRecomputer: ProductSaleAndOrderabilityRecomputer,
    private val transactor: Transactor,
) {
    fun backorderOption(
        session: WriteSession,
        optionToken: Token<PRODUCT_OPTION>,
        backorderUntilDate: DateTime,
    ) {
        val dbOption = ProductOptionQueries.findByToken(session, optionToken)
        if (dbOption.orderability.isPreorder()) {
            logger.warn(
                "Skipping backorder for an option that is now pre-order",
                CustomLogDetails.metadata(
                    "productToken" to dbOption.productToken,
                    "optionToken" to optionToken,
                ),
            )
            return
        }

        val dbProduct = dbOption.product.accessReplicatedAsNotNull()

        // Backordering(an Order item) PUBLISHES the associated option, and sets the backorderedUntilDate
        // this makes the flow very confusing to brands, as this code is called from Order editing.
        productLifecycleStateService.updateOptionLifecycleState(session, dbOption, Product.LifecycleState.PUBLISHED)
        productSaleStateManager.maybeSetPublishedOptionForSale(
            session = session,
            dbOption = dbOption,
            backorderedUntilDate = backorderUntilDate.millis,
            shouldNotifyBackInStock = false,
        )
        session.update(dbOption)
        productBrandAvailabilityManager.recomputeProductOptionAvailability(
            session = session,
            dbProduct = dbProduct,
            dbProductOption = dbOption,
            backorderedUntilDate = backorderUntilDate,
        )

        productSaleAndOrderabilityRecomputer.recompute(
            session = session,
            dbProduct = dbProduct,
            shouldNotifyBackInStock = false,
        )
        productBrandAvailabilityManager.recomputeProductAvailability(session, dbProduct)
        session.update(dbProduct)
    }

    fun discontinueOption(
        session: WriteSession,
        optionToken: Token<PRODUCT_OPTION>,
    ) {
        val dbOption = ProductOptionQueries.findByToken(session, optionToken)
        val dbProduct = dbOption.product.accessReplicatedAsNotNull()

        // ignore DELETED options when discontinuing, as they are already not sold
        if (!dbOption.states.isDeleted) {
            productLifecycleStateService.updateOptionLifecycleState(
                session = session,
                dbOption = dbOption,
                lifecycleState = Product.LifecycleState.UNPUBLISHED,
            )
            productSaleAndOrderabilityRecomputer.recompute(
                session = session,
                dbProduct = dbProduct,
                shouldNotifyBackInStock = false,
            )
            session.update(dbOption)
            session.update(dbProduct)
        }
    }

    fun reactivateBackorderedOptions(productToken: Token<PRODUCT>, optionTokens: Set<Token<PRODUCT_OPTION>>) {
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val shouldNotifyBackInStock = !dbProduct.states.isForSale
            val dbOptionsToActivate = dbProduct.getNonDeletedOptions().filter { it.token in optionTokens }
            for (dbOption in dbOptionsToActivate) {
                productSaleStateManager.maybeSetPublishedOptionForSale(
                    session = session,
                    dbOption = dbOption,
                    backorderedUntilDate = null,
                    shouldNotifyBackInStock = !dbOption.states.isForSale,
                )

                productBrandAvailabilityManager.recomputeProductOptionAvailability(
                    session = session,
                    dbProduct = dbProduct,
                    dbProductOption = dbOption,
                    backorderedUntilDate = null,
                )
                session.update(dbOption)
            }
            productSaleAndOrderabilityRecomputer.recompute(
                session = session,
                dbProduct = dbProduct,
                shouldNotifyBackInStock = shouldNotifyBackInStock,
            )
            productBrandAvailabilityManager.recomputeProductAvailability(session, dbProduct)
            session.update(dbProduct)
        }
    }
}
