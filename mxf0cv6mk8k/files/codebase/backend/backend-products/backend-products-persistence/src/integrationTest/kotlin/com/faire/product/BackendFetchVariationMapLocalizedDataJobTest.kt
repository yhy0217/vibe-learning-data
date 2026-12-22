package com.faire.product

import com.faire.catalogs.client.fake.MockCatalogsRPCServiceGetProductVariationMapLocalizedDataBlockingServer
import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.catalogs.products.createProductVariationMap
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.BackendTranslationOwnerSourceCheckerModule
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.products.toDataClass
import com.faire.proto.data.ProductVariationType
import com.faire.retailers.internal_service.InternalGetProductVariationLocalizedDataResponse
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import com.faire.test.ShareInjectorByModule
import com.faire.translator.client.jobs.RequestMachineTranslationJob
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private val PRODUCT_TOKEN = "p_product".toToken<PRODUCT>()
private val BRAND_TOKEN = "b_brand".toToken<BRAND>()
private val RED_BLUE_VARIATION_MAP_ENTRY = ProductVariationMapEvent.Entry(
    name = "color",
    type = ProductVariationType.COLOR,
    values = listOf(
        ProductVariationMapEvent.Value(
            value = "red",
            orderIndex = 0,
            images = listOf(),
        ),
        ProductVariationMapEvent.Value(
            value = "blue",
            orderIndex = 1,
            images = listOf(),
        ),
    ),
)
private val RED_BLUE_VARIATION_MAP_LOCALIZED_DATA = InternalGetProductVariationLocalizedDataResponse(
    productToken = PRODUCT_TOKEN.id,
    version = 0,
    entries = listOf(
        InternalGetProductVariationLocalizedDataResponse.Entry(
            name = RED_BLUE_VARIATION_MAP_ENTRY.name,
            translations = listOf(
                InternalGetProductVariationLocalizedDataResponse.Translation(
                    localeKey = LocaleKey.ENGLISH.toProto(),
                    source = InternalGetProductVariationLocalizedDataResponse.Translation.Source.USER,
                    state = InternalGetProductVariationLocalizedDataResponse.Translation.State.TRANSLATED,
                    text = RED_BLUE_VARIATION_MAP_ENTRY.name,
                ),
                InternalGetProductVariationLocalizedDataResponse.Translation(
                    localeKey = LocaleKey.FRENCH.toProto(),
                    source = InternalGetProductVariationLocalizedDataResponse.Translation.Source.AMAZON,
                    state = InternalGetProductVariationLocalizedDataResponse.Translation.State.DIRTY,
                    text = RED_BLUE_VARIATION_MAP_ENTRY.name + " (fr)",
                ),
            ),
            values = RED_BLUE_VARIATION_MAP_ENTRY.values.map { value ->
                InternalGetProductVariationLocalizedDataResponse.EntryValue(
                    value_ = value.value,
                    translations = listOf(
                        InternalGetProductVariationLocalizedDataResponse.Translation(
                            localeKey = LocaleKey.ENGLISH.toProto(),
                            source = InternalGetProductVariationLocalizedDataResponse.Translation.Source.USER,
                            state = InternalGetProductVariationLocalizedDataResponse.Translation.State.TRANSLATED,
                            text = value.value,
                        ),
                        InternalGetProductVariationLocalizedDataResponse.Translation(
                            localeKey = LocaleKey.FRENCH.toProto(),
                            source = InternalGetProductVariationLocalizedDataResponse.Translation.Source.TRANSLATOR,
                            state = InternalGetProductVariationLocalizedDataResponse.Translation.State.PENDING,
                            text = value.value + " (fr)",
                        ),
                    ),
                )
            },
        ),
    ),
)

@TagProductArea(ProductArea.TRANSLATIONS)
@ShareInjectorByModule(moduleName = "BackendProductsPersistenceTranslationOwnerCheckerTestModule", BackendTranslationOwnerSourceCheckerModule::class)
internal class BackendFetchVariationMapLocalizedDataJobTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .addOverrideModules(BackendProductsPersistenceTranslationOwnerCheckerTestModule)
        .build()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var mockCatalogsRPCServiceGetProductVariationMapLocalizedDataBlockingServer:
        MockCatalogsRPCServiceGetProductVariationMapLocalizedDataBlockingServer

    @Test
    fun `job is skipped if local variation map is updated`() {
        val event = serviceEventFixture.createProductVariationMap(PRODUCT_TOKEN, BRAND_TOKEN, RED_BLUE_VARIATION_MAP_ENTRY)
        mockCatalogsRPCServiceGetProductVariationMapLocalizedDataBlockingServer.provideVariationMapLocalizedDataResponse(
            productToken = PRODUCT_TOKEN,
            localizedData = RED_BLUE_VARIATION_MAP_LOCALIZED_DATA.copy(version = event.version),
        )

        jobPublisher.publish(BackendFetchVariationMapLocalizedDataJob(PRODUCT_TOKEN, event.version + 1))

        transactor.callPrimaryReadOnly { session ->
            val dbVariationMap = MutableProductVariationMapQueries.singleByProductToken(session, PRODUCT_TOKEN)
            assertThat(dbVariationMap.entries.flatMap { it.localizedData }).isEmpty()
            assertThat(dbVariationMap.entries.flatMap { it.valueEntries }.flatMap { it.localizedData }).isEmpty()
        }
    }

    @Test
    fun `job is skipped if remote variation map is updated`() {
        val event = serviceEventFixture.createProductVariationMap(PRODUCT_TOKEN, BRAND_TOKEN, RED_BLUE_VARIATION_MAP_ENTRY)

        mockCatalogsRPCServiceGetProductVariationMapLocalizedDataBlockingServer.provideVariationMapLocalizedDataResponse(
            productToken = PRODUCT_TOKEN,
            localizedData = RED_BLUE_VARIATION_MAP_LOCALIZED_DATA.copy(version = event.version + 1),
        )

        jobPublisher.publish(BackendFetchVariationMapLocalizedDataJob(PRODUCT_TOKEN, event.version + 1))

        transactor.callPrimaryReadOnly { session ->
            val dbVariationMap = MutableProductVariationMapQueries.singleByProductToken(session, PRODUCT_TOKEN)
            assertThat(dbVariationMap.entries.flatMap { it.localizedData }).isEmpty()
            assertThat(dbVariationMap.entries.flatMap { it.valueEntries }.flatMap { it.localizedData }).isEmpty()
        }
    }

    @Test
    @RunJobs
    fun `localized data is fetched and saved for variation map`() {
        mockCatalogsRPCServiceGetProductVariationMapLocalizedDataBlockingServer.provideVariationMapLocalizedDataResponse(
            productToken = PRODUCT_TOKEN,
            localizedData = RED_BLUE_VARIATION_MAP_LOCALIZED_DATA,
        )
        serviceEventFixture.createProductVariationMap(PRODUCT_TOKEN, BRAND_TOKEN, RED_BLUE_VARIATION_MAP_ENTRY)

        transactor.callPrimaryReadOnly { session ->
            val dbVariationMap = MutableProductVariationMapQueries.singleByProductToken(session, PRODUCT_TOKEN)
            assertThat(
                dbVariationMap.entries
                    .flatMap { it.localizedData }
                    .map { it.nameTranslation.toTranslation() },
            ).containsExactlyInAnyOrderElementsOf(
                RED_BLUE_VARIATION_MAP_LOCALIZED_DATA.entries
                    .flatMap { it.translations }
                    .map { it.toDataClass() },
            )
            assertThat(
                dbVariationMap.entries.asSequence()
                    .flatMap { it.valueEntries }
                    .flatMap { it.localizedData }
                    .map { it.valueTranslation.toTranslation() }
                    .toList(),
            ).containsExactlyInAnyOrderElementsOf(
                RED_BLUE_VARIATION_MAP_LOCALIZED_DATA.entries.asSequence()
                    .flatMap { it.values }
                    .flatMap { it.translations }
                    .map { it.toDataClass() }
                    .toList(),
            )
        }
    }

    @Test
    @RunJobs
    fun `when an entry name translation is updated, machine translation is not requested`() {
        mockCatalogsRPCServiceGetProductVariationMapLocalizedDataBlockingServer.provideVariationMapLocalizedDataResponse(
            productToken = PRODUCT_TOKEN,
            localizedData = RED_BLUE_VARIATION_MAP_LOCALIZED_DATA,
        )

        val event = serviceEventFixture.createProductVariationMap(PRODUCT_TOKEN, BRAND_TOKEN, RED_BLUE_VARIATION_MAP_ENTRY)

        mockCatalogsRPCServiceGetProductVariationMapLocalizedDataBlockingServer.provideVariationMapLocalizedDataResponse(
            productToken = PRODUCT_TOKEN,
            localizedData = overrideEntryNameTranslations(RED_BLUE_VARIATION_MAP_LOCALIZED_DATA),
        )

        jobPublisher.publish(BackendFetchVariationMapLocalizedDataJob(PRODUCT_TOKEN, event.version))

        assertThat(jobPublisher.publishedJobs<RequestMachineTranslationJob>()).isEmpty()
    }

    @Test
    @RunJobs
    fun `when an entry value translation is updated, machine translation is not requested`() {
        mockCatalogsRPCServiceGetProductVariationMapLocalizedDataBlockingServer.provideVariationMapLocalizedDataResponse(
            productToken = PRODUCT_TOKEN,
            localizedData = RED_BLUE_VARIATION_MAP_LOCALIZED_DATA,
        )

        val event = serviceEventFixture.createProductVariationMap(PRODUCT_TOKEN, BRAND_TOKEN, RED_BLUE_VARIATION_MAP_ENTRY)

        mockCatalogsRPCServiceGetProductVariationMapLocalizedDataBlockingServer.provideVariationMapLocalizedDataResponse(
            productToken = PRODUCT_TOKEN,
            localizedData = overrideEntryValueTranslations(RED_BLUE_VARIATION_MAP_LOCALIZED_DATA),
        )

        jobPublisher.publish(BackendFetchVariationMapLocalizedDataJob(PRODUCT_TOKEN, event.version))

        assertThat(jobPublisher.publishedJobs<RequestMachineTranslationJob>()).isEmpty()
    }

    private fun overrideEntryNameTranslations(
        response: InternalGetProductVariationLocalizedDataResponse,
    ): InternalGetProductVariationLocalizedDataResponse {
        return response.copy(
            entries = response.entries.map { entry ->
                entry.copy(
                    name = entry.name,
                    translations = entry.translations.map { translation ->
                        translation.copy(
                            text = translation.text + " (override)",
                        )
                    },
                )
            },
        )
    }

    private fun overrideEntryValueTranslations(
        response: InternalGetProductVariationLocalizedDataResponse,
    ): InternalGetProductVariationLocalizedDataResponse {
        return response.copy(
            entries = response.entries.map { entry ->
                entry.copy(
                    values = entry.values.map { value ->
                        value.copy(
                            translations = value.translations.map { translation ->
                                translation.copy(
                                    text = translation.text + " (override)",
                                )
                            },
                        )
                    },
                )
            },
        )
    }
}
