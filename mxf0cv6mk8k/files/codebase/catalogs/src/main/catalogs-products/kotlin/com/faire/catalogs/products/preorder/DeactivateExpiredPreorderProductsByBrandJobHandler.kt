package com.faire.catalogs.products.preorder

import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.products.preorder.jobs.DeactivateExpiredPreorderProductsByBrandJob
import com.faire.catalogs.products.preorder.jobs.ExpiredProductPreorderDateJob
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.settings.LocalizationSetting
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@TagProductArea(ProductArea.PREORDERS)
@Singleton
internal class DeactivateExpiredPreorderProductsByBrandJobHandler @Inject constructor(
    private val clock: Clock,
    private val dataLoader: DataLoader,
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
    private val transactor: Transactor,
) : JobHandler<DeactivateExpiredPreorderProductsByBrandJob> {
    override fun handle(job: DeactivateExpiredPreorderProductsByBrandJob): JobRun {
        val (localeKey, productsToDeactivate) = transactor.callFollowerReadOnly { session ->
            val brandOwnerLocaleKey = BrandQueries.findByToken(session, job.brandToken).owner?.localeKey
            val localeKey = brandOwnerLocaleKey?.broadenToSupportedLocale(
                settings.get(LocalizationSetting.SUPPORTED_LOCALES),
            ) ?: LocaleKey.ENGLISH

            val now = clock.currentDateTime()

            val productsToDeactivate = dataLoader.productsWithOptionsToDeactivate(session, job.brandToken, now) +
                dataLoader.productWithOptionsToConvertToImmediate(session, job.brandToken, now)

            localeKey to productsToDeactivate
        }

        val deactivateJobsToPublish = productsToDeactivate.chunked(100).map { productTokens ->
            ExpiredProductPreorderDateJob(
                brandToken = job.brandToken,
                productTokens = productTokens,
                localeKey = localeKey,
            )
        }

        jobPublisher.publishInBatch(deactivateJobsToPublish)

        return JobRun.done()
    }

    /**
     * DataLoader to fetch token pairs for products to be deactivated or converted to ats
     */
    interface DataLoader {
        fun productsWithOptionsToDeactivate(
            session: ReadSession,
            brandToken: Token<BRAND>,
            now: DateTime,
        ): Set<Token<PRODUCT>>

        fun productWithOptionsToConvertToImmediate(
            session: ReadSession,
            brandToken: Token<BRAND>,
            now: DateTime,
        ): Set<Token<PRODUCT>>
    }
}
