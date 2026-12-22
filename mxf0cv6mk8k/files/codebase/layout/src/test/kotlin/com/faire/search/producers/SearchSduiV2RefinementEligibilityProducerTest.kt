package com.faire.search.producers

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.LayoutServiceSetting.SEARCH_GRID_END_REFINEMENT_CARDS_260820
import com.faire.localization.LocaleKey
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.ProcessedQueryTexts
import com.faire.proto.data.SearchPageResultType
import com.faire.proto.languages.Language
import com.faire.retailers.discovery_speed.DiscoverySpeedBundleH127XpResolver
import com.faire.settings.AssignmentValue
import com.faire.settings.BucketedValue
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
internal class SearchSduiV2RefinementEligibilityProducerTest {

    private val localeKeyProvider = mockk<ActionScoped<LocaleKey>>()
    private val settings = mockk<Settings>()
    private val discoverySpeedBundleH127XpResolver = mockk<DiscoverySpeedBundleH127XpResolver>()
    private val baseProducer = SearchRefinementEligibilityProducer(
        localeKeyProvider = localeKeyProvider,
    )
    private val producer = SearchSduiV2RefinementEligibilityProducer(
        searchRefinementEligibilityProducer = baseProducer,
        discoverySpeedBundleH127XpResolver = discoverySpeedBundleH127XpResolver,
        searchRefinementPlacementFetchResolver = SearchRefinementPlacementFetchResolver(settings = settings),
    )
    private val retailerSessionData = mockk<RetailerSessionData>(relaxed = true) {
        every { retailerToken } returns Token.generate<TokenType.RETAILER>()
    }

    private fun minimalProcessQueryTextResponse(query: String = "candles"): ProcessQueryTextResponse =
        ProcessQueryTextResponse(
            rawQueryText = query,
            rawQueryLanguage = Language.ENG.name,
            processedQueryTexts = ProcessedQueryTexts(
                trimSpaceQuery = query,
                englishQuery = query,
                normalizedQuery = query,
                normalizedRequestQuery = query,
                normalizedUnaccentedRequestQuery = query,
            ),
        )

    private fun givenSpeedXp(enabled: Boolean) {
        every {
            discoverySpeedBundleH127XpResolver.isWave1Active(
                retailerSessionData = any<RetailerSessionData>(),
                recordAssignment = true,
            )
        } returns enabled
    }

    private fun givenGridEndSetting(enabled: Boolean) {
        every {
            settings.get(
                any<RetailerSessionData>(),
                SEARCH_GRID_END_REFINEMENT_CARDS_260820,
            )
        } returns enabled
    }

    private fun givenGridEndSelectedBuckets(selectedBuckets: Settings.SelectedBuckets?) {
        every {
            settings.trySelectBuckets(SEARCH_GRID_END_REFINEMENT_CARDS_260820.metadata, any(), any())
        } returns selectedBuckets
    }

    private fun selectedControlBuckets(recordsAssignment: Boolean): Settings.SelectedBuckets {
        return Settings.SelectedBuckets(
            behaviourBucket = BucketedValue(
                bucketName = "control",
                experimentName = "Logged-in retailers NAM",
                owningExperiment = null,
                jsonValue = "false",
                ratioBps = 5_000L,
            ),
            assignmentBucket = if (recordsAssignment) {
                AssignmentValue(
                    bucketName = "control",
                    experimentName = "Logged-in retailers NAM",
                    skipRecordPreviouslyAssigned = false,
                )
            } else {
                null
            },
            isPretest = false,
        )
    }

    private fun produce(): Boolean {
        return producer.produces(
            sessionData = retailerSessionData,
            pageNumber = 1L,
            resultType = SearchPageResultType.PRODUCT_RESULTS,
            referrerType = null,
            processQueryTextResponse = minimalProcessQueryTextResponse(),
        )
    }

    @Test
    fun `returns true in control even when grid-end placement setting is disabled`() {
        every { localeKeyProvider.get() } returns LocaleKey.ENGLISH
        givenSpeedXp(false)

        assertThat(produce()).isTrue()
        verify(exactly = 0) { settings.get(any<RetailerSessionData>(), SEARCH_GRID_END_REFINEMENT_CARDS_260820) }
        verify(exactly = 0) { settings.trySelectBuckets(any(), any(), any()) }
    }

    @Test
    fun `returns false in treatment when placement setting is disabled and no assignment would be recorded`() {
        every { localeKeyProvider.get() } returns LocaleKey.ENGLISH
        givenSpeedXp(true)
        givenGridEndSetting(false)
        givenGridEndSelectedBuckets(selectedControlBuckets(recordsAssignment = false))

        assertThat(produce()).isFalse()
    }

    @Test
    fun `returns false in treatment when placement setting is disabled and no buckets are selected`() {
        every { localeKeyProvider.get() } returns LocaleKey.ENGLISH
        givenSpeedXp(true)
        givenGridEndSetting(false)
        givenGridEndSelectedBuckets(null)

        assertThat(produce()).isFalse()
    }

    @Test
    fun `returns true in treatment for a control arm retailer whose placement assignment would be recorded`() {
        every { localeKeyProvider.get() } returns LocaleKey.ENGLISH
        givenSpeedXp(true)
        givenGridEndSetting(false)
        givenGridEndSelectedBuckets(selectedControlBuckets(recordsAssignment = true))

        assertThat(produce()).isTrue()
    }

    @Test
    fun `returns true in treatment when a refinement placement setting is enabled`() {
        every { localeKeyProvider.get() } returns LocaleKey.ENGLISH
        givenSpeedXp(true)
        givenGridEndSetting(true)

        assertThat(produce()).isTrue()
        verify(exactly = 0) { settings.trySelectBuckets(any(), any(), any()) }
    }

    @Test
    fun `returns false without recording assignment when base eligibility fails`() {
        every { localeKeyProvider.get() } returns LocaleKey.ENGLISH

        val result = producer.produces(
            sessionData = retailerSessionData,
            pageNumber = 2L,
            resultType = SearchPageResultType.PRODUCT_RESULTS,
            referrerType = null,
            processQueryTextResponse = minimalProcessQueryTextResponse(),
        )

        assertThat(result).isFalse()
        verify(exactly = 0) { settings.getAndRecordAssignment(any<RetailerSessionData>(), any()) }
        verify(exactly = 0) {
            discoverySpeedBundleH127XpResolver.isWave1Active(any<RetailerSessionData>(), any())
        }
    }

    @Test
    fun `returns false safely for null or anonymous session without recording assignment`() {
        every { localeKeyProvider.get() } returns LocaleKey.ENGLISH
        val anonymousSession = mockk<SessionData> {
            every { retailerToken } returns null
        }

        val nullResult = producer.produces(
            sessionData = null,
            pageNumber = 1L,
            resultType = SearchPageResultType.PRODUCT_RESULTS,
            referrerType = null,
            processQueryTextResponse = minimalProcessQueryTextResponse(),
        )
        val anonymousResult = producer.produces(
            sessionData = anonymousSession,
            pageNumber = 1L,
            resultType = SearchPageResultType.PRODUCT_RESULTS,
            referrerType = null,
            processQueryTextResponse = minimalProcessQueryTextResponse(),
        )

        assertThat(nullResult).isFalse()
        assertThat(anonymousResult).isFalse()
        verify(exactly = 0) { settings.getAndRecordAssignment(any<RetailerSessionData>(), any()) }
        verify(exactly = 0) {
            discoverySpeedBundleH127XpResolver.isWave1Active(any<RetailerSessionData>(), any())
        }
    }
}
