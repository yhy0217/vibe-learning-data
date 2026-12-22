package com.faire.catalogs.taxonomy

import com.faire.core.localization.persistence.CachingLocalizationDataAccessor
import com.faire.core.localization.persistence.LocalizationDataAccessor
import com.faire.core.localization.persistence.Translation
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableStringId
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.atomic.AtomicInteger

@Singleton
internal class RecordingLocalizationDataAccessor @Inject constructor(
    private val delegate: CachingLocalizationDataAccessor,
) : LocalizationDataAccessor by delegate {
    private val batchedReadCount = AtomicInteger()
    private val perRootReadCount = AtomicInteger()

    val batchedReads: Int get() = batchedReadCount.get()
    val perRootReads: Int get() = perRootReadCount.get()

    fun clear() {
        batchedReadCount.set(0)
        perRootReadCount.set(0)
    }

    override fun getTranslationMap(rootEntityId: String, locale: LocaleKey): Map<LocalizableStringId, Translation> {
        perRootReadCount.incrementAndGet()
        return delegate.getTranslationMap(rootEntityId, locale)
    }

    override fun getTranslationMaps(
        rootEntityIds: Set<String>,
        locale: LocaleKey,
    ): Map<String, Map<LocalizableStringId, Translation>> {
        batchedReadCount.incrementAndGet()
        return delegate.getTranslationMaps(rootEntityIds, locale)
    }
}

internal object RecordingLocalizationDataAccessorModule : KAbstractModule() {
    override fun configure() {
        bind<LocalizationDataAccessor>().to<RecordingLocalizationDataAccessor>()
    }
}
