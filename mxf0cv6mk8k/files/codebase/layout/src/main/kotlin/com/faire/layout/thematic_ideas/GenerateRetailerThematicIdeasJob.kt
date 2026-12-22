package com.faire.layout.thematic_ideas

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.jobqueue.RetailerMqJob
import com.faire.retailers.thematic_ideas.ThematicIdeasGenerationData

class GenerateRetailerThematicIdeasJob(
    private val retailerToken: Token<RETAILER>,
    val generationData: ThematicIdeasGenerationData = ThematicIdeasGenerationData(),
) : RetailerMqJob() {
    override fun retailerToken(): Token<RETAILER> = retailerToken
}
