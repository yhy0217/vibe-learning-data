package com.faire.layout.replication

import com.faire.common.TokenType.STYLE_QUIZ
import com.faire.common.mapToSet
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbStyleQuiz
import com.faire.retailers.LayoutApparelRetailerDefinition
import com.faire.retailers.StyleQuizEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.LAYOUT_SERVICE)
@Singleton
internal class StyleQuizEventConsumer @Inject constructor(
    private val apparelRetailerDefinition: LayoutApparelRetailerDefinition,
) :
    BatchReplicatedExposedEntityEventConsumer<DbStyleQuiz, StyleQuizEvent, STYLE_QUIZ>() {
    override fun shouldConsume(event: StyleQuizEvent): Boolean {
        return event.isForDefaultStore == true && super.shouldConsume(event)
    }

    override fun afterCommit(events: List<StyleQuizEvent>) {
        val retailerTokens = events.mapToSet { it.retailerToken }
        apparelRetailerDefinition.invalidateCache(retailerTokens)
    }
}
