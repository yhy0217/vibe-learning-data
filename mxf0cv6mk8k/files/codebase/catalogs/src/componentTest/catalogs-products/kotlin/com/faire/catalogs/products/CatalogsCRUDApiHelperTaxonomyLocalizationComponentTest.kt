package com.faire.catalogs.products

import com.faire.catalogs.CatalogsBuildersComponentTestModule
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.persistence.DbCatalogProductTaxonomyAttributeValue
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.queries.TaxonomyAttributeValueQueries
import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContextModule
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_CATALOGS_261130
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_IN_CATALOGS_261130
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.updateProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.DynamoLocalizableWireAdapter
import com.faire.core.event.ServiceEventFixture
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.localization.persistence.TestLocalizationLookaheadDynamoModule
import com.faire.core.localization.persistence.Translation
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.protos.withoutLegacySaleStateFields
import com.faire.core.session.SessionData
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.time.Clock
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringId
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.Translation.State
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.products.taxonomy.createTaxonomyAttribute
import com.faire.products.taxonomy.createTaxonomyAttributeValue
import com.faire.products.taxonomy.createTaxonomyType
import com.faire.proto.data.Product
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.proto.product.BrandProductUpdate
import com.faire.settings.LocalizationDataSetting.ENABLE_LOOKAHEAD_LOCALIZATION
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.TaxonomyAttributeValueEvent
import com.faire.taxonomy.TaxonomyTypeEvent
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val TYPE_NAME = "Linen shirts"
private const val TYPE_GROUP_NAME = "Shirts"
private const val ATTRIBUTE_NAME = "Fabric"
private const val VALUE = "Linen"
private const val FRENCH_TYPE_NAME = "Chemises en lin"
private const val FRENCH_TYPE_GROUP_NAME = "Chemises"
private const val FRENCH_ATTRIBUTE_NAME = "Tissu"
private const val FRENCH_VALUE = "Lin"

@MiskTest(startService = false)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogsCRUDApiHelperTaxonomyLocalizationComponentTest {
    @MiskTestModule
    private val module = Modules.override(CatalogsBuildersComponentTestModule, TestCatalogsProductsModule)
        .with(TestLocalizationLookaheadDynamoModule, FakeProductChangeSourceContextModule)

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productTaxonomyAttributeValueFactory: DbCatalogProductTaxonomyAttributeValue.Factory

    @Inject
    private lateinit var dynamoLocalizableWireAdapterFactory: DynamoLocalizableWireAdapter.Factory

    @Inject
    private lateinit var localizationDataWriter: LocalizationDataWriter

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: Clock

    private lateinit var productUpdate: BrandProductUpdate

    @BeforeEach
    fun setUp() {
        val brand = brandBuilderProvider.get().build()
        val brandSession = sessionDataProvider.setBrandUser(brandToken = brand.token)
        settingsMutator.writeSingleValue(ENABLE_LOOKAHEAD_LOCALIZATION, true)

        val type = serviceEventFixture.createTaxonomyType(
            name = TYPE_NAME,
            groupName = TYPE_GROUP_NAME,
            nameLocalizableStringId = LocalizableStringIdentifier.generate(),
            groupNameLocalizableStringId = LocalizableStringIdentifier.generate(),
        )
        val attribute = serviceEventFixture.createTaxonomyAttribute(
            name = ATTRIBUTE_NAME,
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
            nameLocalizableStringId = LocalizableStringIdentifier.generate(),
        )
        val value = serviceEventFixture.createTaxonomyAttributeValue(
            value = VALUE,
            attributeToken = attribute.token,
            valueLocalizableStringId = LocalizableStringIdentifier.generate(),
        )
        seedFrench(
            rootEntityId = type.token.id,
            field = LocalizableField.TAXONOMY_TYPES__NAME,
            stringId = type.nameLocalizableStringId!!,
            sourceText = TYPE_NAME,
            frenchText = FRENCH_TYPE_NAME,
        )
        seedFrench(
            rootEntityId = type.token.id,
            field = LocalizableField.TAXONOMY_TYPES__GROUP_NAME,
            stringId = type.groupNameLocalizableStringId!!,
            sourceText = TYPE_GROUP_NAME,
            frenchText = FRENCH_TYPE_GROUP_NAME,
        )
        seedFrench(
            rootEntityId = attribute.token.id,
            field = LocalizableField.TAXONOMY_ATTRIBUTES__NAME,
            stringId = attribute.nameLocalizableStringId!!,
            sourceText = ATTRIBUTE_NAME,
            frenchText = FRENCH_ATTRIBUTE_NAME,
        )
        seedFrench(
            rootEntityId = attribute.token.id,
            field = LocalizableField.TAXONOMY_ATTRIBUTE_VALUES__VALUE,
            stringId = value.valueLocalizableStringId!!,
            sourceText = VALUE,
            frenchText = FRENCH_VALUE,
        )
        productUpdate = withoutStoredLocalizationKeyIndexes {
            val productToken = productBuilderProvider.get()
                .setLocaleKey(LocaleKey.ENGLISH)
                .build(brand)
                .token!!
                .toToken<PRODUCT>()
            tagProduct(productToken = productToken, type = type, value = value)
            englishProduct(productToken)
                .withoutLegacySaleStateFields()
                .copy(name = "Edited name")
                .toBrandProductUpdate()
        }
        sessionDataProvider.set(FrenchSessionData(brandSession))
    }

    @Test
    fun `the write response carries the dynamo taxonomy text when the taxonomy toggles are on`() {
        setTaxonomyToggles(enabled = true)

        val updatedProduct = updateInActionScope()

        assertThat(updatedProduct.name).isEqualTo("Edited name")
        assertTaxonomyText(
            product = updatedProduct,
            typeName = FRENCH_TYPE_NAME,
            typeGroupName = FRENCH_TYPE_GROUP_NAME,
            attributeName = FRENCH_ATTRIBUTE_NAME,
            value = FRENCH_VALUE,
        )
    }

    @Test
    fun `the write response keeps the entity taxonomy text when the taxonomy toggles are off`() {
        setTaxonomyToggles(enabled = false)

        val updatedProduct = updateInActionScope()

        assertThat(updatedProduct.name).isEqualTo("Edited name")
        assertTaxonomyText(
            product = updatedProduct,
            typeName = TYPE_NAME,
            typeGroupName = TYPE_GROUP_NAME,
            attributeName = ATTRIBUTE_NAME,
            value = VALUE,
        )
    }

    private fun <T> withoutStoredLocalizationKeyIndexes(block: () -> T): T {
        settingsMutator.writeSingleValue(DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016, true)
        val result = block()
        settingsMutator.writeSingleValue(DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016, false)
        return result
    }

    private fun updateInActionScope(): Product {
        return actionScopedRequestInformationProvider.enteringActionScope {
            catalogsCRUDApiHelper.updateProduct(product = productUpdate)
        }
    }

    private fun setTaxonomyToggles(enabled: Boolean) {
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_IN_CATALOGS_261130, enabled)
        settingsMutator.writeSingleValue(
            ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_CATALOGS_261130,
            enabled,
        )
    }

    private fun assertTaxonomyText(
        product: Product,
        typeName: String,
        typeGroupName: String,
        attributeName: String,
        value: String,
    ) {
        with(product.taxonomyType!!) {
            assertThat(name).isEqualTo(typeName)
            assertThat(groupName).isEqualTo(typeGroupName)
            assertThat(cleanName).isEqualTo(typeName)
        }
        with(product.attributeValues.single()) {
            assertThat(attribute?.name).isEqualTo(attributeName)
            assertThat(values.map { it.value_ }).containsExactly(value)
        }
    }

    private fun tagProduct(productToken: Token<PRODUCT>, type: TaxonomyTypeEvent, value: TaxonomyAttributeValueEvent) {
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            dbProduct.updateTaxonomyTypeAndNonReturnableReason(
                session = session,
                dbTaxonomyType = TaxonomyTypeQueries.getTypeByTokenOrNull(session, type.token),
                nonReturnableReason = dbProduct.nonReturnableReason,
                nonResellableReason = dbProduct.nonResellableReason,
            )
            productTaxonomyAttributeValueFactory.createConstrainedProductTaxonomyAttributeValue(
                session = session,
                dbTaxonomyAttributeValue = TaxonomyAttributeValueQueries.findByToken(session, value.token),
                dbProduct = dbProduct,
                source = ProductAttributeValueSource.BRAND_TAG,
            )
        }
    }

    private fun englishProduct(productToken: Token<PRODUCT>): Product {
        return transactor.callPrimaryReadOnly { session ->
            dynamoLocalizableWireAdapterFactory.create(LocaleKey.ENGLISH)
                .toWire(ProductQueries.findByToken(session, productToken))
        }
    }

    private fun seedFrench(
        rootEntityId: String,
        field: LocalizableField,
        stringId: LocalizableStringIdentifier,
        sourceText: String,
        frenchText: String,
    ) {
        localizationDataWriter.createOrUpdateTranslation(
            stringId = LocalizableStringId(rootEntityId = rootEntityId, field = field, stringId = stringId.value),
            sourceText = sourceText,
            sourceLocale = LocaleKey.ENGLISH,
            translation = Translation(
                text = frenchText,
                source = TranslationSource.FAKE,
                locale = LocaleKey.FRENCH,
                state = State.TRANSLATED,
                createdAt = clock.currentInstant(),
                updatedAt = clock.currentInstant(),
            ),
        )
    }
}

private class FrenchSessionData(session: SessionData) : SessionData by session {
    override val userLocaleKey: LocaleKey = LocaleKey.FRENCH
}
