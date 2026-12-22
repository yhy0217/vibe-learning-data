package com.faire.catalogs.products.preorder.service

import com.faire.catalogs.persistence.entities.DbCatalogProductOptionTable
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.products.preorder.DeactivateExpiredPreorderProductsByBrandJobHandler
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.ProductOption
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class CatalogsDeactivateExpiredPreorderProductsByBrandDataLoader @Inject constructor() :
    DeactivateExpiredPreorderProductsByBrandJobHandler.DataLoader {
    override fun productsWithOptionsToDeactivate(
        session: ReadSession,
        brandToken: Token<BRAND>,
        now: DateTime,
    ): Set<Token<PRODUCT>> {
        return session.createYawnProjectedCriteria(DbCatalogProductTable) { products ->
            val options = join(products.options)
            addEq(products.orderability.isPreorderable, true)
            addEq(options.orderability.orderabilityType, ProductOption.OrderabilityType.PREORDER)
            addIsNotNull(options.stopSellingAt)
            addLt(options.stopSellingAt, ExpiredPreorderDeactivationCalculator.stopSellingAtDeactivationCutoff(now))
            addEq(products.states.lifecycleState, PUBLISHED)
            addEq(options.states.lifecycleState, PUBLISHED)
            addEq(products.brandToken, brandToken)
            project(products.token)
        }.set()
    }

    override fun productWithOptionsToConvertToImmediate(
        session: ReadSession,
        brandToken: Token<BRAND>,
        now: DateTime,
    ): Set<Token<PRODUCT>> {
        return session.createYawnProjectedCriteria(DbCatalogProductOptionTable) { productOptions ->
            val products = join(productOptions.product)
            addEq(products.orderability.isPreorderable, true)
            addEq(productOptions.orderability.orderabilityType, ProductOption.OrderabilityType.PREORDER)
            addIsNull(productOptions.stopSellingAt)
            addLt(
                productOptions.orderability.expectedShipDate,
                ExpiredPreorderDeactivationCalculator.expectedShipDateConversionCutoff(now),
            )
            addEq(products.states.lifecycleState, PUBLISHED)
            addEq(productOptions.states.lifecycleState, PUBLISHED)
            addEq(productOptions.brandToken, brandToken)
            project(productOptions.productToken)
        }.set()
    }
}
