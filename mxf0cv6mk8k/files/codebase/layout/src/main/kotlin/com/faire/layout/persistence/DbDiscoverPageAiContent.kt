package com.faire.layout.persistence

import com.faire.address.Country
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.languages.Language
import com.faire.proto.layout.DiscoverPageAiContent
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity(name = "discover_page_ai_content")
@Table(name = "discover_page_ai_content")
class DbDiscoverPageAiContent : DbTimestampedEntity, Wireable<DiscoverPageAiContent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbDiscoverPageAiContent>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false)
    lateinit var term: String
        protected set

    @Column(name = "language", nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var language: Language
        protected set

    @Column(name = "country", nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var country: Country
        protected set

    @Column(name = "gpt_model", nullable = false)
    lateinit var gptModel: String
        protected set

    @Column(nullable = false)
    var deleted: Boolean = false
        protected set

    @Column(name = "sub_copy_ai_text")
    var subCopy: String? = null
        protected set

    @Column(name = "related_searches_intro_ai_text")
    var relatedSearchesIntro: String? = null
        protected set

    @Column(name = "featured_brands_intro_ai_text")
    var featuredBrandsIntro: String? = null
        protected set

    @Column(name = "more_to_explore_intro_ai_text")
    var moreToExploreIntro: String? = null
        protected set

    @Column(name = "filtered_section_header_1_ai_text")
    var filteredSectionHeader1: String? = null
        protected set

    @Column(name = "filtered_section_header_2_ai_text")
    var filteredSectionHeader2: String? = null
        protected set

    @Column(name = "filtered_key_1")
    var filteredKey1: String? = null
        protected set

    @Column(name = "filtered_key_2")
    var filteredKey2: String? = null
        protected set

    @Column(name = "query_intent_ai_text")
    var queryIntent: String? = null
        protected set

    private constructor(
        term: String,
        language: Language,
        country: Country,
        gptModel: String,
        subCopy: String?,
        relatedSearchesIntro: String?,
        featuredBrandsIntro: String?,
        moreToExploreIntro: String?,
        filteredSectionHeader1: String?,
        filteredSectionHeader2: String?,
        filteredKey1: String?,
        filteredKey2: String?,
        queryIntent: String?,
    ) : super() {
        id = Id.generate()
        this.term = term
        this.language = language
        this.country = country
        this.gptModel = gptModel
        this.subCopy = subCopy
        this.relatedSearchesIntro = relatedSearchesIntro
        this.featuredBrandsIntro = featuredBrandsIntro
        this.moreToExploreIntro = moreToExploreIntro
        this.filteredSectionHeader1 = filteredSectionHeader1
        this.filteredSectionHeader2 = filteredSectionHeader2
        this.filteredKey1 = filteredKey1
        this.filteredKey2 = filteredKey2
        this.queryIntent = queryIntent
    }

    override fun toWire(wireAdapter: WireAdapter): DiscoverPageAiContent {
        return DiscoverPageAiContent(
            subCopy = subCopy,
            relatedSearchesIntro = relatedSearchesIntro,
            featuredBrandsIntro = featuredBrandsIntro,
            moreToExploreIntro = moreToExploreIntro,
            filteredSectionHeader1 = filteredSectionHeader1,
            filteredSectionHeader2 = filteredSectionHeader2,
            filteredKey1 = filteredKey1,
            filteredKey2 = filteredKey2,
            queryIntent = queryIntent,
            gptModel = gptModel,
            query = term,
            language = language.toString(),
            country = country.toString(),
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun upsert(
            session: WriteSession,
            term: String,
            language: Language,
            country: Country,
            gptModel: String,
            subCopy: String? = null,
            relatedSearchesIntro: String? = null,
            featuredBrandsIntro: String? = null,
            moreToExploreIntro: String? = null,
            filteredSectionHeader1: String? = null,
            filteredSectionHeader2: String? = null,
            filteredKey1: String? = null,
            filteredKey2: String? = null,
            queryIntent: String? = null,
        ): DbDiscoverPageAiContent {
            // Try to find existing record first
            val existing = DiscoverPageAiContentQueries.getDiscoverPageAiContent(
                session = session,
                term = term,
                country = country,
                language = language,
            )

            if (existing != null) {
                // Update existing record with new data
                existing.gptModel = gptModel
                existing.subCopy = subCopy
                existing.relatedSearchesIntro = relatedSearchesIntro
                existing.featuredBrandsIntro = featuredBrandsIntro
                existing.moreToExploreIntro = moreToExploreIntro
                existing.filteredSectionHeader1 = filteredSectionHeader1
                existing.filteredSectionHeader2 = filteredSectionHeader2
                existing.filteredKey1 = filteredKey1
                existing.filteredKey2 = filteredKey2
                existing.queryIntent = queryIntent
                existing.deleted = false // Ensure it's not marked as deleted

                session.update(existing)
                return existing
            }

            // Create new record if none exists
            return create(
                session = session,
                term = term,
                language = language,
                country = country,
                gptModel = gptModel,
                subCopy = subCopy,
                relatedSearchesIntro = relatedSearchesIntro,
                featuredBrandsIntro = featuredBrandsIntro,
                moreToExploreIntro = moreToExploreIntro,
                filteredSectionHeader1 = filteredSectionHeader1,
                filteredSectionHeader2 = filteredSectionHeader2,
                filteredKey1 = filteredKey1,
                filteredKey2 = filteredKey2,
                queryIntent = queryIntent,
            )
        }

        fun create(
            session: WriteSession,
            term: String,
            language: Language,
            country: Country,
            gptModel: String,
            subCopy: String? = null,
            relatedSearchesIntro: String? = null,
            featuredBrandsIntro: String? = null,
            moreToExploreIntro: String? = null,
            filteredSectionHeader1: String? = null,
            filteredSectionHeader2: String? = null,
            filteredKey1: String? = null,
            filteredKey2: String? = null,
            queryIntent: String? = null,
        ): DbDiscoverPageAiContent {
            return session.save(
                DbDiscoverPageAiContent(
                    term = term,
                    language = language,
                    country = country,
                    gptModel = gptModel,
                    subCopy = subCopy,
                    relatedSearchesIntro = relatedSearchesIntro,
                    featuredBrandsIntro = featuredBrandsIntro,
                    moreToExploreIntro = moreToExploreIntro,
                    filteredSectionHeader1 = filteredSectionHeader1,
                    filteredSectionHeader2 = filteredSectionHeader2,
                    filteredKey1 = filteredKey1,
                    filteredKey2 = filteredKey2,
                    queryIntent = queryIntent,
                ),
            )
        }
    }
}
