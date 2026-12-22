package com.faire.catalogs.products.localization

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.localization.jobs.KickStartProductLocalizationJob
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.translator.client.jobs.RequestMachineTranslationJob
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val CUSTOMIZATION_INSTRUCTIONS_FIELD_IDENTIFIER_PREFIX = "product_customizations.instructions."
private const val CUSTOMIZATION_FIELD_NAME_FIELD_IDENTIFIER_PREFIX = "product_customizations.field_name."
private const val CUSTOMIZATION_ALLOWED_VALUE_FIELD_IDENTIFIER_PREFIX = "product_customization_allowed_values.value."

@TagProductArea(ProductArea.TRANSLATIONS)
@MiskTest(startService = false)
internal class KickStartProductLocalizationJobHandlerTest {
    @MiskTestModule
    private val module = KickStartProductLocalizationTestModule

    @Inject
    private lateinit var kickStartHandler: KickStartProductLocalizationJobHandler

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var kickStartProductLocalizationTestProducts: KickStartProductLocalizationTestProducts

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `legacy kick-start handler requests customization translations`() {
        val productToken = kickStartProductLocalizationTestProducts.createPublishedProductWithListCustomization(brand)

        kickStartHandler.handle(KickStartProductLocalizationJob(productToken))

        val customizationTranslationsRequested = jobPublisher
            .takePublishedJobs<RequestMachineTranslationJob>()
            .flatMap { job ->
                job.translationsToRequest.filter { request ->
                    request.fieldIdentifier.startsWith(CUSTOMIZATION_INSTRUCTIONS_FIELD_IDENTIFIER_PREFIX) ||
                        request.fieldIdentifier.startsWith(CUSTOMIZATION_FIELD_NAME_FIELD_IDENTIFIER_PREFIX)
                }
            }

        assertThat(customizationTranslationsRequested).hasSize(2 * 2)
        assertThat(customizationTranslationsRequested.mapToSet { it.targetLocaleKey })
            .containsExactlyInAnyOrder(LocaleKey.GERMAN, LocaleKey.FRENCH)
    }

    @Test
    fun `legacy kick-start handler requests list customization allowed value translations`() {
        val productToken = kickStartProductLocalizationTestProducts.createPublishedProductWithListCustomization(brand)

        kickStartHandler.handle(KickStartProductLocalizationJob(productToken))

        val allowedValueTranslationsRequested = jobPublisher
            .takePublishedJobs<RequestMachineTranslationJob>()
            .flatMap { job ->
                job.translationsToRequest.filter { request ->
                    request.fieldIdentifier.startsWith(CUSTOMIZATION_ALLOWED_VALUE_FIELD_IDENTIFIER_PREFIX)
                }
            }

        assertThat(allowedValueTranslationsRequested).hasSize(2 * 2)
        assertThat(allowedValueTranslationsRequested.mapToSet { it.targetLocaleKey })
            .containsExactlyInAnyOrder(LocaleKey.GERMAN, LocaleKey.FRENCH)
    }
}
