package com.faire.layout.discover_page

import com.faire.common.mapToSet
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.infra.FaireCdns.FASTLY_CDN_BASE_URL
import com.faire.localization.LocaleKey
import com.faire.proto.data.Image
import com.faire.proto.languages.Language
import com.faire.search.querytranslation.QueryTranslationWithTerminologyDataProvider
import com.faire.search.settings.CoreSearchQueryUnderstandingAndRetrievalSetting.SEARCH_TRANSLATION_MANUAL_TERMINOLOGY_FILENAME_PREFIX_220413
import com.faire.seo.providers.DiscoverPageImageDynamoDbProvider
import com.faire.seo.providers.DiscoverPageImageDynamoDbProvider.DiscoverPageImage
import com.faire.seo.support.CoreSeoSettings.ENABLE_AI_HERO_BANNER_DISCOVER_PAGE
import com.faire.seo.support.CoreSeoSettings.ENABLE_DISCOVER_PAGE_LOCALIZED_AI_HERO_261106
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SEO)

private val TRANSLATABLE_LANGUAGES = LocaleKey.ALL_LOCALES.mapToSet { it.language } - setOf(Language.ENG)
private const val IMAGE_PATH = "/47f5406bc2522e2b276072f64a9b376bb7013332c5cbfb185a5771a3023b691e.png"
private const val DEFAULT_TEXT_COLOR = "#ffffff"
private const val DEFAULT_BACKGROUND_COLOR = "#083114"

internal data class DiscoverPageHeroContent(
    val image: Image,
    val mainTextColor: String,
    val backgroundColor: String,
) {
    companion object {
        val DEFAULT = DiscoverPageHeroContent(
            image = Image(url = "$FASTLY_CDN_BASE_URL$IMAGE_PATH"),
            mainTextColor = DEFAULT_TEXT_COLOR,
            backgroundColor = DEFAULT_BACKGROUND_COLOR,
        )
    }
}

@Singleton
@TagProductArea(ProductArea.SEO)
internal class DiscoverPageHeroImageResolver @Inject constructor(
    private val settings: Settings,
    private val discoverPageImageDynamoDbProvider: DiscoverPageImageDynamoDbProvider,
    private val queryTranslationWithTerminologyDataProvider: QueryTranslationWithTerminologyDataProvider,
) {
    fun resolveCustomContent(query: String, localeKey: LocaleKey, sessionData: SessionData): DiscoverPageHeroContent? {
        if (!settings.get(ENABLE_AI_HERO_BANNER_DISCOVER_PAGE)) return null
        val image = resolve(query, localeKey, sessionData) ?: return null
        return DiscoverPageHeroContent(
            image = Image(url = image.imageUrl, altText = image.altText),
            mainTextColor = image.mainTextColour.ifEmpty { DEFAULT_TEXT_COLOR },
            backgroundColor = image.backgroundImageColour.ifEmpty { DEFAULT_BACKGROUND_COLOR },
        )
    }

    fun resolve(query: String, localeKey: LocaleKey, sessionData: SessionData): DiscoverPageImage? {
        val exactImage = discoverPageImageDynamoDbProvider.get(query)
        if (exactImage != null) {
            return exactImage
        }

        val language = localeKey.language
        if (language !in TRANSLATABLE_LANGUAGES) {
            return null
        }
        if (sessionData.isRobot) {
            return null
        }

        val prefix = settings.get(SEARCH_TRANSLATION_MANUAL_TERMINOLOGY_FILENAME_PREFIX_220413)
        val terminology = "${prefix}_${language.name}"
        val englishQuery = queryTranslationWithTerminologyDataProvider
            .getTranslatedQuery(query, language, terminology)
            ?.lowercase()
            ?: return null

        if (englishQuery == query.lowercase()) {
            return null
        }

        val mappedImage = discoverPageImageDynamoDbProvider.get(englishQuery) ?: return null
        val xpEnabled = settings.getAndRecordAssignment(sessionData, ENABLE_DISCOVER_PAGE_LOCALIZED_AI_HERO_261106)
        logger.info(
            "Discover page hero image matched through query translation",
            CustomLogDetails.metadata(
                "query" to query,
                "language" to language.name,
                "englishQuery" to englishQuery,
                "imageUrl" to mappedImage.imageUrl,
                "xpEnabled" to xpEnabled,
            ),
        )
        return mappedImage.takeIf { xpEnabled }
    }
}
