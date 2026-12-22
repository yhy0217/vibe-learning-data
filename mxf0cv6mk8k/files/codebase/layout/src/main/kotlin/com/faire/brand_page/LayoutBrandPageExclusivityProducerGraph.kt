package com.faire.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.ProducerGraphExecutorQualifier
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.ExclusivityAgreementStateProducerGraph
import jakarta.inject.Qualifier

/**
 * The brand page's counterpart of the monolith's `RetailerBrandsExclusivityInformationProducerGraph`: the
 * [ExclusivityAgreementStateProducerGraph] nodes plus [LayoutRetailerBrandExclusivityBatchProducer], which reuses the
 * agreement and request rows the state was computed from instead of reading them again.
 */
@ProducerGraph
@TagProductArea(ProductArea.EXCLUSIVITY)
@LayoutBrandPageExclusivityExecutor
@Dependency(ExclusivityAgreementStateProducerGraph::class)
@Dependency(LayoutRetailerBrandExclusivityBatchProducer::class)
internal interface LayoutBrandPageExclusivityProducerGraph : Producer {
    @Produces
    fun produces(brandToken: Token<BRAND>): Map<Token<BRAND>, LayoutRetailerBrandExclusivity>
}

@Qualifier
@ProducerGraphExecutorQualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS, AnnotationTarget.VALUE_PARAMETER)
internal annotation class LayoutBrandPageExclusivityExecutor
