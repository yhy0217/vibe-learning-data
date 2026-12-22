package com.faire.product

import com.faire.brand.BrandDbSeeder
import com.faire.brand.DbBrand
import com.faire.catalogs.products.ProductCustomizationEvent
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductCustomization
import com.faire.catalogs.products.updateProductCustomization
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.BackendTranslationClientComponentTestModule
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.TestBackendTranslationOwnerSourceCheckerModule
import com.faire.localization.Translation
import com.faire.localization.TranslationSource
import com.faire.persistence.AfterSaveEntityListener
import com.faire.persistence.Transactor
import com.faire.persistence.UpdateEntityListener
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomizationTypeEnum
import com.faire.settings.LocalizationSetting
import com.faire.settings.SettingsMutator
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.misk.buildMiskTestModule
import com.faire.translator.client.FakeTranslatorClientModule
import com.faire.translator.client.entity_listeners.LocalizedEntityCreatedListener
import com.faire.translator.client.entity_listeners.LocalizedEntityUpdatedListener
import com.faire.translator.client.entity_listeners.TranslationUpdatedListener
import com.faire.translator.client.human_translations.LocalizableEntityClassByTableNameProvider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
@MiskTest(startService = true)
internal class BackendProductCustomizationM2ReplicationTest {
    @MiskTestModule
    private val module = BackendComponentTestRule.Builder()
        .addModules(TestBackendProductEventConsumerModule)
        .withEntities(
            DbBrand::class,
            DbBackendProduct::class,
            DbBackendProductCustomization::class,
            DbBackendProductCustomization.DbLocalizedData::class,
            DbBackendProductCustomizationAllowedValue::class,
            DbBackendProductCustomizationAllowedValue.DbLocalizedData::class,
        )
        .addModules(BackendDbInfraTestModule)
        .addModules(
            BackendTranslationClientComponentTestModule,
            TestBackendTranslationOwnerSourceCheckerModule,
            FakeTranslatorClientModule,
            object : KAbstractModule() {
                override fun configure() {
                    install(BatchEventConsumerModule.create<BackendProductCustomizationEventConsumer>(batchSize = 100))

                    // Mirrors CommonBackendLocalizationModule's listener bindings (the ones backend actually
                    // runs in production) rather than TranslationClientModule's own shouldBindListeners flag,
                    // which backend always sets to false there. See CG-5152. The real
                    // BackendLocalizableEntityClassByTableNameProvider is internal to backend-localization's
                    // own Kotlin compilation module, so BumpEntityVersionJobHandler's dependency is satisfied
                    // here with an empty stand-in -- this test never exercises the bump-entity-version job.
                    bind<LocalizableEntityClassByTableNameProvider>().toInstance(
                        object : LocalizableEntityClassByTableNameProvider(entities = setOf()) {},
                    )
                    bindSet<AfterSaveEntityListener> {
                        to<LocalizedEntityCreatedListener>()
                    }
                    bindSet<UpdateEntityListener> {
                        to<LocalizedEntityUpdatedListener>()
                        to<TranslationUpdatedListener>()
                    }
                }
            },
        )
        .buildMiskTestModule(BackendProductCustomizationM2ReplicationTest::class)

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        brandToken = brandDbSeeder.seed()
        productToken = serviceEventFixture.createProduct(
            brandToken = brandToken,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            saleState = Product.State.FOR_SALE,
        ).token
    }

    /**
     * CG-5152: reproduces the LIST-customization replication failure with the real consumer path,
     * translator-client listeners included. `LocalizedEntityCreatedListener.afterSave` fires when
     * `DbBackendProductCustomizationAllowedValue.syncLocalizedData`'s `DbEntityCollectionPersistor`
     * saves the ENGLISH (source=USER) row: it creates "missing" GERMAN/FRENCH siblings itself, then
     * the persistor's own loop reaches its GERMAN/FRENCH entries from the event and tries to create
     * them again -- a duplicate on `product_customization_allowed_values_localized_data`'s
     * `(product_customization_allowed_value_id, locale_id)` unique key. TEXT/IMAGE customizations
     * never hit this because they have no allowed-value children to race against.
     */
    @Test
    fun `LIST allowed-value translation replication does not fail with a duplicate locale row`() {
        settingsMutator.writeSingleValue(LocalizationSetting.TRANSLATE_LOCALIZED_ENTITIES, true)

        val allowedValueToken = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()
        lateinit var productCustomizationToken: Token<PRODUCT_CUSTOMIZATION>

        assertThatCode {
            productCustomizationToken = serviceEventFixture.createProductCustomization(
                productToken = productToken,
                brandToken = brandToken,
                type = ProductCustomizationTypeEnum.CustomizationType.LIST,
                required = true,
                minOrderQuantity = InventoryQuantity.Quantity(1),
                instructions = INSTRUCTIONS,
                retailerInputMaxChars = 50,
                active = true,
                additionalChargeAmount = listOf(),
                localizedData = listOf(),
                allowedValues = listOf(
                    ProductCustomizationEvent.AllowedValue(
                        token = allowedValueToken,
                        value = ALLOWED_VALUE,
                        orderIndex = 0,
                        active = true,
                        localizedData = listOf(
                            ProductCustomizationEvent.AllowedValueLocalizedData(
                                localeKey = LocaleKey.ENGLISH,
                                valueTranslation = Translation(
                                    text = ALLOWED_VALUE,
                                    state = Translation.State.TRANSLATED,
                                    source = TranslationSource.USER,
                                ),
                            ),
                            ProductCustomizationEvent.AllowedValueLocalizedData(
                                localeKey = LocaleKey.GERMAN,
                                valueTranslation = Translation(
                                    text = "de-$ALLOWED_VALUE",
                                    state = Translation.State.TRANSLATED,
                                    source = TranslationSource.GPT5_MINI,
                                ),
                            ),
                            ProductCustomizationEvent.AllowedValueLocalizedData(
                                localeKey = LocaleKey.FRENCH,
                                valueTranslation = Translation(
                                    text = "fr-$ALLOWED_VALUE",
                                    state = Translation.State.TRANSLATED,
                                    source = TranslationSource.GPT5_MINI,
                                ),
                            ),
                        ),
                    ),
                ),
            ).token
        }.doesNotThrowAnyException()

        transactor.callReplicaReadOnly { session ->
            val dbProductCustomization = ProductCustomizationQueries.findByToken(session, productCustomizationToken)
            assertThat(dbProductCustomization.type).isEqualTo(ProductCustomizationTypeEnum.CustomizationType.LIST)

            val dbAllowedValue = dbProductCustomization.allowedValues.single()
            assertThat(dbAllowedValue.token).isEqualTo(allowedValueToken)

            assertThat(dbAllowedValue.localizedData.map { it.localeKey }).containsExactlyInAnyOrder(
                LocaleKey.ENGLISH,
                LocaleKey.GERMAN,
                LocaleKey.FRENCH,
            )
            val frenchLocalizedData = dbAllowedValue.localizedData.single { it.localeKey == LocaleKey.FRENCH }
            assertThat(frenchLocalizedData.valueTranslation.toTranslation()).isEqualTo(
                Translation(text = "fr-$ALLOWED_VALUE", state = Translation.State.TRANSLATED, source = TranslationSource.GPT5_MINI),
            )
        }
    }

    @Test
    fun `syncs improved customization fields and allowed values`() {
        val allowedValueToken = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()
        val fieldNameLocalizableStringId = LocalizableStringIdentifier.generate()
        val valueLocalizableStringId = LocalizableStringIdentifier.generate()
        val productCustomizationToken = serviceEventFixture.createProductCustomization(
            productToken = productToken,
            brandToken = brandToken,
            type = ProductCustomizationTypeEnum.CustomizationType.LIST,
            required = true,
            minOrderQuantity = InventoryQuantity.Quantity(1),
            instructions = INSTRUCTIONS,
            retailerInputMaxChars = 50,
            active = true,
            additionalChargeAmount = listOf(),
            localizedData = listOf(
                ProductCustomizationEvent.LocalizedData(
                    localeKey = LocaleKey.ENGLISH,
                    instructionsTranslation = Translation(INSTRUCTIONS, Translation.State.PENDING),
                    fieldNameTranslation = Translation(FIELD_NAME, Translation.State.PENDING),
                ),
            ),
            fieldName = FIELD_NAME,
            fieldNameLocalizableStringId = fieldNameLocalizableStringId,
            acceptedFileTypes = listOf("png", "jpg"),
            allowedValues = listOf(
                ProductCustomizationEvent.AllowedValue(
                    token = allowedValueToken,
                    value = ALLOWED_VALUE,
                    orderIndex = 0,
                    active = true,
                    valueLocalizableStringId = valueLocalizableStringId,
                    localizedData = listOf(
                        ProductCustomizationEvent.AllowedValueLocalizedData(
                            localeKey = LocaleKey.ENGLISH,
                            valueTranslation = Translation(ALLOWED_VALUE, Translation.State.PENDING),
                        ),
                    ),
                ),
            ),
        ).token

        transactor.callReplicaReadOnly { session ->
            val dbProductCustomization = ProductCustomizationQueries.findByToken(session, productCustomizationToken)
            with(dbProductCustomization) {
                assertThat(fieldName).isEqualTo(FIELD_NAME)
                assertThat(this.fieldNameLocalizableStringId).isEqualTo(fieldNameLocalizableStringId)
                assertThat(acceptedFileTypes).isEqualTo("png,jpg")
                assertThat(DbBackendProductCustomization.decodeAcceptedFileTypes(acceptedFileTypes))
                    .containsExactly("png", "jpg")
            }
            val dbAllowedValue = dbProductCustomization.allowedValues.single()
            with(dbAllowedValue) {
                assertThat(token).isEqualTo(allowedValueToken)
                assertThat(value).isEqualTo(ALLOWED_VALUE)
                assertThat(orderIndex).isEqualTo(0)
                assertThat(active).isTrue()
                assertThat(this.valueLocalizableStringId).isEqualTo(valueLocalizableStringId)
            }
            val englishLocalizedData = dbProductCustomization.localizedData.single { it.localeKey == LocaleKey.ENGLISH }
            assertThat(englishLocalizedData.fieldNameTranslation?.toTranslation()).isEqualTo(
                Translation(FIELD_NAME, Translation.State.PENDING),
            )
            val englishAllowedValueLocalizedData = dbAllowedValue.localizedData.single { it.localeKey == LocaleKey.ENGLISH }
            assertThat(englishAllowedValueLocalizedData.valueTranslation.toTranslation())
                .isEqualTo(Translation(ALLOWED_VALUE, Translation.State.PENDING))
        }
    }

    @Test
    fun `updating event with replaced allowed values syncs changes and removes deleted values`() {
        val smallToken = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()
        val largeToken = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()
        val productCustomizationToken = serviceEventFixture.createProductCustomization(
            productToken = productToken,
            brandToken = brandToken,
            type = ProductCustomizationTypeEnum.CustomizationType.LIST,
            required = true,
            minOrderQuantity = InventoryQuantity.Quantity(1),
            instructions = "pick one",
            retailerInputMaxChars = 50,
            active = true,
            additionalChargeAmount = listOf(),
            localizedData = listOf(),
            allowedValues = listOf(
                ProductCustomizationEvent.AllowedValue(
                    token = smallToken,
                    value = "Small",
                    orderIndex = 0,
                    active = true,
                ),
                ProductCustomizationEvent.AllowedValue(
                    token = largeToken,
                    value = "Large",
                    orderIndex = 1,
                    active = true,
                ),
            ),
        ).token

        serviceEventFixture.updateProductCustomization(productCustomizationToken) { event ->
            event.copy(
                allowedValues = listOf(
                    ProductCustomizationEvent.AllowedValue(
                        token = smallToken,
                        value = "Smol",
                        orderIndex = 0,
                        active = true,
                    ),
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbProductCustomization = ProductCustomizationQueries.findByToken(session, productCustomizationToken)
            val dbAllowedValue = dbProductCustomization.allowedValues.single()
            assertThat(dbAllowedValue.token).isEqualTo(smallToken)
            assertThat(dbAllowedValue.value).isEqualTo("Smol")
            assertThat(dbProductCustomization.allAllowedValues.map { it.token })
                .containsExactly(smallToken)
        }
    }

    @Test
    fun `omitted acceptedFileTypes skips replica sync`() {
        val productCustomizationToken = serviceEventFixture.createProductCustomization(
            productToken = productToken,
            brandToken = brandToken,
            type = ProductCustomizationTypeEnum.CustomizationType.IMAGE,
            required = true,
            minOrderQuantity = InventoryQuantity.Quantity(1),
            instructions = INSTRUCTIONS,
            retailerInputMaxChars = 50,
            active = true,
            additionalChargeAmount = listOf(),
            localizedData = listOf(),
            acceptedFileTypes = listOf("png", "jpg"),
        ).token

        serviceEventFixture.updateProductCustomization(productCustomizationToken) { event ->
            event.copy(instructions = "updated instructions", acceptedFileTypes = null)
        }

        transactor.callReplicaReadOnly { session ->
            val dbProductCustomization = ProductCustomizationQueries.findByToken(session, productCustomizationToken)
            assertThat(dbProductCustomization.instructions).isEqualTo("updated instructions")
            assertThat(dbProductCustomization.acceptedFileTypes).isEqualTo("png,jpg")
        }
    }

    @Test
    fun `empty acceptedFileTypes clears replica`() {
        val productCustomizationToken = serviceEventFixture.createProductCustomization(
            productToken = productToken,
            brandToken = brandToken,
            type = ProductCustomizationTypeEnum.CustomizationType.IMAGE,
            required = true,
            minOrderQuantity = InventoryQuantity.Quantity(1),
            instructions = INSTRUCTIONS,
            retailerInputMaxChars = 50,
            active = true,
            additionalChargeAmount = listOf(),
            localizedData = listOf(),
            acceptedFileTypes = listOf("png", "jpg"),
        ).token

        serviceEventFixture.updateProductCustomization(productCustomizationToken) { event ->
            event.copy(acceptedFileTypes = listOf())
        }

        transactor.callReplicaReadOnly { session ->
            val dbProductCustomization = ProductCustomizationQueries.findByToken(session, productCustomizationToken)
            assertThat(dbProductCustomization.acceptedFileTypes).isNull()
            assertThat(DbBackendProductCustomization.decodeAcceptedFileTypes(dbProductCustomization.acceptedFileTypes))
                .isEmpty()
        }
    }

    @Test
    fun `updating localized data without fieldNameTranslation preserves existing field name translation`() {
        val productCustomizationToken = serviceEventFixture.createProductCustomization(
            productToken = productToken,
            brandToken = brandToken,
            type = ProductCustomizationTypeEnum.CustomizationType.LIST,
            required = true,
            minOrderQuantity = InventoryQuantity.Quantity(1),
            instructions = INSTRUCTIONS,
            retailerInputMaxChars = 50,
            active = true,
            additionalChargeAmount = listOf(),
            localizedData = listOf(
                ProductCustomizationEvent.LocalizedData(
                    localeKey = LocaleKey.ENGLISH,
                    instructionsTranslation = Translation(INSTRUCTIONS, Translation.State.PENDING),
                    fieldNameTranslation = Translation(FIELD_NAME, Translation.State.PENDING),
                ),
            ),
            fieldName = FIELD_NAME,
        ).token

        serviceEventFixture.updateProductCustomization(productCustomizationToken) { event ->
            event.copy(
                localizedData = listOf(
                    ProductCustomizationEvent.LocalizedData(
                        localeKey = LocaleKey.ENGLISH,
                        instructionsTranslation = Translation("updated instructions", Translation.State.PENDING),
                    ),
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbProductCustomization = ProductCustomizationQueries.findByToken(session, productCustomizationToken)
            val englishLocalizedData = dbProductCustomization.localizedData.single { it.localeKey == LocaleKey.ENGLISH }
            assertThat(englishLocalizedData.instructionsTranslation.toTranslation())
                .isEqualTo(Translation("updated instructions", Translation.State.PENDING))
            assertThat(englishLocalizedData.fieldNameTranslation?.toTranslation())
                .isEqualTo(Translation(FIELD_NAME, Translation.State.PENDING))
        }
    }

    @Test
    fun `updating event without allowedValues preserves existing allowed values`() {
        val allowedValueToken = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()
        val productCustomizationToken = serviceEventFixture.createProductCustomization(
            productToken = productToken,
            brandToken = brandToken,
            type = ProductCustomizationTypeEnum.CustomizationType.LIST,
            required = true,
            minOrderQuantity = InventoryQuantity.Quantity(1),
            instructions = "pick one",
            retailerInputMaxChars = 50,
            active = true,
            additionalChargeAmount = listOf(),
            localizedData = listOf(),
            allowedValues = listOf(
                ProductCustomizationEvent.AllowedValue(
                    token = allowedValueToken,
                    value = "Small",
                    orderIndex = 0,
                    active = true,
                ),
            ),
        ).token

        serviceEventFixture.updateProductCustomization(productCustomizationToken) { event ->
            event.copy(instructions = "updated instructions", allowedValues = null)
        }

        transactor.callReplicaReadOnly { session ->
            val dbProductCustomization = ProductCustomizationQueries.findByToken(session, productCustomizationToken)
            assertThat(dbProductCustomization.instructions).isEqualTo("updated instructions")
            val dbAllowedValue = dbProductCustomization.allowedValues.single()
            assertThat(dbAllowedValue.token).isEqualTo(allowedValueToken)
            assertThat(dbAllowedValue.value).isEqualTo("Small")
        }
    }

    @Test
    fun `product customizations load in the order catalogs assigned`() {
        val fieldNamesByOrderIndex = mapOf(2 to "Size", 0 to "Name", 1 to "Font")
        for ((orderIndex, fieldName) in fieldNamesByOrderIndex) {
            serviceEventFixture.createProductCustomization(
                productToken = productToken,
                brandToken = brandToken,
                type = ProductCustomizationTypeEnum.CustomizationType.TEXT,
                required = false,
                minOrderQuantity = InventoryQuantity.Quantity(1),
                instructions = INSTRUCTIONS,
                retailerInputMaxChars = 50,
                active = true,
                additionalChargeAmount = listOf(),
                localizedData = listOf(),
                fieldName = fieldName,
                orderIndex = orderIndex,
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            assertThat(dbProduct.getCustomizationsIncludingInactive().map { it.fieldName })
                .containsExactly("Name", "Font", "Size")
        }
    }
}

private const val INSTRUCTIONS = "pick one"
private const val FIELD_NAME = "Size"
private const val ALLOWED_VALUE = "Small"
