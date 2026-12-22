package com.faire.brand.about

import com.faire.brand.about.BrandAboutVideosProducer.BrandAboutVideoData
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.VIDEO
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.time.TestClock
import com.faire.proto.data.UserTranslatedString
import com.faire.proto.data.Video
import com.faire.proto.video.BrandVideo
import com.faire.settings.InternationalSetting.ENABLE_UGC_TRANSLATIONS
import com.faire.settings.Settings
import com.faire.settings.definitions.RetailerOrBrandOrSessionToken
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val TRANSLATED_NAME_TEXT = "Nombre traducido"
private const val TRANSLATED_DESCRIPTION_TEXT = "Descripcion traducida"

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandAboutEnrichedVideosProducerTest {
    private val fixedNow = DateTime.parse("2026-01-15T00:00:00Z")
    private val clock = TestClock(now = fixedNow)
    private val settings = mockk<Settings>()
    private val producer = BrandAboutEnrichedVideosProducer(clock = clock, settings = settings)
    private val videoToken: Token<VIDEO> = Token.generate()
    private val retailerToken: Token<RETAILER> = Token.generate()
    private val sessionData = FakeRetailerSessionData(retailerToken)

    @Test
    fun `sets viewCount when a count exists for the video`() {
        stubUgcSetting(sessionData, enabled = true)

        val result = produce(videoData(brandVideo(videoToken)), counts = mapOf(videoToken to 5L))

        assertThat(result.brandVideos.single().video?.viewCount).isEqualTo(5L)
    }

    @Test
    fun `leaves viewCount unset when no count exists for the video`() {
        stubUgcSetting(sessionData, enabled = true)

        val result = produce(videoData(brandVideo(videoToken)))

        assertThat(result.brandVideos.single().video?.viewCount).isNull()
    }

    @Test
    fun `marks a video as new when not viewed and first published within the last 10 days`() {
        stubUgcSetting(sessionData, enabled = true)

        val result = produce(videoData(brandVideo(videoToken, firstPublishedAt = fixedNow.minusDays(9))))

        assertThat(result.brandVideos.single().isNew).isTrue()
    }

    @Test
    fun `does not mark a video as new when first published more than 10 days ago`() {
        stubUgcSetting(sessionData, enabled = true)

        val result = produce(videoData(brandVideo(videoToken, firstPublishedAt = fixedNow.minusDays(11))))

        assertThat(result.brandVideos.single().isNew).isFalse()
    }

    @Test
    fun `does not mark a recently published video as new when it has already been viewed`() {
        stubUgcSetting(sessionData, enabled = true)

        val result = produce(
            videoData(brandVideo(videoToken, firstPublishedAt = fixedNow.minusDays(1))),
            viewed = setOf(videoToken),
        )

        assertThat(result.brandVideos.single().isNew).isFalse()
    }

    @Test
    fun `does not read settings when there are no videos`() {
        val result = produce(BrandAboutVideoData(brandVideos = listOf(), brandVideoPaginationData = null))

        assertThat(result.brandVideos).isEmpty()
        verify(exactly = 0) { settings.get(any<RetailerOrBrandOrSessionToken>(), ENABLE_UGC_TRANSLATIONS) }
    }

    @Test
    fun `returns a video with no video token completely untouched`() {
        stubUgcSetting(sessionData, enabled = true)

        val video = BrandVideo(
            token = "bv_test",
            video = null,
            isNew = true,
            translatedName = UserTranslatedString(translated = TRANSLATED_NAME_TEXT),
            translatedDescription = UserTranslatedString(translated = TRANSLATED_DESCRIPTION_TEXT),
        )

        val result = produce(videoData(video))

        assertThat(result.brandVideos.single()).isEqualTo(video)
    }

    @Test
    fun `nulls translatedName and translatedDescription when UGC translations are disabled`() {
        stubUgcSetting(sessionData, enabled = false)

        val result = produce(videoData(brandVideo(videoToken)))

        with(result.brandVideos.single()) {
            assertThat(translatedName).isNull()
            assertThat(translatedDescription).isNull()
        }
    }

    @Test
    fun `keeps translatedName and translatedDescription when UGC translations are enabled`() {
        stubUgcSetting(sessionData, enabled = true)

        val result = produce(videoData(brandVideo(videoToken)))

        with(result.brandVideos.single()) {
            assertThat(translatedName?.translated).isEqualTo(TRANSLATED_NAME_TEXT)
            assertThat(translatedDescription?.translated).isEqualTo(TRANSLATED_DESCRIPTION_TEXT)
        }
    }

    private fun produce(
        brandAboutVideoData: BrandAboutVideoData,
        counts: Map<Token<VIDEO>, Long> = mapOf(),
        viewed: Set<Token<VIDEO>> = setOf(),
    ): BrandAboutVideoData {
        return producer.produce(brandAboutVideoData, counts, viewed, sessionData)
    }

    private fun stubUgcSetting(sessionData: SessionData, enabled: Boolean) {
        every {
            settings.get(RetailerOrBrandOrSessionToken.FromSessionData(sessionData), ENABLE_UGC_TRANSLATIONS)
        } returns enabled
    }

    private fun brandVideo(token: Token<VIDEO>, firstPublishedAt: DateTime? = null): BrandVideo {
        return BrandVideo(
            token = "bv_test",
            video = Video(token = token.id),
            firstPublishedAt = firstPublishedAt?.millis,
            translatedName = UserTranslatedString(translated = TRANSLATED_NAME_TEXT),
            translatedDescription = UserTranslatedString(translated = TRANSLATED_DESCRIPTION_TEXT),
        )
    }

    private fun videoData(video: BrandVideo): BrandAboutVideoData {
        return BrandAboutVideoData(brandVideos = listOf(video), brandVideoPaginationData = null)
    }
}
