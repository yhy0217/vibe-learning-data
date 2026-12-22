package com.faire.layout.thematic_ideas

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.RECOMMENDATIONS_INFRASTRUCTURE
import com.faire.flare.proto.shared.FlareAppIdentifier.THEMATIC_IDEAS_APP
import com.faire.flare.proto.shared.FlareAppIdentifier.THEMATIC_IDEAS_GENERATOR
import com.faire.flare.s2s.FakeFlareS2SServiceClient
import com.faire.proto.data.PreSignUpActivity
import com.faire.proto.data.PreSignUpActivity.PreSignUpActivityType.LANDING
import com.faire.retailers.thematic_ideas.ThematicIdeasGenerationData
import com.google.gson.Gson
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(RECOMMENDATIONS_INFRASTRUCTURE)
internal class GenerateRetailerThematicIdeasJobHandlerTest {
    private val flareS2SServiceClient = FakeFlareS2SServiceClient()
    private val gson = Gson()
    private val retailerToken = Token.generate<RETAILER>()

    private lateinit var handler: GenerateRetailerThematicIdeasJobHandler

    @BeforeEach
    fun setUp() {
        handler = GenerateRetailerThematicIdeasJobHandler(
            flareS2SServiceClient = flareS2SServiceClient,
            gson = gson,
        )
    }

    @Test
    fun `happy path creates a session with the expected request and returns done`() {
        val generationData = ThematicIdeasGenerationData(
            preSignUpActivities = listOf(PreSignUpActivity(type = LANDING, searchTerm = "candles")),
            isSignupGeneration = true,
        )

        val jobRun = handler.handle(
            GenerateRetailerThematicIdeasJob(retailerToken = retailerToken, generationData = generationData),
        )

        val request = flareS2SServiceClient.lastCreateRequest!!
        assertThat(jobRun.succeeded).isTrue()
        assertThat(request.identifier).isEqualTo(THEMATIC_IDEAS_APP)
        assertThat(request.user?.retailerToken).isEqualTo(retailerToken.id)
        val json = request.message?.parts?.single()?.textPart?.text
        assertThat(json).isEqualTo(gson.toJson(generationData))
        assertThat(json).contains("\"isSignupGeneration\":true")
    }

    @Test
    fun `no input token in response retries`() {
        flareS2SServiceClient.enqueueInputToken(null)

        val jobRun = handler.handle(GenerateRetailerThematicIdeasJob(retailerToken = retailerToken))

        assertThat(jobRun.retry).isTrue()
        assertThat(jobRun.succeeded).isFalse()
    }

    @Test
    fun `failed session creation retries with the cause`() {
        val failure = IllegalStateException("unavailable")
        flareS2SServiceClient.enqueueCreateException(failure)

        val jobRun = handler.handle(GenerateRetailerThematicIdeasJob(retailerToken = retailerToken))

        assertThat(jobRun.retry).isTrue()
        assertThat(jobRun.cause).isSameAs(failure)
    }

    @Test
    fun `default generator input still produces a valid request`() {
        val jobRun = handler.handle(GenerateRetailerThematicIdeasJob(retailerToken = retailerToken))

        assertThat(jobRun.succeeded).isTrue()
        val request = flareS2SServiceClient.lastCreateRequest!!
        assertThat(request.identifier).isEqualTo(THEMATIC_IDEAS_GENERATOR)
        val json = request.message?.parts?.single()?.textPart?.text
        assertThat(json).isEqualTo(gson.toJson(ThematicIdeasGenerationData()))
        assertThat(json).contains("\"isSignupGeneration\":false")
    }
}
