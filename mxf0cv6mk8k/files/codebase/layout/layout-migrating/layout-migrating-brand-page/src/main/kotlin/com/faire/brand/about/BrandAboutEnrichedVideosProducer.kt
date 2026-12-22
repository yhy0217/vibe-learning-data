package com.faire.brand.about

import com.faire.brand.about.BrandAboutVideosProducer.BrandAboutVideoData
import com.faire.brand.about.producer_qualifiers.EnrichedBrandVideos
import com.faire.brand.about.producer_qualifiers.VideoViewCounts
import com.faire.brand.about.producer_qualifiers.ViewedVideoTokens
import com.faire.common.Token
import com.faire.common.TokenType.VIDEO
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.session.SessionData
import com.faire.core.time.Clock
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.video.BrandVideo
import com.faire.settings.InternationalSetting
import com.faire.settings.Settings
import com.faire.settings.definitions.RetailerOrBrandOrSessionToken
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.Duration

private val VIDEO_AGE_CUTOFF = Duration.standardDays(10)

@Singleton
class BrandAboutEnrichedVideosProducer @Inject internal constructor(
    private val clock: Clock,
    private val settings: Settings,
) : Producer {
    @Produces
    @EnrichedBrandVideos
    fun produce(
        brandAboutVideoData: BrandAboutVideoData,
        @VideoViewCounts counts: Map<Token<VIDEO>, Long>,
        @ViewedVideoTokens viewed: Set<Token<VIDEO>>,
        sessionData: SessionData,
    ): BrandAboutVideoData {
        val videos = brandAboutVideoData.brandVideos
        if (videos.isEmpty()) return brandAboutVideoData

        val showTranslatedStrings = settings.get(
            RetailerOrBrandOrSessionToken.FromSessionData(sessionData),
            InternationalSetting.ENABLE_UGC_TRANSLATIONS,
        )

        val enrichedVideos = videos.map { enrichVideo(it, counts, viewed, showTranslatedStrings) }

        return brandAboutVideoData.copy(brandVideos = enrichedVideos)
    }

    private fun enrichVideo(
        brandVideo: BrandVideo,
        counts: Map<Token<VIDEO>, Long>,
        viewed: Set<Token<VIDEO>>,
        showTranslatedStrings: Boolean,
    ): BrandVideo {
        val videoToken = brandVideo.video?.token?.toToken<VIDEO>()

        val withViewStats = if (videoToken == null) {
            brandVideo
        } else {
            val count = counts[videoToken]
            val withViewCount = if (count != null) {
                brandVideo.copy(video = brandVideo.video?.copy(viewCount = count))
            } else {
                brandVideo
            }

            val firstPublishedAt = withViewCount.firstPublishedAt?.toDateTime()
            val isNew = videoToken !in viewed &&
                firstPublishedAt != null &&
                firstPublishedAt > clock.currentDateTime() - VIDEO_AGE_CUTOFF
            withViewCount.copy(isNew = isNew)
        }

        return if (showTranslatedStrings) {
            withViewStats
        } else {
            withViewStats.copy(translatedName = null, translatedDescription = null)
        }
    }
}
