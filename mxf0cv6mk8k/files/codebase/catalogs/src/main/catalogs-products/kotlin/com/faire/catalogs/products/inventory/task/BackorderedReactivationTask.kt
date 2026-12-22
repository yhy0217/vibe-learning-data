package com.faire.catalogs.products.inventory.task

import com.faire.catalogs.persistence.entities.DbCatalogProductOptionTable
import com.faire.catalogs.products.sale_state.service.CatalogsProductBackorderer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product
import com.faire.tasks.Task
import com.faire.yawn.project.YawnProjection
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/**
 * BackorderedReactivationTask activates backordered product options that are ready to be marked as active.
 */
@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class BackorderedReactivationTask @Inject internal constructor(
    private val clock: Clock,
    private val productBackorderer: CatalogsProductBackorderer,
    private val transactor: Transactor,
) : Task {
    override fun doWork() {
        // TODO move the work to a job and have this task enqueue that job
        val tokensToActivate = fetchProductOptionTokensToReactivate(clock.currentDateTime())

        // Group options by product otherwise a backordered product with a ton of variations (ex: 10x10x10)
        // will reactivate (1000) times
        val productsWithOptionsMap = tokensToActivate.groupByTo(
            destination = mutableMapOf(),
            keySelector = { it.productToken },
            valueTransform = { it.optionToken },
        )
        for ((productToken, optionTokens) in productsWithOptionsMap) {
            productBackorderer.reactivateBackorderedOptions(productToken, optionTokens.toSet())
        }
    }

    private fun fetchProductOptionTokensToReactivate(currentDateTime: DateTime): List<ProductOptionInfo> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbCatalogProductOptionTable) { productOptions ->
                val products = join(productOptions.product)
                addEq(productOptions.states.lifecycleState, Product.LifecycleState.PUBLISHED)
                addEq(productOptions.states.state, Product.State.SALES_PAUSED)
                addLt(productOptions.states.backorderedUntilDate, currentDateTime)
                project(
                    BackorderedReactivationTask_ProductOptionInfoProjection.create(
                        productToken = productOptions.productToken,
                        optionToken = productOptions.token,
                        brandToken = products.brandToken,
                    ),
                )
            }.list()
        }
    }

    @YawnProjection
    data class ProductOptionInfo(
        val productToken: Token<PRODUCT>,
        val optionToken: Token<PRODUCT_OPTION>,
        val brandToken: Token<BRAND>,
    )
}
