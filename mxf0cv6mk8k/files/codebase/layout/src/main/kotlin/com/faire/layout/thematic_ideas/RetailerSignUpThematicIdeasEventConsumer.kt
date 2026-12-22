package com.faire.layout.thematic_ideas

import com.faire.core.event.BatchEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.retailers.RetailerSignupThematicIdeasEvent
import com.faire.retailers.thematic_ideas.ThematicIdeasCoreSetting
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class RetailerSignUpThematicIdeasEventConsumer @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
) : BatchEventConsumer<RetailerSignupThematicIdeasEvent> {
    override fun consumeBatch(events: List<RetailerSignupThematicIdeasEvent>) {
        val enabledEvents = events.filter { event ->
            settings.get(
                event.retailerToken,
                ThematicIdeasCoreSetting.ENABLE_THEMATIC_IDEAS_GENERATION_ON_SIGNUP_FOR_RETAILER,
            )
        }
        if (enabledEvents.isEmpty()) return

        jobPublisher.publishInBatch(
            enabledEvents.map { event ->
                GenerateRetailerThematicIdeasJob(
                    retailerToken = event.retailerToken,
                    generationData = event.generationData,
                )
            },
        )
    }
}
