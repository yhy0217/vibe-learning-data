package com.faire.catalogs.products.localization

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product.LifecycleState
import com.faire.test.RunJobs
import com.faire.translator.client.jobs.RequestMachineTranslationJob
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TRANSLATIONS)
@MiskTest(startService = true)
internal class CatalogsKickStartProductLocalizationLifecycleBeforeStateChangeListenerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun `setup data`() {
        brand = brandBuilderProvider.get().build()
        jobPublisher.clearJobs<RequestMachineTranslationJob>()
    }

    @Test
    @RunJobs
    fun `on product first published, translations are triggered`() {
        // Create a product, this will trigger a product moving to be "first published"
        productBuilderProvider.get()
            .setLifecycleState(LifecycleState.PUBLISHED)
            .build(brand)

        val translationJobs = jobPublisher.takePublishedJobs<RequestMachineTranslationJob>()
        val productTranslationsRequested = translationJobs
            .flatMap { it.translationsToRequest.filter { t -> t.fieldIdentifier.startsWith("products.") } }

        assertThat(productTranslationsRequested).hasSize(2 * 2) // two fields, two locales
        assertThat(productTranslationsRequested.mapToSet { it.targetLocaleKey })
            .containsExactlyInAnyOrder(LocaleKey.GERMAN, LocaleKey.FRENCH)
    }
}
