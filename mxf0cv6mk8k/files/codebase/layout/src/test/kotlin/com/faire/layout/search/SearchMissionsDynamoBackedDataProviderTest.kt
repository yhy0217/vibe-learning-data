package com.faire.layout.search

import com.faire.address.Country
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.search.SearchMissionsDynamoBackedDataProvider.Companion.parseNativeList
import com.faire.layout.search.SearchMissionsDynamoBackedDataProvider.SearchMission
import com.faire.localization.LocaleKey
import com.faire.proto.languages.Language
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH)
internal class SearchMissionsDynamoBackedDataProviderTest {

    private val retailerToken = "r_test".toToken<RETAILER>()
    private val localeKey = LocaleKey(Country.USA, Language.ENG)
    private val localeKeyProvider = mockk<ActionScoped<LocaleKey>> {
        every { get() } returns localeKey
    }
    private val provider = spyk(SearchMissionsDynamoBackedDataProvider(localeKeyProvider))

    @Test
    fun `parses native DynamoDB list of maps`() {
        val nativeList = listOf(
            mapOf(
                "mission_token" to "sm_1",
                "mission_summary" to "boxed chocolate gifts",
                "product_token" to "p_8jkhgrykhh",
                "basis_queries" to listOf("chocolates wholesale", "chocolate"),
                "new_queries" to listOf("assorted chocolate box", "dark chocolate truffles"),
            ),
            mapOf(
                "mission_token" to "sm_2",
                "mission_summary" to "surf hair clips",
                "product_token" to "p_zzedb3hme3",
                "basis_queries" to listOf("hair", "hair clips"),
                "new_queries" to listOf("surfboard hair clips"),
            ),
        )

        val result = parseNativeList(nativeList)

        assertThat(result).containsExactly(
            SearchMission(
                missionToken = "sm_1",
                missionSummary = "boxed chocolate gifts",
                productToken = "p_8jkhgrykhh",
                basisQueries = listOf("chocolates wholesale", "chocolate"),
                newQueries = listOf("assorted chocolate box", "dark chocolate truffles"),
            ),
            SearchMission(
                missionToken = "sm_2",
                missionSummary = "surf hair clips",
                productToken = "p_zzedb3hme3",
                basisQueries = listOf("hair", "hair clips"),
                newQueries = listOf("surfboard hair clips"),
            ),
        )
    }

    @Test
    fun `returns empty list for empty native list`() {
        assertThat(parseNativeList(listOf<Any>())).isEmpty()
    }

    @Test
    fun `skips entries missing required fields`() {
        val nativeList = listOf(
            mapOf(
                "mission_token" to "sm_1",
                "mission_summary" to "valid",
                "product_token" to "p_1",
                "basis_queries" to listOf("q1"),
                "new_queries" to listOf("q2"),
            ),
            mapOf("mission_summary" to "missing token"),
        )

        val result = parseNativeList(nativeList)

        assertThat(result).hasSize(1)
        assertThat(result[0].missionToken).isEqualTo("sm_1")
    }

    @Test
    fun `defaults optional fields when missing`() {
        val nativeList = listOf(
            mapOf(
                "mission_token" to "sm_1",
                "mission_summary" to "test",
            ),
        )

        val result = parseNativeList(nativeList)

        assertThat(result).hasSize(1)
        assertThat(result[0].productToken).isEmpty()
        assertThat(result[0].basisQueries).isEmpty()
        assertThat(result[0].newQueries).isEmpty()
    }

    @Test
    fun `getMission returns null when no missions exist`() {
        mockGetMissions(listOf())

        val result = provider.getMission(retailerToken, "m_token1")

        assertThat(result).isNull()
    }

    @Test
    fun `getMission returns null when mission token does not match`() {
        mockGetMissions(
            listOf(createMission(missionToken = "m_other")),
        )

        val result = provider.getMission(retailerToken, "m_token1")

        assertThat(result).isNull()
    }

    @Test
    fun `getMission returns matching mission`() {
        val mission = createMission(missionToken = "m_token1", newQueries = listOf("candles"))
        mockGetMissions(listOf(mission))

        val result = provider.getMission(retailerToken, "m_token1")

        assertThat(result).isEqualTo(mission)
    }

    @Test
    fun `getMission selects correct mission from multiple missions`() {
        val target = createMission(missionToken = "m_target", newQueries = listOf("correct"))
        mockGetMissions(
            listOf(
                createMission(missionToken = "m_first", newQueries = listOf("wrong")),
                target,
                createMission(missionToken = "m_last", newQueries = listOf("also_wrong")),
            ),
        )

        val result = provider.getMission(retailerToken, "m_target")

        assertThat(result).isEqualTo(target)
    }

    @Test
    fun `getMissions truncates queries exceeding MAX_MISSION_QUERIES`() {
        every {
            provider.get(any())
        } returns mapOf(retailerToken to listOf(createMission(missionToken = "m_token1", newQueries = listOf("q1", "q2", "q3", "q4", "q5", "q6", "q7"))))
        every { provider.getMissions(any()) } answers { callOriginal() }

        val result = provider.getMissions(retailerToken)

        assertThat(result).hasSize(1)
        assertThat(result[0].newQueries).containsExactly("q1", "q2", "q3", "q4", "q5")
    }

    @Test
    fun `getMissions drops duplicates sharing the same missionToken, keeping the first`() {
        val first = createMission(missionToken = "m_dup", newQueries = listOf("first"))
        val duplicate = createMission(missionToken = "m_dup", newQueries = listOf("second"))
        val other = createMission(missionToken = "m_other", newQueries = listOf("third"))
        every { provider.get(any()) } returns mapOf(retailerToken to listOf(first, duplicate, other))
        every { provider.getMissions(any()) } answers { callOriginal() }

        val result = provider.getMissions(retailerToken)

        assertThat(result).containsExactly(first, other)
    }

    @Test
    fun `getMissions does not truncate queries at exactly MAX_MISSION_QUERIES`() {
        every {
            provider.get(any())
        } returns mapOf(retailerToken to listOf(createMission(missionToken = "m_token1", newQueries = listOf("q1", "q2", "q3", "q4", "q5"))))
        every { provider.getMissions(any()) } answers { callOriginal() }

        val result = provider.getMissions(retailerToken)

        assertThat(result).hasSize(1)
        assertThat(result[0].newQueries).containsExactly("q1", "q2", "q3", "q4", "q5")
    }

    @Test
    fun `getMissions uppercases first char of mission summary and preserves proper-noun casing`() {
        every { provider.get(any()) } returns mapOf(
            retailerToken to listOf(
                createMission(missionToken = "m_lower", missionSummary = "minimalist barefoot footwear"),
                createMission(missionToken = "m_proper", missionSummary = "Florida Water cologne"),
                createMission(missionToken = "m_apostrophe", missionSummary = "women's scarves and gifts"),
                createMission(missionToken = "m_already", missionSummary = "Mother's Day gifts"),
            ),
        )
        every { provider.getMissions(any()) } answers { callOriginal() }

        val result = provider.getMissions(retailerToken)

        assertThat(result.map { it.missionSummary }).containsExactly(
            "Minimalist barefoot footwear",
            "Florida Water cologne",
            "Women's scarves and gifts",
            "Mother's Day gifts",
        )
    }

    private fun mockGetMissions(missions: List<SearchMission>) {
        every { provider.getMissions(any()) } returns missions
        every { provider.getMission(any(), any()) } answers { callOriginal() }
    }

    private fun createMission(
        missionToken: String,
        missionSummary: String = "Summary",
        newQueries: List<String> = listOf(),
    ): SearchMission = SearchMission(
        missionToken = missionToken,
        missionSummary = missionSummary,
        productToken = "p_token",
        basisQueries = listOf(),
        newQueries = newQueries,
    )
}
