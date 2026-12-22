package com.faire.layout.thematic_ideas

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.PreSignUpActivity
import com.faire.proto.data.PreSignUpActivity.PreSignUpActivityType.BROWSING
import com.faire.proto.rfc3339.Timestamp
import com.faire.retailers.thematic_ideas.ThematicIdeasGenerationData
import com.google.gson.FieldNamingPolicy
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class ThematicIdeasGenerationDataSizerTest {
    private val gson = Gson()

    @Test
    fun `returns the full input untouched when it already fits`() {
        val input = ThematicIdeasGenerationData(
            preSignUpActivitiesV2 = listOf(activity(searchTerm = "candles", createdAtSeconds = 1)),
        )

        assertThat(fit(input, maxChars = 10_000)).isEqualTo(gson.toJson(input))
    }

    @Test
    fun `rejects a non-positive maxChars`() {
        assertThatThrownBy { fit(ThematicIdeasGenerationData(), maxChars = 0) }
            .isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `truncates oversized search terms, and search queries without splitting a surrogate pair`() {
        val searchTermResult = fit(
            ThematicIdeasGenerationData(
                preSignUpActivitiesV2 = listOf(activity(searchTerm = "x".repeat(500), createdAtSeconds = 1)),
            ),
            maxChars = 10_000,
        )
        val queryPrefix = "q".repeat(ThematicIdeasGenerationDataSizer.MAX_SEARCH_QUERY_CHARS - 1)

        assertThat(searchTermResult).contains("x".repeat(200)).doesNotContain("x".repeat(201))
        assertThat(ThematicIdeasGenerationDataSizer.truncateSearchQuery("$queryPrefix\uD83D\uDE00")).isEqualTo(queryPrefix)
    }

    @Test
    fun `fits worst-case engagement-only payload within MAX_INPUT_CHARS under production Gson naming and escaping`() {
        val productionGson = GsonBuilder().setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES).create()
        val longestProductToken = "p_" + "a".repeat(30)
        val longProfileString = "s".repeat(64)
        val input = ThematicIdeasGenerationData(
            preSignUpActivitiesV2 = listOf(activity(searchTerm = "x".repeat(500), createdAtSeconds = 1)),
            styleQuizStoreType = longProfileString,
            googleStoreType = longProfileString,
            openingDate = Long.MIN_VALUE,
            country = longProfileString,
            clickedProductTokens = listOf(longestProductToken, longestProductToken),
            recentSearchQueries = List(3) { "&'<>=".repeat(100) },
            recentCartedProductTokens = listOf(longestProductToken, longestProductToken),
        )

        val result = ThematicIdeasGenerationDataSizer.fit(input, serialize = productionGson::toJson)

        assertThat(result.length).isLessThanOrEqualTo(ThematicIdeasGenerationDataSizer.MAX_INPUT_CHARS)
        val parsed = productionGson.fromJson(result, ThematicIdeasGenerationData::class.java)
        assertThat(parsed.recentSearchQueries).hasSize(2)
            .allSatisfy { assertThat(it).hasSize(ThematicIdeasGenerationDataSizer.MAX_SEARCH_QUERY_CHARS) }
        assertThat(parsed.recentCartedProductTokens).hasSize(2)
    }

    @Test
    fun `drops the oldest V2 then the oldest V1 activities, when there is no engagement`() {
        val newestV1 = activity(searchTerm = "newest-v1", createdAtSeconds = 2)
        val input = ThematicIdeasGenerationData(
            preSignUpActivities = listOf(activity(searchTerm = "oldest-v1", createdAtSeconds = 1), newestV1),
            preSignUpActivitiesV2 = listOf(
                activity(searchTerm = "oldest-v2", createdAtSeconds = 3),
                activity(searchTerm = "newest-v2", createdAtSeconds = 4),
            ),
        )
        val expected = gson.toJson(input.copy(preSignUpActivities = listOf(newestV1), preSignUpActivitiesV2 = listOf()))

        assertThat(fit(input, maxChars = expected.length)).isEqualTo(expected)
    }

    @Test
    fun `trims the signup store description by the overflow after pre-signup, when there is no engagement`() {
        val input = ThematicIdeasGenerationData(
            preSignUpActivitiesV2 = listOf(activity(searchTerm = "candles", createdAtSeconds = 1)),
            signupStoreDescription = "A cozy neighborhood boutique.",
            styleQuizStoreType = "Boutique",
        )
        val withoutActivities = input.copy(preSignUpActivitiesV2 = listOf())

        val result = fit(input, maxChars = gson.toJson(withoutActivities).length - 5)

        val expected = withoutActivities.copy(signupStoreDescription = "A cozy neighborhood bout")
        assertThat(result).isEqualTo(gson.toJson(expected))
    }

    @Test
    fun `returns parseable JSON and keeps engagement fields when the payload cannot fit maxChars`() {
        val input = ThematicIdeasGenerationData(
            recentSearchQueries = listOf("candles"),
            signupStoreDescription = "A cozy neighborhood boutique.",
        )

        val result = fit(input, maxChars = 10)

        assertThat(gson.fromJson(result, ThematicIdeasGenerationData::class.java).recentSearchQueries)
            .containsExactly("candles")
        assertThat(result).doesNotContain("cozy neighborhood")
    }

    @Test
    fun `trims the description by the exact overflow, accounting for escaped characters`() {
        val input = ThematicIdeasGenerationData(
            signupStoreDescription = "ab\"",
            styleQuizStoreType = "Boutique",
        )
        val maxChars = gson.toJson(input).length - 2

        assertThat(fit(input, maxChars)).isEqualTo(gson.toJson(input.copy(signupStoreDescription = "a")))
    }

    @Test
    fun `keeps every engagement field and trims only the description by the overflow, when engagement is present`() {
        val engaged = ThematicIdeasGenerationData(
            clickedProductTokens = listOf("p_clicked"),
            recentSearchQueries = listOf("candles"),
            recentCartedProductTokens = listOf("p_carted"),
            recentOrderedProductTokens = listOf("p_ordered"),
            signupStoreDescription = "A cozy neighborhood boutique.",
        )
        val input = engaged.copy(
            preSignUpActivitiesV2 = listOf(activity(searchTerm = "psa-term", createdAtSeconds = 1)),
        )

        val result = fit(input, maxChars = gson.toJson(engaged).length - 5)

        assertThat(result).isEqualTo(gson.toJson(engaged.copy(signupStoreDescription = "A cozy neighborhood bout")))
    }

    @Test
    fun `drops pre-signup activities and keeps the orders when recent orders are the only engagement`() {
        val input = ThematicIdeasGenerationData(
            preSignUpActivitiesV2 = listOf(activity(searchTerm = "psa-term", createdAtSeconds = 1)),
            recentOrderedProductTokens = listOf("p_ordered"),
        )

        assertThat(fit(input, maxChars = 10_000)).isEqualTo(gson.toJson(input.copy(preSignUpActivitiesV2 = listOf())))
    }

    private fun fit(input: ThematicIdeasGenerationData, maxChars: Int): String {
        val result = ThematicIdeasGenerationDataSizer.fit(input, maxChars = maxChars, serialize = gson::toJson)
        JsonParser.parseString(result)
        return result
    }

    private fun activity(searchTerm: String, createdAtSeconds: Long): PreSignUpActivity {
        return PreSignUpActivity(
            type = BROWSING,
            searchTerm = searchTerm,
            createdAt = Timestamp(seconds = createdAtSeconds),
        )
    }
}
