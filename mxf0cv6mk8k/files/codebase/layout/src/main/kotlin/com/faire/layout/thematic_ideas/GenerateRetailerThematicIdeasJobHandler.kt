package com.faire.layout.thematic_ideas

import com.faire.core.http.executeCatching
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.flare.message.FlareMessages
import com.faire.flare.proto.client.CreateSessionAndInputS2SRequest
import com.faire.flare.proto.client.FlareS2SServiceClient
import com.faire.flare.proto.shared.FlareAppIdentifier
import com.faire.flare.user.EntityToken
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)

@Singleton
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class GenerateRetailerThematicIdeasJobHandler @Inject constructor(
    private val flareS2SServiceClient: FlareS2SServiceClient,
    private val gson: Gson,
) : JobHandler<GenerateRetailerThematicIdeasJob> {

    override fun handle(job: GenerateRetailerThematicIdeasJob): JobRun {
        val response = flareS2SServiceClient.CreateSessionAndInput().executeCatching(
            request = CreateSessionAndInputS2SRequest(
                identifier = if (job.generationData.isSignupGeneration) {
                    FlareAppIdentifier.THEMATIC_IDEAS_APP
                } else {
                    FlareAppIdentifier.THEMATIC_IDEAS_GENERATOR
                },
                user = EntityToken.RetailerToken(job.retailerToken()).toProto(),
                message = FlareMessages.user(
                    ThematicIdeasGenerationDataSizer.fit(job.generationData, serialize = gson::toJson),
                ),
            ),
        ).getOrElse { return retry(job, it) }

        if (response.input?.token == null) {
            return retry(job, IllegalStateException("Flare session created with no input token"))
        }
        return JobRun.done()
    }

    private fun retry(job: GenerateRetailerThematicIdeasJob, failure: Throwable): JobRun {
        logger.error(failure) { "Failed to create thematic ideas session for ${job.retailerToken()}" }
        return JobRun.retry(failure)
    }
}
