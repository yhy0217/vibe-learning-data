package com.faire.catalogs.localization.backfill

import com.faire.catalogs.localization.MachineTranslatedFieldJobHandler
import com.faire.catalogs.localization.jobs.MachineTranslatedFieldJob
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.common.TokenType.PRODUCT
import com.faire.core.common.NotifyAfter
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.TranslationSource
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnExposedEntityBackfill
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.query.YawnRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.sql.JoinType

/**
 * Publishes a [MachineTranslatedFieldJob] for every product whose English name or description translation has
 * source [TranslationSource.OVERRIDE], so `machineTranslatedEnglishName` and `machineTranslatedEnglishDescription`
 * are recomputed by [MachineTranslatedFieldJobHandler].
 */
@Singleton
@TagProductArea(ProductArea.TRANSLATIONS)
@NotifyAfter("2027-01-31")
internal class EnglishOverrideMachineTranslatedFieldBackfill @Inject constructor(
    private val jobPublisher: JobPublisher,
) : YawnExposedEntityBackfill<DbCatalogProduct, PRODUCT>() {
    override fun criteria(session: ReadSession): EntityYawnQueryBuilder<DbCatalogProduct, *> {
        return session.createYawnCriteria(DbCatalogProductTable) { products ->
            val localizedData = join(products.localizedData)
            addEq(localizedData.localeId, LocaleKey.ENGLISH.toLocaleId())
            val nameTranslations = join(localizedData.nameTranslation)
            val descriptionTranslations = join(localizedData.descriptionTranslation, JoinType.LEFT_OUTER_JOIN)
            add(
                YawnRestrictions.or(
                    YawnRestrictions.eq(nameTranslations.source, TranslationSource.OVERRIDE),
                    YawnRestrictions.eq(descriptionTranslations.source, TranslationSource.OVERRIDE),
                ),
            )
        }
    }

    override fun backfill(session: WriteSession, entity: DbCatalogProduct, dryRun: Boolean) {
        if (dryRun) {
            return
        }
        jobPublisher.publish(MachineTranslatedFieldJob(entity.token))
    }
}
