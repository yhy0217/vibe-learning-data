package com.faire.catalogs.persistence

import com.faire.catalogs.CatalogsAppConfig
import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.catalogs.CatalogsProductsPersistenceModule
import com.faire.catalogs.CatalogsSchemaValidatorModule
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomizationAllowedValue
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMap
import com.faire.catalogs.persistence.queries.ProductCustomizationQueries
import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.catalogs.products.customization.service.ProductCustomizationService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.core.cache.NoOpWireCacheUpdater
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCacheLocaleSpecificUpdater
import com.faire.core.event.ReplicatedEntityWriteEnforcer
import com.faire.core.localization.LocalizableStringReadModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.core.time.TestClockModule
import com.faire.images.ImageUpdater
import com.faire.localization.LocaleKey
import com.faire.localization.TranslationSource
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.CustomizationFieldsSettings
import com.faire.proto.data.Brand
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAllowedValue
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.settings.SettingsBinderModule
import jakarta.inject.Inject
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING

private fun productCustomizationServiceTestModule(): KAbstractModule {
    return object : KAbstractModule() {
        override fun configure() {
            val config = MiskConfig.load<CatalogsAppConfig>(CATALOGS_APP_NAME, TESTING)
            install(ConfigModule.create(CATALOGS_APP_NAME, config))
            install(
                BaseFaireMiskTestModule(
                    serviceName = CATALOGS_APP_NAME,
                    webConfig = config.web,
                    installSettings = true,
                    installNoopStringTranslator = true,
                ),
            )
            install(SettingsBinderModule.buildCollections(CustomizationFieldsSettings))
            install(TestCockroachDbModule(CATALOGS_APP_NAME))
            install(CatalogsSchemaValidatorModule)
            install(LocalizableStringReadModule)
            install(CatalogsProductsPersistenceModule)
            install(TestClockModule())

            bind<WireAdapter>().to<UncachedWireAdapter>()
            bind<WireCacheLocaleSpecificUpdater>().to<NoOpWireCacheUpdater>()
            bind<ImageUpdater>().toInstance(NoopImageUpdater)
        }
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCT_EDITOR)
internal class ProductCustomizationServiceTest {
    @MiskTestModule
    private val module = productCustomizationServiceTestModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var replicatedEntityWriteEnforcer: ReplicatedEntityWriteEnforcer

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var productCustomizationService: ProductCustomizationService

    @Inject
    private lateinit var dbProductCustomizationFactory: DbCatalogProductCustomization.Factory

    @Inject
    private lateinit var dbProductCustomizationAllowedValueFactory: DbCatalogProductCustomizationAllowedValue.Factory

    @Test
    fun `create persists LIST allowed values and IMAGE accepted file types`() {
        val brandToken = Token.generate<BRAND>()

        val tokens = replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("CG-3772") {
            transactor.callPrimary { session ->
                val dbProduct = seedProduct(session, brandToken)
                val listCustomization = dbProductCustomizationFactory.create(
                    session = session,
                    dbProduct = dbProduct,
                    productCustomization = ProductCustomization(
                        type = CustomizationType.LIST,
                        allowedValues = listOf(
                            ProductCustomizationAllowedValue(value_ = "Small"),
                        ),
                    ),
                    localeKey = LocaleKey.ENGLISH,
                )
                val imageCustomization = dbProductCustomizationFactory.create(
                    session = session,
                    dbProduct = dbProduct,
                    productCustomization = ProductCustomization(
                        type = CustomizationType.IMAGE,
                        acceptedFileTypes = listOf("png"),
                    ),
                    localeKey = LocaleKey.ENGLISH,
                )
                listCustomization.token to imageCustomization.token
            }
        }

        transactor.callPrimaryReadOnly { session ->
            val loadedList = ProductCustomizationQueries.findByToken(session, tokens.first)
            assertThat(loadedList.allowedValues.map { it.value }).containsExactly("Small")

            val loadedImage = ProductCustomizationQueries.findByToken(session, tokens.second)
            assertThat(loadedImage.acceptedFileTypes).isEqualTo("png")
        }
    }

    @Test
    fun `update preserves allowed value token when value is edited in place`() {
        val brandToken = Token.generate<BRAND>()

        val savedTokens = replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("CG-3772") {
            transactor.callPrimary { session ->
                val dbProduct = seedProduct(session, brandToken)
                val dbProductCustomization = DbCatalogProductCustomization(
                    dbProduct = dbProduct,
                    orderIndex = 0,
                    instructions = "",
                    fieldName = null,
                )
                dbProductCustomization.type = CustomizationType.LIST
                session.save(dbProductCustomization)

                val smallAllowedValue = dbProductCustomizationAllowedValueFactory.create(
                    session = session,
                    dbProductCustomization = dbProductCustomization,
                    value = "Small",
                    orderIndex = 0,
                    localeKey = LocaleKey.ENGLISH,
                )
                val largeAllowedValue = dbProductCustomizationAllowedValueFactory.create(
                    session = session,
                    dbProductCustomization = dbProductCustomization,
                    value = "Large",
                    orderIndex = 1,
                    localeKey = LocaleKey.ENGLISH,
                )
                dbProductCustomization.allAllowedValues.addAll(listOf(smallAllowedValue, largeAllowedValue))

                productCustomizationService.update(
                    session = session,
                    dbProductCustomization = dbProductCustomization,
                    productCustomization = ProductCustomization(
                        allowedValues = listOf(
                            ProductCustomizationAllowedValue(
                                token = smallAllowedValue.token.id,
                                value_ = "Smol",
                            ),
                            ProductCustomizationAllowedValue(
                                token = largeAllowedValue.token.id,
                                value_ = "Large",
                            ),
                        ),
                    ),
                    localeKey = LocaleKey.ENGLISH,
                    replaceAllowedValues = true,
                )

                Triple(dbProductCustomization.token, smallAllowedValue.token, largeAllowedValue.token)
            }
        }

        transactor.callPrimaryReadOnly { session ->
            val loaded = ProductCustomizationQueries.findByToken(session, savedTokens.first)

            val renamedValue = loaded.allowedValues.single { it.token == savedTokens.second }
            with(renamedValue) {
                assertThat(token).isEqualTo(savedTokens.second)
                assertThat(value).isEqualTo("Smol")
            }

            val unchangedValue = loaded.allowedValues.single { it.token == savedTokens.third }
            with(unchangedValue) {
                assertThat(token).isEqualTo(savedTokens.third)
                assertThat(value).isEqualTo("Large")
            }
        }
    }

    @Test
    fun `value fallback skips rows already in processedTokens during same upsert`() {
        val brandToken = Token.generate<BRAND>()

        val savedTokens = replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("CG-3772") {
            transactor.callPrimary { session ->
                val dbProduct = seedProduct(session, brandToken)
                val dbProductCustomization = DbCatalogProductCustomization(
                    dbProduct = dbProduct,
                    orderIndex = 0,
                    instructions = "",
                    fieldName = null,
                )
                dbProductCustomization.type = CustomizationType.LIST
                session.save(dbProductCustomization)

                val smallAllowedValue = dbProductCustomizationAllowedValueFactory.create(
                    session = session,
                    dbProductCustomization = dbProductCustomization,
                    value = "Small",
                    orderIndex = 0,
                    localeKey = LocaleKey.ENGLISH,
                )
                val largeAllowedValue = dbProductCustomizationAllowedValueFactory.create(
                    session = session,
                    dbProductCustomization = dbProductCustomization,
                    value = "Large",
                    orderIndex = 1,
                    localeKey = LocaleKey.ENGLISH,
                )
                dbProductCustomization.allAllowedValues.addAll(listOf(smallAllowedValue, largeAllowedValue))

                productCustomizationService.update(
                    session = session,
                    dbProductCustomization = dbProductCustomization,
                    productCustomization = ProductCustomization(
                        allowedValues = listOf(
                            ProductCustomizationAllowedValue(
                                token = smallAllowedValue.token.id,
                                value_ = "Large",
                            ),
                            ProductCustomizationAllowedValue(
                                token = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>().id,
                                value_ = "Large",
                            ),
                        ),
                    ),
                    localeKey = LocaleKey.ENGLISH,
                    replaceAllowedValues = true,
                )

                Triple(dbProductCustomization.token, smallAllowedValue.token, largeAllowedValue.token)
            }
        }

        transactor.callPrimaryReadOnly { session ->
            val loaded = ProductCustomizationQueries.findByToken(session, savedTokens.first)

            val renamedValue = loaded.allowedValues.single { it.token == savedTokens.second }
            with(renamedValue) {
                assertThat(token).isEqualTo(savedTokens.second)
                assertThat(value).isEqualTo("Large")
                assertThat(active).isTrue()
            }

            val unchangedValue = loaded.allowedValues.single { it.token == savedTokens.third }
            with(unchangedValue) {
                assertThat(token).isEqualTo(savedTokens.third)
                assertThat(value).isEqualTo("Large")
                assertThat(active).isTrue()
            }
        }
    }

    @Test
    fun `replace with token only updates order index and keeps value`() {
        val brandToken = Token.generate<BRAND>()

        val savedTokens = replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("CG-3772") {
            transactor.callPrimary { session ->
                val dbProduct = seedProduct(session, brandToken)
                val dbProductCustomization = DbCatalogProductCustomization(
                    dbProduct = dbProduct,
                    orderIndex = 0,
                    instructions = "",
                    fieldName = null,
                )
                dbProductCustomization.type = CustomizationType.LIST
                session.save(dbProductCustomization)

                val smallAllowedValue = dbProductCustomizationAllowedValueFactory.create(
                    session = session,
                    dbProductCustomization = dbProductCustomization,
                    value = "Small",
                    orderIndex = 0,
                    localeKey = LocaleKey.ENGLISH,
                )
                val largeAllowedValue = dbProductCustomizationAllowedValueFactory.create(
                    session = session,
                    dbProductCustomization = dbProductCustomization,
                    value = "Large",
                    orderIndex = 1,
                    localeKey = LocaleKey.ENGLISH,
                )
                dbProductCustomization.allAllowedValues.addAll(listOf(smallAllowedValue, largeAllowedValue))

                productCustomizationService.update(
                    session = session,
                    dbProductCustomization = dbProductCustomization,
                    productCustomization = ProductCustomization(
                        allowedValues = listOf(
                            ProductCustomizationAllowedValue(
                                token = largeAllowedValue.token.id,
                            ),
                            ProductCustomizationAllowedValue(
                                token = smallAllowedValue.token.id,
                            ),
                        ),
                    ),
                    localeKey = LocaleKey.ENGLISH,
                    replaceAllowedValues = true,
                )

                Triple(dbProductCustomization.token, smallAllowedValue.token, largeAllowedValue.token)
            }
        }

        transactor.callPrimaryReadOnly { session ->
            val loaded = ProductCustomizationQueries.findByToken(session, savedTokens.first)

            val smallValue = loaded.allowedValues.single { it.token == savedTokens.second }
            with(smallValue) {
                assertThat(token).isEqualTo(savedTokens.second)
                assertThat(value).isEqualTo("Small")
                assertThat(orderIndex).isEqualTo(1)
                assertThat(active).isTrue()
            }

            val largeValue = loaded.allowedValues.single { it.token == savedTokens.third }
            with(largeValue) {
                assertThat(token).isEqualTo(savedTokens.third)
                assertThat(value).isEqualTo("Large")
                assertThat(orderIndex).isEqualTo(0)
                assertThat(active).isTrue()
            }
        }
    }

    @Test
    fun `inactive image with blank accepted file types does not persist encoding`() {
        val brandToken = Token.generate<BRAND>()

        val customizationToken = replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("CG-3772") {
            transactor.callPrimary { session ->
                val dbProduct = seedProduct(session, brandToken)
                val dbProductCustomization = DbCatalogProductCustomization(
                    dbProduct = dbProduct,
                    orderIndex = 0,
                    instructions = "",
                    fieldName = null,
                )
                dbProductCustomization.type = CustomizationType.IMAGE
                dbProductCustomization.active = false
                session.save(dbProductCustomization)

                productCustomizationService.update(
                    session = session,
                    dbProductCustomization = dbProductCustomization,
                    productCustomization = ProductCustomization(
                        active = false,
                        type = CustomizationType.IMAGE,
                        acceptedFileTypes = listOf(""),
                    ),
                    localeKey = LocaleKey.ENGLISH,
                    updateAcceptedFileTypes = true,
                )

                dbProductCustomization.token
            }
        }

        transactor.callPrimaryReadOnly { session ->
            val loaded = ProductCustomizationQueries.findByToken(session, customizationToken)

            assertThat(loaded.acceptedFileTypes).isNull()
        }
    }

    @Test
    fun `partial update preserves accepted file types when type and acceptedFileTypes are omitted`() {
        val brandToken = Token.generate<BRAND>()

        val customizationToken = replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("CG-3772") {
            transactor.callPrimary { session ->
                val dbProduct = seedProduct(session, brandToken)
                val dbProductCustomization = DbCatalogProductCustomization(
                    dbProduct = dbProduct,
                    orderIndex = 0,
                    instructions = "",
                    fieldName = null,
                )
                dbProductCustomization.type = CustomizationType.IMAGE
                dbProductCustomization.acceptedFileTypes = DbCatalogProductCustomization.encodeAcceptedFileTypes(
                    listOf("png", "jpg"),
                )
                session.save(dbProductCustomization)

                productCustomizationService.update(
                    session = session,
                    dbProductCustomization = dbProductCustomization,
                    productCustomization = ProductCustomization(
                        instructions = "Updated instructions",
                    ),
                    localeKey = LocaleKey.ENGLISH,
                    replaceAllowedValues = true,
                    updateAcceptedFileTypes = true,
                )

                dbProductCustomization.token
            }
        }

        transactor.callPrimaryReadOnly { session ->
            val loaded = ProductCustomizationQueries.findByToken(session, customizationToken)

            assertThat(DbCatalogProductCustomization.decodeAcceptedFileTypes(loaded.acceptedFileTypes))
                .containsExactly("png", "jpg")
        }
    }

    @Test
    fun `partial update preserves accepted file types when type is IMAGE and acceptedFileTypes omitted`() {
        val brandToken = Token.generate<BRAND>()

        val customizationToken = replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("CG-3772") {
            transactor.callPrimary { session ->
                val dbProduct = seedProduct(session, brandToken)
                val dbProductCustomization = DbCatalogProductCustomization(
                    dbProduct = dbProduct,
                    orderIndex = 0,
                    instructions = "",
                    fieldName = null,
                )
                dbProductCustomization.type = CustomizationType.IMAGE
                dbProductCustomization.acceptedFileTypes = DbCatalogProductCustomization.encodeAcceptedFileTypes(
                    listOf("png", "jpg"),
                )
                session.save(dbProductCustomization)

                productCustomizationService.update(
                    session = session,
                    dbProductCustomization = dbProductCustomization,
                    productCustomization = ProductCustomization(
                        type = CustomizationType.IMAGE,
                    ),
                    localeKey = LocaleKey.ENGLISH,
                    updateAcceptedFileTypes = true,
                )

                dbProductCustomization.token
            }
        }

        transactor.callPrimaryReadOnly { session ->
            val loaded = ProductCustomizationQueries.findByToken(session, customizationToken)

            assertThat(DbCatalogProductCustomization.decodeAcceptedFileTypes(loaded.acceptedFileTypes))
                .containsExactly("png", "jpg")
        }
    }

    @Test
    fun `partial update preserves accepted file types when fieldName is renamed`() {
        val brandToken = Token.generate<BRAND>()

        val customizationToken = replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("CG-3772") {
            transactor.callPrimary { session ->
                val dbProduct = seedProduct(session, brandToken)
                val dbProductCustomization = DbCatalogProductCustomization(
                    dbProduct = dbProduct,
                    orderIndex = 0,
                    instructions = "",
                    fieldName = null,
                )
                dbProductCustomization.type = CustomizationType.IMAGE
                dbProductCustomization.acceptedFileTypes = DbCatalogProductCustomization.encodeAcceptedFileTypes(
                    listOf("png", "jpg"),
                )
                session.save(dbProductCustomization)

                productCustomizationService.update(
                    session = session,
                    dbProductCustomization = dbProductCustomization,
                    productCustomization = ProductCustomization(
                        fieldName = "Updated logo",
                    ),
                    localeKey = LocaleKey.ENGLISH,
                    replaceAllowedValues = true,
                    updateAcceptedFileTypes = true,
                )

                dbProductCustomization.token
            }
        }

        transactor.callPrimaryReadOnly { session ->
            val loaded = ProductCustomizationQueries.findByToken(session, customizationToken)

            with(loaded) {
                assertThat(fieldName).isEqualTo("Updated logo")
                assertThat(DbCatalogProductCustomization.decodeAcceptedFileTypes(acceptedFileTypes))
                    .containsExactly("png", "jpg")
            }
        }
    }

    @Test
    fun `partial update preserves allowed values when fieldName is renamed`() {
        val brandToken = Token.generate<BRAND>()

        val savedTokens = replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("CG-3772") {
            transactor.callPrimary { session ->
                val dbProduct = seedProduct(session, brandToken)
                val dbProductCustomization = DbCatalogProductCustomization(
                    dbProduct = dbProduct,
                    orderIndex = 0,
                    instructions = "",
                    fieldName = null,
                )
                dbProductCustomization.type = CustomizationType.LIST
                session.save(dbProductCustomization)

                val smallAllowedValue = dbProductCustomizationAllowedValueFactory.create(
                    session = session,
                    dbProductCustomization = dbProductCustomization,
                    value = "Small",
                    orderIndex = 0,
                    localeKey = LocaleKey.ENGLISH,
                )
                val largeAllowedValue = dbProductCustomizationAllowedValueFactory.create(
                    session = session,
                    dbProductCustomization = dbProductCustomization,
                    value = "Large",
                    orderIndex = 1,
                    localeKey = LocaleKey.ENGLISH,
                )
                dbProductCustomization.allAllowedValues.addAll(listOf(smallAllowedValue, largeAllowedValue))

                productCustomizationService.update(
                    session = session,
                    dbProductCustomization = dbProductCustomization,
                    productCustomization = ProductCustomization(
                        fieldName = "Updated size",
                    ),
                    localeKey = LocaleKey.ENGLISH,
                    replaceAllowedValues = true,
                    updateAcceptedFileTypes = true,
                )

                Triple(dbProductCustomization.token, smallAllowedValue.token, largeAllowedValue.token)
            }
        }

        transactor.callPrimaryReadOnly { session ->
            val loaded = ProductCustomizationQueries.findByToken(session, savedTokens.first)

            assertThat(loaded.fieldName).isEqualTo("Updated size")

            val smallValue = loaded.allowedValues.single { it.token == savedTokens.second }
            with(smallValue) {
                assertThat(token).isEqualTo(savedTokens.second)
                assertThat(value).isEqualTo("Small")
                assertThat(orderIndex).isEqualTo(0)
                assertThat(active).isTrue()
            }

            val largeValue = loaded.allowedValues.single { it.token == savedTokens.third }
            with(largeValue) {
                assertThat(token).isEqualTo(savedTokens.third)
                assertThat(value).isEqualTo("Large")
                assertThat(orderIndex).isEqualTo(1)
                assertThat(active).isTrue()
            }
        }
    }

    @Test
    fun `value-based allowed value match avoids incorrect deactivation when token is wrong`() {
        val brandToken = Token.generate<BRAND>()

        val savedTokens = replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("CG-3772") {
            transactor.callPrimary { session ->
                val dbProduct = seedProduct(session, brandToken)
                val dbProductCustomization = DbCatalogProductCustomization(
                    dbProduct = dbProduct,
                    orderIndex = 0,
                    instructions = "",
                    fieldName = null,
                )
                dbProductCustomization.type = CustomizationType.LIST
                session.save(dbProductCustomization)

                val smallAllowedValue = dbProductCustomizationAllowedValueFactory.create(
                    session = session,
                    dbProductCustomization = dbProductCustomization,
                    value = "Small",
                    orderIndex = 0,
                    localeKey = LocaleKey.ENGLISH,
                )
                val largeAllowedValue = dbProductCustomizationAllowedValueFactory.create(
                    session = session,
                    dbProductCustomization = dbProductCustomization,
                    value = "Large",
                    orderIndex = 1,
                    localeKey = LocaleKey.ENGLISH,
                )
                dbProductCustomization.allAllowedValues.addAll(listOf(smallAllowedValue, largeAllowedValue))

                productCustomizationService.update(
                    session = session,
                    dbProductCustomization = dbProductCustomization,
                    productCustomization = ProductCustomization(
                        allowedValues = listOf(
                            ProductCustomizationAllowedValue(
                                token = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>().id,
                                value_ = "Small",
                            ),
                        ),
                    ),
                    localeKey = LocaleKey.ENGLISH,
                    replaceAllowedValues = true,
                )

                Triple(dbProductCustomization.token, smallAllowedValue.token, largeAllowedValue.token)
            }
        }

        transactor.callPrimaryReadOnly { session ->
            val loaded = ProductCustomizationQueries.findByToken(session, savedTokens.first)

            val matchedValue = loaded.allowedValues.single { it.token == savedTokens.second }
            with(matchedValue) {
                assertThat(token).isEqualTo(savedTokens.second)
                assertThat(value).isEqualTo("Small")
                assertThat(active).isTrue()
            }

            val deactivatedValue = loaded.allAllowedValues.single { it.token == savedTokens.third }
            with(deactivatedValue) {
                assertThat(token).isEqualTo(savedTokens.third)
                assertThat(value).isEqualTo("Large")
                assertThat(active).isFalse()
            }
        }
    }

    @Test
    fun `create LIST does not write field name into instructions`() {
        val brandToken = Token.generate<BRAND>()

        val customizationToken = replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("CG-5338") {
            transactor.callPrimary { session ->
                val dbProduct = seedProduct(session, brandToken)
                dbProductCustomizationFactory.create(
                    session = session,
                    dbProduct = dbProduct,
                    productCustomization = ProductCustomization(
                        type = CustomizationType.LIST,
                        fieldName = "Color",
                        allowedValues = listOf(ProductCustomizationAllowedValue(value_ = "Red")),
                    ),
                    localeKey = LocaleKey.ENGLISH,
                ).token
            }
        }

        transactor.callPrimaryReadOnly { session ->
            val loaded = ProductCustomizationQueries.findByToken(session, customizationToken)

            assertThat(loaded.instructions).isEmpty()
        }
    }

    @Test
    fun `create TEXT keeps field name and instructions independent for brands with improved customization fields`() {
        val brandToken = Token.generate<BRAND>()

        val (namedToken, unnamedToken) = replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("CG-5604") {
            transactor.callPrimary { session ->
                val dbProduct = seedProduct(session, brandToken)
                val named = dbProductCustomizationFactory.create(
                    session = session,
                    dbProduct = dbProduct,
                    productCustomization = ProductCustomization(
                        type = CustomizationType.TEXT,
                        fieldName = "Monogram",
                        instructions = "Add your initials",
                    ),
                    localeKey = LocaleKey.ENGLISH,
                )
                val unnamed = dbProductCustomizationFactory.create(
                    session = session,
                    dbProduct = dbProduct,
                    productCustomization = ProductCustomization(
                        type = CustomizationType.TEXT,
                        instructions = "Add your initials",
                    ),
                    localeKey = LocaleKey.ENGLISH,
                )
                named.token to unnamed.token
            }
        }

        transactor.callPrimaryReadOnly { session ->
            with(ProductCustomizationQueries.findByToken(session, namedToken)) {
                assertThat(fieldName).isEqualTo("Monogram")
                assertThat(instructions).isEqualTo("Add your initials")
            }
            with(ProductCustomizationQueries.findByToken(session, unnamedToken)) {
                assertThat(fieldName).isNull()
                assertThat(instructions).isEqualTo("Add your initials")
            }
        }
    }

    @Test
    fun `update TEXT does not copy between field name and instructions for brands with improved customization fields`() {
        val brandToken = Token.generate<BRAND>()

        val customizationToken = replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("CG-5604") {
            transactor.callPrimary { session ->
                val dbProduct = seedProduct(session, brandToken)
                val dbProductCustomization = dbProductCustomizationFactory.create(
                    session = session,
                    dbProduct = dbProduct,
                    productCustomization = ProductCustomization(type = CustomizationType.TEXT, fieldName = "Monogram"),
                    localeKey = LocaleKey.ENGLISH,
                )

                productCustomizationService.update(
                    session = session,
                    dbProductCustomization = dbProductCustomization,
                    productCustomization = ProductCustomization(
                        type = CustomizationType.TEXT,
                        instructions = "Up to three letters",
                    ),
                    localeKey = LocaleKey.ENGLISH,
                )
                productCustomizationService.update(
                    session = session,
                    dbProductCustomization = dbProductCustomization,
                    productCustomization = ProductCustomization(
                        type = CustomizationType.TEXT,
                        fieldName = "Your initials",
                    ),
                    localeKey = LocaleKey.ENGLISH,
                )

                dbProductCustomization.token
            }
        }

        transactor.callPrimaryReadOnly { session ->
            with(ProductCustomizationQueries.findByToken(session, customizationToken)) {
                assertThat(fieldName).isEqualTo("Your initials")
                assertThat(instructions).isEqualTo("Up to three letters")
            }
        }
    }

    @Test
    fun `update TEXT with only instructions keeps the field name for brands with improved customization fields`() {
        val customizationToken = updateNamedTextCustomization(
            ProductCustomization(type = CustomizationType.TEXT, instructions = "Up to three letters"),
        )

        transactor.callPrimaryReadOnly { session ->
            with(ProductCustomizationQueries.findByToken(session, customizationToken)) {
                assertThat(fieldName).isEqualTo("Monogram")
                assertThat(instructions).isEqualTo("Up to three letters")
            }
        }
    }

    @Test
    fun `update TEXT without field name or instructions keeps both for brands with improved customization fields`() {
        val customizationToken = updateNamedTextCustomization(ProductCustomization(required = true))

        transactor.callPrimaryReadOnly { session ->
            with(ProductCustomizationQueries.findByToken(session, customizationToken)) {
                assertThat(fieldName).isEqualTo("Monogram")
                assertThat(instructions).isEqualTo("Add your initials")
                assertThat(required).isTrue()
            }
        }
    }

    @Test
    fun `update skips unchanged instructions and fieldName when saving under a different locale`() {
        val brandToken = Token.generate<BRAND>()
        val customizationToken = replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("CG-3772") {
            transactor.callPrimary { session ->
                val dbProduct = seedProduct(session, brandToken)
                val dbProductCustomization = dbProductCustomizationFactory.create(
                    session = session,
                    dbProduct = dbProduct,
                    productCustomization = ProductCustomization(
                        type = CustomizationType.TEXT,
                        fieldName = "Monogram",
                        instructions = "Add your initials",
                    ),
                    localeKey = LocaleKey.ENGLISH,
                )
                dbProductCustomization
                    .getDataForLocale(LocaleKey.ENGLISH)!!
                    .createForNewLocale(session, TranslationSource.GPT5_MINI, LocaleKey.GERMAN)
                val germanData = dbProductCustomization.getDataForLocale(LocaleKey.GERMAN)!!
                germanData.fieldNameTranslation!!.setText(session, "Monogramm")
                germanData.instructionsTranslation.setText(session, "Initialen hinzufügen")
                dbProductCustomization.token
            }
        }

        replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("CG-3772") {
            transactor.callPrimary { session ->
                productCustomizationService.update(
                    session = session,
                    dbProductCustomization = ProductCustomizationQueries.findByToken(session, customizationToken),
                    productCustomization = ProductCustomization(
                        type = CustomizationType.TEXT,
                        fieldName = "Monogram",
                        instructions = "Add your initials",
                        required = true,
                    ),
                    localeKey = LocaleKey.GERMAN,
                )
            }
        }

        transactor.callPrimaryReadOnly { session ->
            val updated = ProductCustomizationQueries.findByToken(session, customizationToken)
            assertThat(updated.required).isTrue()

            val englishData = updated.getDataForLocale(LocaleKey.ENGLISH)!!
            assertThat(englishData.fieldNameTranslation!!.source).isEqualTo(TranslationSource.USER)
            assertThat(englishData.fieldNameTranslation!!.text).isEqualTo("Monogram")
            assertThat(englishData.instructionsTranslation.source).isEqualTo(TranslationSource.USER)
            assertThat(englishData.instructionsTranslation.text).isEqualTo("Add your initials")

            val germanData = updated.getDataForLocale(LocaleKey.GERMAN)!!
            assertThat(germanData.fieldNameTranslation!!.source).isEqualTo(TranslationSource.GPT5_MINI)
            assertThat(germanData.fieldNameTranslation!!.text).isEqualTo("Monogramm")
            assertThat(germanData.instructionsTranslation.source).isEqualTo(TranslationSource.GPT5_MINI)
            assertThat(germanData.instructionsTranslation.text).isEqualTo("Initialen hinzufügen")
        }
    }

    @Test
    fun `update writes instructions and fieldName under the new locale when text changes`() {
        val brandToken = Token.generate<BRAND>()
        val customizationToken = replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("CG-3772") {
            transactor.callPrimary { session ->
                val dbProduct = seedProduct(session, brandToken)
                val dbProductCustomization = dbProductCustomizationFactory.create(
                    session = session,
                    dbProduct = dbProduct,
                    productCustomization = ProductCustomization(
                        type = CustomizationType.TEXT,
                        fieldName = "Monogram",
                        instructions = "Add your initials",
                    ),
                    localeKey = LocaleKey.ENGLISH,
                )
                dbProductCustomization
                    .getDataForLocale(LocaleKey.ENGLISH)!!
                    .createForNewLocale(session, TranslationSource.GPT5_MINI, LocaleKey.GERMAN)
                dbProductCustomization.token
            }
        }

        replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("CG-3772") {
            transactor.callPrimary { session ->
                productCustomizationService.update(
                    session = session,
                    dbProductCustomization = ProductCustomizationQueries.findByToken(session, customizationToken),
                    productCustomization = ProductCustomization(
                        type = CustomizationType.TEXT,
                        fieldName = "Monogramm neu",
                        instructions = "Bitte Initialen angeben",
                    ),
                    localeKey = LocaleKey.GERMAN,
                )
            }
        }

        transactor.callPrimaryReadOnly { session ->
            val updated = ProductCustomizationQueries.findByToken(session, customizationToken)
            assertThat(updated.fieldName).isEqualTo("Monogramm neu")
            assertThat(updated.instructions).isEqualTo("Bitte Initialen angeben")

            val germanData = updated.getDataForLocale(LocaleKey.GERMAN)!!
            assertThat(germanData.fieldNameTranslation!!.source).isEqualTo(TranslationSource.USER)
            assertThat(germanData.fieldNameTranslation!!.text).isEqualTo("Monogramm neu")
            assertThat(germanData.instructionsTranslation.source).isEqualTo(TranslationSource.USER)
            assertThat(germanData.instructionsTranslation.text).isEqualTo("Bitte Initialen angeben")
        }
    }

    private fun updateNamedTextCustomization(update: ProductCustomization): Token<PRODUCT_CUSTOMIZATION> {
        val brandToken = Token.generate<BRAND>()

        return replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("CG-5604") {
            transactor.callPrimary { session ->
                val dbProduct = seedProduct(session, brandToken)
                val dbProductCustomization = dbProductCustomizationFactory.create(
                    session = session,
                    dbProduct = dbProduct,
                    productCustomization = ProductCustomization(
                        type = CustomizationType.TEXT,
                        fieldName = "Monogram",
                        instructions = "Add your initials",
                    ),
                    localeKey = LocaleKey.ENGLISH,
                )

                productCustomizationService.update(
                    session = session,
                    dbProductCustomization = dbProductCustomization,
                    productCustomization = update,
                    localeKey = LocaleKey.ENGLISH,
                )

                dbProductCustomization.token
            }
        }
    }

    private fun seedProduct(
        session: WriteSession,
        brandToken: Token<BRAND>,
    ): DbCatalogProduct {
        val dbBrand = seedBrand(session, brandToken)
        val productToken = Token.generate<PRODUCT>()
        val dbVariationMap = DbCatalogProductVariationMap(
            productToken = productToken,
            brandToken = dbBrand.token,
        )
        session.save(dbVariationMap)

        val dbProduct = DbCatalogProduct(
            token = productToken,
            brand = dbBrand,
            name = "Test Product",
            idempotenceToken = null,
            dbProductVariationMap = dbVariationMap,
        )
        session.save(dbProduct)
        return dbProduct
    }

    private fun seedBrand(session: WriteSession, brandToken: Token<BRAND>): DbCatalogBrand {
        val event = brandEvent(brandToken, clock)
        val dbBrand = DbCatalogBrand()
        dbBrand.initialize(session, event)
        dbBrand.sync(event)
        session.save(dbBrand)
        return dbBrand
    }
}

private fun brandEvent(brandToken: Token<BRAND>, clock: TestClock): com.faire.brands.BrandEvent {
    val now = clock.currentDateTime()
    return com.faire.brands.BrandEvent(
        id = now.millis,
        token = brandToken,
        version = 1L,
        name = "Test Brand",
        active = true,
        state = Brand.State.NEW,
        accessToken = null,
        score = null,
        profileImage = null,
        hideChat = false,
        vacationStartDate = null,
        vacationEndDate = null,
        vacationBannerText = null,
        vacation = null,
        createdAt = now,
        updatedAt = now,
        firstActiveAt = now,
        numberOfStockists = null,
        selectedForInternationalBestSellers = null,
        isInternal = false,
        leadTimeDays = null,
        lowerBoundLeadTimeDays = null,
        upperBoundLeadTimeDays = null,
        shipsFromState = null,
        shipsFromCountry = null,
        inferredShipsFromCountry = null,
        basedInState = null,
        madeInState = null,
        basedInCountry = null,
        madeInCountry = null,
        defaultShippingCountry = null,
        defaultShippingState = null,
        brandValues = com.faire.brands.BrandEvent.BrandValues(
            notSoldOnAmazon = null,
            handMade = null,
            ecoFriendly = null,
            charitable = null,
            womenOwned = null,
            smallBatch = null,
            organic = null,
            givesBack = null,
        ),
        madeInEurope = null,
        commissionBps = null,
        minimums = null,
        forbidsOnlineOnlyRetailers = null,
        forbidsSocialMediaOnlyRetailers = null,
        forbidsBusinessUseBuyers = null,
        forbiddenStates = listOf(),
        restrictedGeoConstraints = listOf(),
        activeProductsCount = null,
        squaredImage = null,
        images = setOf(),
        isZipCodeProtectionEnabled = null,
        shopCurrency = "USD",
        primaryCategory = Brand.PrimaryCategory.OTHER_CATEGORY,
        isCurrentlyTopShop = false,
        allowsScheduledOrders = false,
        businessIdentifiers = listOf(),
        shipsFromAddress = null,
        catalogBuildLocaleKey = null,
        ownerUserToken = null,
    )
}
