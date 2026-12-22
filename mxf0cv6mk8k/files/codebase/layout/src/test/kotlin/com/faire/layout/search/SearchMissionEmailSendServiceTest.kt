package com.faire.layout.search

import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.comms_planner.braze.eventsender.BrazeEnqueueResult
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.LayoutServiceSetting.ENABLE_SEARCH_MISSIONS_EMAIL_SEND_261117
import com.faire.layout.search.SearchMissionEmailCandidatesDynamoDataProvider.SearchMissionEmailCandidate
import com.faire.layout.search.SearchMissionEmailCandidatesDynamoDataProvider.SearchMissionEmailCandidate.Status
import com.faire.proto.layout.LayoutRetailer
import com.faire.settings.Settings
import com.faire.vendor.amazon.dynamodb.DynamoDBConditionalCheckFailedException
import com.faire.vendor.braze.client_data.SearchMissionEmailProductData
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Instant
import org.joda.time.Instant as JodaInstant

private val NOW = Instant.parse("2026-11-17T00:00:00Z")

@TagProductArea(ProductArea.SEARCH)
internal class SearchMissionEmailSendServiceTest {
    private val retailerToken = "r_test".toToken<RETAILER>()
    private val updated = mutableListOf<Triple<String, Status, Instant?>>()
    private var alreadyClaimedMissionTokens = setOf<String>()
    private val claimConflict = DynamoDBConditionalCheckFailedException(
        "The conditional request failed",
        RuntimeException("conditional check failed"),
    )
    private val candidatesDynamoDataProvider = mockk<SearchMissionEmailCandidatesDynamoDataProvider> {
        every { releaseClaim(any(), NOW) } answers {
            updated += Triple(firstArg<SearchMissionEmailCandidate>().missionToken, Status.PENDING, null)
        }
        every { updateStatusIfPending(any(), any(), any()) } answers {
            val missionToken = firstArg<SearchMissionEmailCandidate>().missionToken
            if (missionToken in alreadyClaimedMissionTokens) throw claimConflict
            updated += Triple(missionToken, secondArg(), thirdArg())
        }
    }
    private val productResolver = mockk<SearchMissionEmailProductResolver> {
        every { resolveBuyableProducts(retailerToken, any(), "USA") } answers {
            listOf(product(secondArg<List<String>>().first()))
        }
    }
    private val sentEvents = mutableListOf<SearchMissionsEmailEventParameters>()
    private var enqueueResult = BrazeEnqueueResult.ENQUEUED
    private val sender = mockk<SearchMissionsEmailBrazeEventSender> {
        every { compileAndSendForRetailer(retailerToken, any()) } answers {
            sentEvents += secondArg<SearchMissionsEmailEventParameters>()
            enqueueResult
        }
    }
    private val layoutEntitiesProvider = mockk<LayoutEntitiesProvider> {
        every { getLayoutRetailer(retailerToken) } returns LayoutRetailer(
            token = retailerToken.id,
            currencyCode = "USD",
            countryCode = "USA",
            blacklisted = false,
        )
    }
    private val settings = mockk<Settings> {
        every { get(retailerToken, ENABLE_SEARCH_MISSIONS_EMAIL_SEND_261117) } returns true
    }
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider> {
        every { get().build(viewOnTheWeb = false).baseUrl(any()) } returns "https://www.faire.com/".toHttpUrl()
    }
    private val service = SearchMissionEmailSendService(
        searchMissionEmailCandidatesDynamoDataProvider = candidatesDynamoDataProvider,
        searchMissionEmailProductResolver = productResolver,
        searchMissionsEmailBrazeEventSender = sender,
        layoutEntitiesProvider = layoutEntitiesProvider,
        settings = settings,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        clock = TestClock(JodaInstant(NOW.toEpochMilli())),
    )

    @Test
    fun `enqueues one Braze event with the first three missions and marks them SENT`() {
        service.send(retailerToken, listOf(pending("sm_1"), pending("sm_2"), pending("sm_3"), pending("sm_4")))

        with(sentEvents.single().searchMissionsEmailData) {
            assertThat(missions.map { it.token }).containsExactly("sm_1", "sm_2", "sm_3")
            assertThat(missions.first().missionUrl).isEqualTo("https://www.faire.com/search?mission=sm_1")
            assertThat(retailerCurrency).isEqualTo("USD")
        }
        assertThat(updated).containsExactly(
            Triple("sm_1", Status.SENT, NOW),
            Triple("sm_2", Status.SENT, NOW),
            Triple("sm_3", Status.SENT, NOW),
        )
    }

    @Test
    fun `marks missions with no buyable products SKIPPED and fills their slot with later missions`() {
        every { productResolver.resolveBuyableProducts(retailerToken, listOf("p_sm_empty"), "USA") } returns listOf()

        service.send(
            retailerToken,
            listOf(pending("sm_empty"), pending("sm_1"), pending("sm_2"), pending("sm_3"), pending("sm_4")),
        )

        assertThat(sentEvents.single().searchMissionsEmailData.missions.map { it.token })
            .containsExactly("sm_1", "sm_2", "sm_3")
        assertThat(updated).containsExactly(
            Triple("sm_empty", Status.SKIPPED, null),
            Triple("sm_1", Status.SENT, NOW),
            Triple("sm_2", Status.SENT, NOW),
            Triple("sm_3", Status.SENT, NOW),
        )
    }

    @Test
    fun `does not send when no mission has buyable products`() {
        every { productResolver.resolveBuyableProducts(any(), any(), any()) } returns listOf()

        service.send(retailerToken, listOf(pending("sm_empty")))

        assertThat(updated).containsExactly(Triple("sm_empty", Status.SKIPPED, null))
        assertThat(sentEvents).isEmpty()
    }

    @Test
    fun `releases claimed missions back to PENDING when Braze does not enqueue the event`() {
        enqueueResult = BrazeEnqueueResult.RECIPIENT_NOT_FOUND

        service.send(retailerToken, listOf(pending("sm_1")))

        assertThat(updated).containsExactly(Triple("sm_1", Status.SENT, NOW), Triple("sm_1", Status.PENDING, null))
    }

    @Test
    fun `releases claimed missions back to PENDING and rethrows when the enqueue throws`() {
        every { sender.compileAndSendForRetailer(retailerToken, any()) } throws IllegalStateException("braze down")

        assertThatThrownBy { service.send(retailerToken, listOf(pending("sm_1"))) }
            .isInstanceOf(IllegalStateException::class.java)

        assertThat(updated).containsExactly(Triple("sm_1", Status.SENT, NOW), Triple("sm_1", Status.PENDING, null))
    }

    @Test
    fun `releases a claim whose write failed for a reason other than a conflict, since it may have landed`() {
        val claimError = IllegalStateException("dynamo timeout")
        every {
            candidatesDynamoDataProvider.updateStatusIfPending(match { it.missionToken == "sm_2" }, Status.SENT, NOW)
        } throws claimError

        assertThatThrownBy { service.send(retailerToken, listOf(pending("sm_1"), pending("sm_2"))) }
            .isSameAs(claimError)

        assertThat(sentEvents).isEmpty()
        assertThat(updated).containsExactly(
            Triple("sm_1", Status.SENT, NOW),
            Triple("sm_1", Status.PENDING, null),
            Triple("sm_2", Status.PENDING, null),
        )
    }

    @Test
    fun `releases earlier claims, does not send, and rethrows when a mission is no longer PENDING`() {
        alreadyClaimedMissionTokens = setOf("sm_2")

        assertThatThrownBy { service.send(retailerToken, listOf(pending("sm_1"), pending("sm_2"))) }
            .isSameAs(claimConflict)

        assertThat(sentEvents).isEmpty()
        assertThat(updated).containsExactly(
            Triple("sm_1", Status.SENT, NOW),
            Triple("sm_1", Status.PENDING, null),
        )
    }

    @Test
    fun `skips blacklisted retailers`() {
        every { layoutEntitiesProvider.getLayoutRetailer(retailerToken) } returns LayoutRetailer(blacklisted = true)

        service.send(retailerToken, listOf(pending("sm_1")))

        assertThat(sentEvents).isEmpty()
        assertThat(updated).isEmpty()
    }

    @Test
    fun `skips when the send setting is off`() {
        every { settings.get(retailerToken, ENABLE_SEARCH_MISSIONS_EMAIL_SEND_261117) } returns false

        service.send(retailerToken, listOf(pending("sm_1")))

        assertThat(sentEvents).isEmpty()
        assertThat(updated).isEmpty()
    }

    private fun pending(missionToken: String): SearchMissionEmailCandidate {
        return SearchMissionEmailCandidate(
            retailerToken = retailerToken,
            missionToken = missionToken,
            missionSummary = "summary $missionToken",
            basisQueries = listOf("query"),
            newQueries = listOf(),
            productTokens = listOf("p_$missionToken"),
            computedAt = NOW,
            status = Status.PENDING,
            sentAt = null,
            expirationAfter = NOW.plusSeconds(86_400),
        )
    }

    private fun product(token: String): SearchMissionEmailProductData {
        return SearchMissionEmailProductData(
            token = token,
            name = "Name",
            brand = "Brand",
            brandToken = "b_1",
            image = "https://img/$token",
            wholesalePrice = "$12",
            productUrl = "https://www.faire.com/product/$token",
        )
    }
}
