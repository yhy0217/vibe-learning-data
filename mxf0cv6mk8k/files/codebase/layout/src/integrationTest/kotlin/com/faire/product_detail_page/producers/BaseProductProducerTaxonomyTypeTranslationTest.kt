package com.faire.product_detail_page.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.layout.TaxonomyTranslationSeeder
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringIdentifier
import com.faire.proto.data.TaxonomyType
import com.faire.proto.languages.Language
import com.faire.settings.LocalizationSetting
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val ENGLISH_NAME = "Candles"
private const val ENGLISH_GROUP_NAME = "Home Fragrance"
private const val ENGLISH_CLEAN_NAME = "Candle"
private const val DYNAMO_NAME = "Bougies Dynamo"
private const val DYNAMO_GROUP_NAME = "Parfums d'intérieur Dynamo"
private const val DYNAMO_CLEAN_NAME = "Bougie Dynamo"

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class BaseProductProducerTaxonomyTypeTranslationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var producer: BaseProductProducer

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var taxonomyTranslationSeeder: TaxonomyTranslationSeeder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Test
    fun `wires the product's taxonomy type with its Dynamo names in the viewer's locale`() {
        settingsMutator.writeSingleValue(
            LocalizationSetting.SUPPORTED_LOCALES,
            setOf(LocaleKey.ENGLISH, LocaleKey.FRENCH),
        )
        val taxonomyType = testSetupHelper.createTaxonomyType(
            name = ENGLISH_NAME,
            cleanName = ENGLISH_CLEAN_NAME,
            groupName = ENGLISH_GROUP_NAME,
            nameLocalizableStringId = LocalizableStringIdentifier.generate(),
            groupNameLocalizableStringId = LocalizableStringIdentifier.generate(),
            cleanNameLocalizableStringId = LocalizableStringIdentifier.generate(),
        )
        listOf(
            Triple(LocalizableField.TAXONOMY_TYPES__NAME, taxonomyType.nameLocalizableStringId!!, DYNAMO_NAME),
            Triple(
                LocalizableField.TAXONOMY_TYPES__GROUP_NAME,
                taxonomyType.groupNameLocalizableStringId!!,
                DYNAMO_GROUP_NAME,
            ),
            Triple(
                LocalizableField.TAXONOMY_TYPES__CLEAN_NAME,
                taxonomyType.cleanNameLocalizableStringId!!,
                DYNAMO_CLEAN_NAME,
            ),
        ).forEach { (field, stringIdentifier, text) ->
            taxonomyTranslationSeeder.seed(
                rootToken = taxonomyType.token,
                field = field,
                stringIdentifier = stringIdentifier,
                sourceText = ENGLISH_NAME,
                text = text,
                locale = LocaleKey.FRENCH,
            )
        }
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token, taxonomyType = ENGLISH_NAME)
        val retailerUser = retailerUserTesterFactory.create(language = Language.FRA)

        val layoutProduct = retailerUser.inSession {
            producer.produces(
                productToken = product.token,
                sessionData = FakeRetailerSessionData(retailerToken = retailerUser.token),
            ).product
        }

        assertThat(layoutProduct.taxonomyType).isEqualTo(
            TaxonomyType(
                token = taxonomyType.token.id,
                name = DYNAMO_NAME,
                groupName = DYNAMO_GROUP_NAME,
                cleanName = DYNAMO_CLEAN_NAME,
            ),
        )
    }
}
