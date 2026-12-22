package com.faire.seo.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TaxonomyTranslationSeeder
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringIdentifier
import com.faire.proto.languages.Language
import com.faire.search.filters.SearchFilterKeys.TAXONOMY_TYPE_KEY_PREFIX
import com.faire.settings.LocalizationSetting
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val ENGLISH_NAME = "Candles"
private const val ENGLISH_GROUP_NAME = "Home Fragrance"
private const val CRDB_NAME = "Bougies CRDB"
private const val CRDB_GROUP_NAME = "Parfums d'intérieur CRDB"
private const val DYNAMO_GROUP_NAME = "Parfums d'intérieur Dynamo"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEO)
internal class CategoryOrTaxonomyDataProviderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var provider: CategoryOrTaxonomyDataProvider

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var taxonomyTranslationSeeder: TaxonomyTranslationSeeder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(
            LocalizationSetting.SUPPORTED_LOCALES,
            setOf(LocaleKey.ENGLISH, LocaleKey.FRENCH),
        )
        val taxonomyType = testSetupHelper.createTaxonomyType(
            name = ENGLISH_NAME,
            groupName = ENGLISH_GROUP_NAME,
            groupNameLocalizableStringId = LocalizableStringIdentifier.generate(),
        )
        testSetupHelper.createTaxonomyTypeLocalizedData(
            localeKey = LocaleKey.FRENCH,
            taxonomyType = ENGLISH_NAME,
            name = CRDB_NAME,
            groupName = CRDB_GROUP_NAME,
        )
        taxonomyTranslationSeeder.seed(
            rootToken = taxonomyType.token,
            field = LocalizableField.TAXONOMY_TYPES__GROUP_NAME,
            stringIdentifier = taxonomyType.groupNameLocalizableStringId!!,
            sourceText = ENGLISH_GROUP_NAME,
            text = DYNAMO_GROUP_NAME,
            locale = LocaleKey.FRENCH,
        )
    }

    @Test
    fun `titles a taxonomy group with its Dynamo group name in French`() {
        val retailerUser = retailerUserTesterFactory.create(language = Language.FRA)

        val data = retailerUser.inSession {
            provider.getCategoryOrTaxonomyData(TAXONOMY_TYPE_KEY_PREFIX + ENGLISH_GROUP_NAME)!!
        }

        with(data) {
            assertThat(title).isEqualTo(DYNAMO_GROUP_NAME)
            assertThat(englishGroupName).isEqualTo(ENGLISH_GROUP_NAME)
            assertThat(searchFilterKey).isEqualTo(TAXONOMY_TYPE_KEY_PREFIX + ENGLISH_GROUP_NAME)
        }
    }

    @Test
    fun `titles a taxonomy group with its English group name in English`() {
        val retailerUser = retailerUserTesterFactory.create()

        val data = retailerUser.inSession {
            provider.getCategoryOrTaxonomyData(TAXONOMY_TYPE_KEY_PREFIX + ENGLISH_GROUP_NAME)!!
        }

        with(data) {
            assertThat(title).isEqualTo(ENGLISH_GROUP_NAME)
            assertThat(englishGroupName).isEqualTo(ENGLISH_GROUP_NAME)
        }
    }
}
