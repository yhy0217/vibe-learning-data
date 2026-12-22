package com.faire.catalogs.products.preorder

import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.catalogs.persistence.replicated.entities.DbCatalogUser
import com.faire.catalogs.products.preorder.jobs.DeactivateExpiredPreorderProductsByBrandJob
import com.faire.catalogs.products.preorder.jobs.ExpiredProductPreorderDateJob
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.NoopJobPublisher
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.settings.LocalizationSetting
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val SHARED_TOKEN_COUNT = 5
private const val DEACTIVATE_ONLY_TOKEN_COUNT = 96
private const val CONVERT_ONLY_TOKEN_COUNT = 4

@TagProductArea(ProductArea.PREORDERS)
internal class DeactivateExpiredPreorderProductsByBrandJobHandlerTest {
    private val readSession: ReadSession = mockk(relaxed = true)
    private val transactor: Transactor = mockk()
    private val jobPublisher = NoopJobPublisher()
    private val clock = TestClock()
    private val settings: Settings = mockk()

    private val expectedBrandToken = Token.generate<BRAND>()

    @BeforeEach
    fun setUp() {
        mockkObject(BrandQueries)

        every {
            transactor.callFollowerReadOnly<Pair<LocaleKey, Set<Token<PRODUCT>>>>(any())
        } answers {
            firstArg<(ReadSession) -> Pair<LocaleKey, Set<Token<PRODUCT>>>>().invoke(readSession)
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(BrandQueries)
    }

    @Test
    fun `unions and dedups both data loader results, chunks them by 100, and publishes with the resolved locale`() {
        val sharedTokens = List(SHARED_TOKEN_COUNT) { Token.generate<PRODUCT>() }.toSet()
        val deactivateOnlyTokens = List(DEACTIVATE_ONLY_TOKEN_COUNT) { Token.generate<PRODUCT>() }.toSet()
        val convertOnlyTokens = List(CONVERT_ONLY_TOKEN_COUNT) { Token.generate<PRODUCT>() }.toSet()

        stubBrandOwnerLocale(LocaleKey.FRENCH)
        every { settings.get(LocalizationSetting.SUPPORTED_LOCALES) } returns setOf(LocaleKey.ENGLISH, LocaleKey.FRENCH)

        val handler = createHandler(
            FakeDataLoader(
                productsToDeactivate = sharedTokens + deactivateOnlyTokens,
                productsToConvertToImmediate = sharedTokens + convertOnlyTokens,
            ),
        )

        val result = handler.handle(DeactivateExpiredPreorderProductsByBrandJob(brandToken = expectedBrandToken))

        assertThat(result).isEqualTo(JobRun.done())

        val publishedJobs = jobPublisher.takePublishedJobs<ExpiredProductPreorderDateJob>()
        val publishedTokens = publishedJobs.flatMap { it.productTokens }

        assertThat(publishedTokens).hasSize(SHARED_TOKEN_COUNT + DEACTIVATE_ONLY_TOKEN_COUNT + CONVERT_ONLY_TOKEN_COUNT)
        assertThat(publishedTokens.toSet()).isEqualTo(sharedTokens + deactivateOnlyTokens + convertOnlyTokens)
        assertThat(publishedJobs.map { it.productTokens.size }).containsExactlyInAnyOrder(100, 5)

        for (job in publishedJobs) {
            with(job) {
                assertThat(brandToken).isEqualTo(expectedBrandToken)
                assertThat(localeKey).isEqualTo(LocaleKey.FRENCH)
            }
        }
    }

    @Test
    fun `falls back to English locale when the brand has no owner`() {
        stubBrandOwnerLocale(localeKey = null)

        val productToken = Token.generate<PRODUCT>()
        val handler = createHandler(FakeDataLoader(productsToDeactivate = setOf(productToken)))

        handler.handle(DeactivateExpiredPreorderProductsByBrandJob(brandToken = expectedBrandToken))

        val publishedJob = jobPublisher.takePublishedJobs<ExpiredProductPreorderDateJob>().single()
        assertThat(publishedJob.localeKey).isEqualTo(LocaleKey.ENGLISH)
    }

    private fun createHandler(
        dataLoader: DeactivateExpiredPreorderProductsByBrandJobHandler.DataLoader,
    ): DeactivateExpiredPreorderProductsByBrandJobHandler {
        return DeactivateExpiredPreorderProductsByBrandJobHandler(
            clock = clock,
            dataLoader = dataLoader,
            jobPublisher = jobPublisher,
            settings = settings,
            transactor = transactor,
        )
    }

    private fun stubBrandOwnerLocale(localeKey: LocaleKey?) {
        val brand = mockk<DbCatalogBrand>(relaxed = true) {
            every { owner } returns localeKey?.let { key ->
                mockk<DbCatalogUser>(relaxed = true) {
                    every { this@mockk.localeKey } returns key
                }
            }
        }
        every { BrandQueries.findByToken(any<ReadSession>(), expectedBrandToken) } returns brand
    }

    private class FakeDataLoader(
        private val productsToDeactivate: Set<Token<PRODUCT>> = setOf(),
        private val productsToConvertToImmediate: Set<Token<PRODUCT>> = setOf(),
    ) : DeactivateExpiredPreorderProductsByBrandJobHandler.DataLoader {
        override fun productsWithOptionsToDeactivate(
            session: ReadSession,
            brandToken: Token<BRAND>,
            now: DateTime,
        ): Set<Token<PRODUCT>> = productsToDeactivate

        override fun productWithOptionsToConvertToImmediate(
            session: ReadSession,
            brandToken: Token<BRAND>,
            now: DateTime,
        ): Set<Token<PRODUCT>> = productsToConvertToImmediate
    }
}
