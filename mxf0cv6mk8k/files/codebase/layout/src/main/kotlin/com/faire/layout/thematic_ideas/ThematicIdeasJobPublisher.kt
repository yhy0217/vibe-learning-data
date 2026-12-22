package com.faire.layout.thematic_ideas

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobWithPublishAt
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.retailers.thematic_ideas.ThematicIdeasCoreSetting.BATCH_THEMATIC_IDEAS_GENERATION_CHUNK_SIZE
import com.faire.retailers.thematic_ideas.ThematicIdeasGenerationData
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MINUTES_BETWEEN_PUBLISHES = 1

@Singleton
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class ThematicIdeasJobPublisher @Inject constructor(
    private val clock: Clock,
    private val settings: Settings,
    private val jobPublisher: JobPublisher,
) {
    fun publishStaggered(generationDataByRetailer: Map<Token<RETAILER>, ThematicIdeasGenerationData>) {
        generationDataByRetailer.entries.toList()
            .chunked(settings.get(BATCH_THEMATIC_IDEAS_GENERATION_CHUNK_SIZE))
            .forEachIndexed { index, chunk ->
                val publishAt = clock.currentDateTime().plusMinutes(index * MINUTES_BETWEEN_PUBLISHES)
                jobPublisher.delayedPublishInBatch(
                    chunk.map { (retailerToken, generationData) ->
                        JobWithPublishAt(
                            job = GenerateRetailerThematicIdeasJob(
                                retailerToken = retailerToken,
                                generationData = generationData,
                            ),
                            publishAt = publishAt,
                        )
                    },
                )
            }
    }
}
