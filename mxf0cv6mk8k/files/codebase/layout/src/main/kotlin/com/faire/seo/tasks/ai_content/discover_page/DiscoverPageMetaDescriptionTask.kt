package com.faire.seo.tasks.ai_content.discover_page

import com.faire.address.Country
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.proto.languages.Language
import com.faire.seo.SeoKeywordService
import com.faire.seo.SeoUrlUtilities
import com.faire.seo.providers.DiscoverPageAiContentProvider
import com.faire.seo.providers.DiscoverPageAiContentProvider.DiscoverPageKey
import com.faire.seo.tasks.ai_content.discover_page.metrics.DiscoverPageMetaDescriptionQueryMetric
import com.faire.seo.tasks.ai_content.discover_page.metrics.DiscoverPageMetaDescriptionQueryMetric.Labels
import com.faire.seo.tasks.ai_content.discover_page.metrics.DiscoverPageMetaDescriptionQueryMetric.Pipeline
import com.faire.seo.tasks.ai_content.discover_page.metrics.DiscoverPageMetaDescriptionQueryMetric.Result
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SEO)
internal class DiscoverPageMetaDescriptionTask @Inject constructor(
    private val seoKeywordService: SeoKeywordService,
    private val seoUrlUtilities: SeoUrlUtilities,
    private val discoverPageAiContentProvider: DiscoverPageAiContentProvider,
    private val jobPublisher: JobPublisher,
) : Task {
    override fun doWork() {
        for (localeKey in LOCALES) {
            publishJobsForLocale(localeKey)
        }
    }

    private fun publishJobsForLocale(localeKey: LocaleKey) {
        val country = localeKey.country ?: Country.USA
        val queries = seoKeywordService.getInternalPopularKeywords(
            maxResults = MAX_RESULTS,
            localeKey = localeKey,
        )
            .asSequence()
            .map { seoUrlUtilities.normalizeSearchTerm(it).lowercase() }
            .distinct()
            .toList()

        val existingContent = discoverPageAiContentProvider.loadFromDynamo(
            queries.map { DiscoverPageKey(localeKey, it) },
        )
        val jobs = queries
            .asSequence()
            .filter { existingContent[DiscoverPageKey(localeKey, it)]?.metaDescriptionAiText.isNullOrBlank() }
            .map {
                DiscoverPageMetaDescriptionJob(
                    query = it,
                    country = country,
                    language = localeKey.language,
                )
            }
            .toList()

        if (jobs.isNotEmpty()) {
            DiscoverPageMetaDescriptionQueryMetric.record(
                jobs.size,
                Labels.PIPELINE withValue Pipeline.KEYWORD_SCAN,
                Labels.RESULT withValue Result.NEEDS_META_DESCRIPTION,
                Labels.COUNTRY withValue country,
            )
        }

        jobPublisher.publishInBatch(jobs)
    }

    companion object {
        val LOCALES = listOf(
            LocaleKey(Country.USA, Language.ENG),
            LocaleKey(Country.GBR, Language.ENG),
            LocaleKey(Country.CAN, Language.ENG),
        )
        const val MAX_RESULTS = 100_000
    }
}
