package com.faire.trends.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.ProducerGraphExecutorQualifier
import com.faire.producers.api.Produces
import com.faire.proto.data.ViewLayout
import com.faire.trends.TrendsComponentsInput
import jakarta.inject.Qualifier

@ProducerGraph
@TagProductArea(ProductArea.TRENDS)
@TrendDetailsPageProducerGraphExecutor
@Dependency(SingleTrendProducer::class)
@Dependency(TrendDetailsBannerComponentProducer::class, BannerComponent::class)
@Dependency(TrendDetailsPageViewLayoutProducer::class)
@Dependency(TrendProducer::class)
@Dependency(TrendProductTokenProducer::class)
@Dependency(TrendTokenListProducer::class)
@Dependency(TrendsLeanProductTilesProducer::class)
@Dependency(TrendsTileWrapperComponentsProducer::class, TrendsTileWrapperComponentsProducerQualifier::class)
internal interface TrendDetailsLayoutProducerGraph : Producer {
    @Produces
    fun produces(
        @RequestId requestId: String,
        @ViewInstanceIdentifier viewInstanceIdentifier: String,
        trendsComponentsInput: TrendsComponentsInput,
    ): ViewLayout
}

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
internal annotation class RequestId

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
internal annotation class ViewInstanceIdentifier

@Qualifier
@ProducerGraphExecutorQualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS, AnnotationTarget.VALUE_PARAMETER)
internal annotation class TrendDetailsPageProducerGraphExecutor
