package com.faire.layout_compiler.producers

import com.faire.layout_compiler.ComponentRecommenderDataDynamoProvider
import com.faire.layout_compiler.IdentifierBasedComponentRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.producers.FetchedRecommenderDataFromDbProducer.FetchedRecommenderData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

// TODO: When component recommenders are fully integrated, this producer will enable
//  offline calculation of RecommenderData similar to LayoutElement calculation
@RunOnRequestThread
@Singleton
class ComponentRecommenderForCalculationProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        layoutCompilerContext: LayoutCompilerContext,
        fetchedRecommenderData: FetchedRecommenderData,
    ): List<IdentifierBasedComponentRecommender<out RecommenderData, out RecommenderData>> {
        if (!fetchedRecommenderData.needRegeneration ||
            layoutCompilerContext.identifier == ComponentRecommenderDataDynamoProvider.GLOBAL
        ) {
            return listOf()
        }

        return layoutCompilerContext.layoutCompiler?.identifierBasedRecommenders ?: listOf()
    }

    @Qualifier
    @Target(AnnotationTarget.VALUE_PARAMETER)
    @Retention(AnnotationRetention.RUNTIME)
    annotation class ComponentRecommendersForCalculation
}
