package com.faire.layout_compiler.producers

import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.search.brands.BrandExclusionRule
import com.faire.search.brands.createRulesForRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class BrandExclusionRulesProducer @Inject internal constructor(
    private val brandExclusionRuleFactories: Set<BrandExclusionRule.Factory>,
) : Producer {
    @Produces
    fun produces(
        context: LayoutCompilerContext,
    ): Set<BrandExclusionRule> {
        return brandExclusionRuleFactories.createRulesForRetailer(context.retailerTokenOptional)
    }
}
