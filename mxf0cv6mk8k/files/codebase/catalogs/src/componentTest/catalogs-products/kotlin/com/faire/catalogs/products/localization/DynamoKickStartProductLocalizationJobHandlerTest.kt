package com.faire.catalogs.products.localization

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.localization.jobs.DynamoKickStartProductLocalizationJob
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.translator.EnqueueTranslationsForLocalesRequest.EnqueueTranslationsForLocalesRequestItem
import com.faire.translator.client.FakeTranslatorClient
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TRANSLATIONS)
@MiskTest(startService = false)
internal class DynamoKickStartProductLocalizationJobHandlerTest {
    @MiskTestModule
    private val module = KickStartProductLocalizationTestModule

    @Inject
    private lateinit var dynamoKickStartHandler: DynamoKickStartProductLocalizationJobHandler

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var kickStartProductLocalizationTestProducts: KickStartProductLocalizationTestProducts

    @Inject
    private lateinit var translatorClient: FakeTranslatorClient

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `dynamo kick-start handler enqueues customization translations`() {
        val productToken = kickStartProductLocalizationTestProducts.createPublishedProductWithListCustomization(brand)

        dynamoKickStartHandler.handle(
            DynamoKickStartProductLocalizationJob(
                productToken = productToken,
                currentUserLocaleKey = LocaleKey.ENGLISH,
            ),
        )

        val customizationFieldNames = setOf(
            LocalizableField.PRODUCT_CUSTOMIZATIONS__FIELD_NAME.name,
            LocalizableField.PRODUCT_CUSTOMIZATIONS__INSTRUCTIONS.name,
        )
        val customizationRequests = enqueueRequestsForFields(customizationFieldNames)

        assertGermanAndFrenchExcludingEnglishTargets(customizationRequests, expectedSize = 2)
    }

    @Test
    fun `dynamo kick-start handler enqueues list customization allowed value translations`() {
        val productToken = kickStartProductLocalizationTestProducts.createPublishedProductWithListCustomization(brand)

        dynamoKickStartHandler.handle(
            DynamoKickStartProductLocalizationJob(
                productToken = productToken,
                currentUserLocaleKey = LocaleKey.ENGLISH,
            ),
        )

        val allowedValueFieldNames = setOf(LocalizableField.PRODUCT_CUSTOMIZATION_ALLOWED_VALUES__VALUE.name)
        val allowedValueRequests = enqueueRequestsForFields(allowedValueFieldNames)

        assertGermanAndFrenchExcludingEnglishTargets(allowedValueRequests, expectedSize = 2)
    }

    private fun assertGermanAndFrenchExcludingEnglishTargets(
        requests: List<EnqueueTranslationsForLocalesRequestItem>,
        expectedSize: Int,
    ) {
        assertThat(requests)
            .hasSize(expectedSize)
            .allSatisfy { requestItem -> assertTargetLocalesAreGermanAndFrench(requestItem) }
    }

    private fun assertTargetLocalesAreGermanAndFrench(requestItem: EnqueueTranslationsForLocalesRequestItem) {
        val targetLocales = requestItem.targetLocaleKeys
            .mapNotNull { LocaleKey.fromProto(it) }
            .filter { it != LocaleKey.ENGLISH }
        assertThat(targetLocales).containsExactlyInAnyOrder(LocaleKey.GERMAN, LocaleKey.FRENCH)
    }

    private fun enqueueRequestsForFields(fieldNames: Set<String>): List<EnqueueTranslationsForLocalesRequestItem> {
        return translatorClient.enqueueTranslationsForLocalesProtoRequests
            .flatMap { it.requestItems }
            .filter { item ->
                val fieldName = item.localizableStringId?.substringAfter("#")?.substringBefore("#")
                fieldName in fieldNames
            }
    }
}
