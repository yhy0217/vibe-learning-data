package com.faire.layout.logged_out_store_type_page

import com.faire.core.cache.InMemoryCacheProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

// Active Google store types are config-like and essentially never change, so a long TTL keeps
// reloads infrequent; a new store type or translation simply waits for the next refresh, which
// is harmless. Matches the monolith's StoreTypeSlugResolver.
private val CACHE_TTL: Duration = Duration.ofHours(12)

/**
 * Canonical name + per-locale translations for a single active Google store type. Cached so that both
 * slug → canonical lookups and slug + locale → localized display name resolutions can be served from the
 * same in-memory map without re-reading the database.
 *
 * [translationsByLocaleId] is keyed by [LocaleKey.toLocaleId] (e.g. `"en"`, `"en_GB"`, `"fr"`).
 */
internal data class LocalizedStoreTypeRecord(
    val canonicalGoogleStoreType: String,
    val translationsByLocaleId: Map<String, String>,
)

internal data class ActiveStoreType(
    val slug: String,
    val displayName: String,
)

internal object ActiveStoreTypes {
    fun fromRecords(
        recordsBySlug: Map<String, LocalizedStoreTypeRecord>,
        localeKey: LocaleKey,
    ): List<ActiveStoreType> {
        return recordsBySlug.entries
            .sortedBy { (slug, _) -> slug }
            .map { (slug, record) ->
                ActiveStoreType(
                    slug = slug,
                    displayName = resolveLocalizedDisplayName(record, localeKey),
                )
            }
    }

    fun resolveLocalizedDisplayName(record: LocalizedStoreTypeRecord, localeKey: LocaleKey): String {
        val effectiveLocaleKey = if (localeKey == LocaleKey.GIBBERISH || localeKey == LocaleKey.STRING_ID) {
            LocaleKey.ENGLISH
        } else {
            localeKey
        }
        return record.translationsByLocaleId[effectiveLocaleKey.toLocaleId()]
            ?: effectiveLocaleKey.broadenKeyScope()?.let { record.translationsByLocaleId[it.toLocaleId()] }
            ?: record.canonicalGoogleStoreType
    }
}

@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class GoogleStoreTypeSlugResolver @Inject constructor(
    private val transactor: Transactor,
    inMemoryCacheProvider: InMemoryCacheProvider,
) {
    // The whole slug → record map is held in memory under a single cache key and refreshed once per TTL
    // per instance, matching the monolith's StoreTypeSlugResolver: the active store-type set is a few
    // thousand config-like rows, so every lookup (hits AND misses) is a heap read with no per-request
    // Redis fetch or deserialization, and per-slug caching would either re-query for unknown slugs or
    // grow a key per crawler/typo probe. The map is keyed by the persisted [DbGoogleStoreType.slug]
    // (derived once at write time on the source table and replicated here) so URL slugs stay stable even
    // if the kebab-case helper's behavior changes.
    private val cache = inMemoryCacheProvider.getCache(
        cacheLoader = { _: Unit -> loadStoreTypeRecords() },
        cacheName = "GoogleStoreTypeSlugResolver.localized",
        recordMetrics = true,
        expireAfterWrite = CACHE_TTL,
    )

    /**
     * Resolves a URL slug to the canonical Google store type, or null if the slug does not match an active
     * store type. Trims whitespace and lowercases the input so callers don't have to: the persisted slug is
     * built from [com.faire.common.toKebabCaseIdentifier], which lowercases, so a verbatim mixed-case slug
     * like "Coffee-Shop" would otherwise silently miss the lookup.
     */
    fun resolveSlug(slug: String): String? = cache.get(Unit)[slug.trim().lowercase()]?.canonicalGoogleStoreType

    fun activeStoreTypes(localeKey: LocaleKey): List<ActiveStoreType> {
        return ActiveStoreTypes.fromRecords(cache.get(Unit), localeKey)
    }

    /**
     * Returns a locale-appropriate display name for [slug], suitable for substituting into a translated
     * sentence (e.g. "Shop products for your {storeTypeName}").
     *
     * Falls through to the canonical English [LocalizedStoreTypeRecord.canonicalGoogleStoreType] when no
     * translation exists for [localeKey], and returns null when [slug] does not resolve to an active store
     * type.
     *
     * Served entirely from the cached map — no per-request DB reads. Mirrors the locale-fallback logic
     * in [com.faire.localization.DbLocalizableEntity.getDataForLocale]: exact-locale match first, then
     * broadened-scope match (e.g. `en_GB` → `en`), then the canonical English name.
     */
    fun findLocalizedDisplayName(slug: String, localeKey: LocaleKey): String? {
        val record = cache.get(Unit)[slug.trim().lowercase()] ?: return null
        return ActiveStoreTypes.resolveLocalizedDisplayName(record, localeKey)
    }

    fun invalidate() {
        cache.invalidateAll()
    }

    private fun loadStoreTypeRecords(): Map<String, LocalizedStoreTypeRecord> {
        return transactor.callReplicaReadOnly { session ->
            GoogleStoreTypeQueries.mapActiveStoreTypeRecordsBySlug(session)
        }
    }
}
