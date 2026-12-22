package com.faire.layout.thematic_ideas

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.RECOMMENDATIONS_INFRASTRUCTURE
import com.faire.proto.data.PreSignUpActivity
import com.faire.proto.data.PreSignUpActivity.PreSignUpActivityType.LANDING
import com.faire.retailers.RetailerSignupThematicIdeasEvent
import com.faire.retailers.thematic_ideas.ThematicIdeasCoreSetting.ENABLE_THEMATIC_IDEAS_GENERATION_ON_SIGNUP_FOR_RETAILER
import com.faire.retailers.thematic_ideas.ThematicIdeasGenerationData
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(RECOMMENDATIONS_INFRASTRUCTURE)
internal class RetailerSignUpThematicIdeasEventConsumerTest {
    private val jobPublisher = mockk<JobPublisher>()
    private val settings = mockk<Settings>()
    private val publishedJobs = mutableListOf<GenerateRetailerThematicIdeasJob>()

    private val consumer = RetailerSignUpThematicIdeasEventConsumer(
        jobPublisher = jobPublisher,
        settings = settings,
    )

    init {
        every { jobPublisher.publishInBatch(any<List<GenerateRetailerThematicIdeasJob>>()) } answers {
            publishedJobs.addAll(firstArg())
        }
    }

    @Test
    fun `setting disabled does not publish a job`() {
        val retailerToken = Token.generate<RETAILER>()
        every { settings.get(retailerToken, ENABLE_THEMATIC_IDEAS_GENERATION_ON_SIGNUP_FOR_RETAILER) } returns false

        consumer.consumeBatch(listOf(RetailerSignupThematicIdeasEvent(retailerToken = retailerToken)))

        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `setting enabled publishes a job per event with the matching retailer token`() {
        val retailerToken1 = Token.generate<RETAILER>()
        val retailerToken2 = Token.generate<RETAILER>()
        every { settings.get(retailerToken1, ENABLE_THEMATIC_IDEAS_GENERATION_ON_SIGNUP_FOR_RETAILER) } returns true
        every { settings.get(retailerToken2, ENABLE_THEMATIC_IDEAS_GENERATION_ON_SIGNUP_FOR_RETAILER) } returns true

        consumer.consumeBatch(
            listOf(
                RetailerSignupThematicIdeasEvent(retailerToken = retailerToken1),
                RetailerSignupThematicIdeasEvent(retailerToken = retailerToken2),
            ),
        )

        assertThat(publishedJobs.map { it.retailerToken() }).containsExactly(retailerToken1, retailerToken2)
    }

    @Test
    fun `setting enabled carries the event's generation data into the job unchanged`() {
        val retailerToken = Token.generate<RETAILER>()
        every { settings.get(retailerToken, ENABLE_THEMATIC_IDEAS_GENERATION_ON_SIGNUP_FOR_RETAILER) } returns true
        val generationData = ThematicIdeasGenerationData(
            preSignUpActivities = listOf(PreSignUpActivity(type = LANDING, searchTerm = "candles")),
            preSignUpActivitiesV2 = listOf(PreSignUpActivity(type = LANDING, searchTerm = "soap")),
            isSignupGeneration = true,
        )

        consumer.consumeBatch(
            listOf(
                RetailerSignupThematicIdeasEvent(retailerToken = retailerToken, generationData = generationData),
            ),
        )

        assertThat(publishedJobs.single().generationData).isEqualTo(generationData)
    }

    @Test
    fun `only publishes a job for retailers where the setting is enabled`() {
        val enabledRetailerToken = Token.generate<RETAILER>()
        val disabledRetailerToken = Token.generate<RETAILER>()
        every {
            settings.get(enabledRetailerToken, ENABLE_THEMATIC_IDEAS_GENERATION_ON_SIGNUP_FOR_RETAILER)
        } returns true
        every {
            settings.get(disabledRetailerToken, ENABLE_THEMATIC_IDEAS_GENERATION_ON_SIGNUP_FOR_RETAILER)
        } returns false

        consumer.consumeBatch(
            listOf(
                RetailerSignupThematicIdeasEvent(retailerToken = disabledRetailerToken),
                RetailerSignupThematicIdeasEvent(retailerToken = enabledRetailerToken),
            ),
        )

        assertThat(publishedJobs.map { it.retailerToken() }).containsExactly(enabledRetailerToken)
    }
}
