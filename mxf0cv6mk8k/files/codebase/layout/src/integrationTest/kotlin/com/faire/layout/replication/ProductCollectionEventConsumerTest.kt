package com.faire.layout.replication

import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.catalogs.prepack.ProductCollectionEvent.Item
import com.faire.catalogs.prepack.ProductCollectionLocalizedDataEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PREPACK_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbProductCollectionItemTable
import com.faire.layout.persistence.DbProductCollectionTable
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.prepack.LayoutPrePackUtilsDataLoader
import com.faire.prepack.PrePackUtils
import com.faire.proto.data.ProductCollection.CollectionBundle.STORE_TYPE
import com.faire.proto.data.ProductCollection.State.DRAFT
import com.faire.proto.data.ProductCollection.State.PUBLISHED
import com.faire.proto.languages.Language
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class ProductCollectionEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var layoutPrePackUtilsDataLoader: LayoutPrePackUtilsDataLoader

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: TestClock

    private lateinit var productCollectionEvent: ProductCollectionEvent
    private lateinit var productEvent: ProductEvent
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var optionTokens: List<Token<PRODUCT_OPTION>>

    @BeforeEach
    fun setUp() {
        val brand = testSetupHelper.createBrand()
        val brandToken = brand.token
        productEvent = testSetupHelper.createProductForBrand(brandToken)
        productToken = productEvent.token

        optionTokens = List(4) {
            testSetupHelper.createProductOption(productToken, brandToken).token
        }

        productCollectionEvent = testSetupHelper.createPrepackForProductOptions(
            productEvent = productEvent,
            optionsAndQuantities = listOf(
                optionTokens[0] to 2,
                optionTokens[1] to 3,
                optionTokens[2] to 4,
            ),
        )
    }

    @Test
    fun `prepacks items can be upserted`() {
        transactor.callReplicaReadOnly { session ->
            val dbCollection = session.createYawnCriteria(DbProductCollectionTable) { collections ->
                addEq(collections.token, productCollectionEvent.token)
            }.uniqueResult()!!

            with(dbCollection) {
                assertThat(sourceVersion).isEqualTo(1)
                assertThat(state).isEqualTo(PUBLISHED)
            }

            val dbItems = session.createYawnCriteria(DbProductCollectionItemTable) { items ->
                addEq(items.productCollectionToken, productCollectionEvent.token)
            }.list()
            assertThat(dbItems).hasSize(3)
            assertThat(dbItems).allMatch { it.productToken == productToken }

            with(dbItems.single { it.token == productCollectionEvent.prepackItems[0].token }) {
                assertThat(productOptionToken).isEqualTo(optionTokens[0])
                assertThat(quantity).isEqualTo(2L)
            }

            with(dbItems.single { it.token == productCollectionEvent.prepackItems[1].token }) {
                assertThat(productOptionToken).isEqualTo(optionTokens[1])
                assertThat(quantity).isEqualTo(3L)
            }

            with(dbItems.single { it.token == productCollectionEvent.prepackItems[2].token }) {
                assertThat(productOptionToken).isEqualTo(optionTokens[2])
                assertThat(quantity).isEqualTo(4L)
            }
        }

        val itemToken4 = Token.generate<PREPACK_ITEM>()
        testSetupHelper.updatePrepack(productCollectionEvent) { event ->
            event.copy(
                version = productCollectionEvent.version + 1,
                state = DRAFT,
                prepackItems = listOf(
                    // Quantity updated
                    Item(
                        token = productCollectionEvent.prepackItems[0].token,
                        productOptionToken = optionTokens[0],
                        productToken = productToken,
                        quantity = 7,
                    ),
                    // itemToken2 removed, itemToken4 added
                    Item(
                        token = itemToken4,
                        productOptionToken = optionTokens[3],
                        productToken = productToken,
                        quantity = 5,
                    ),
                    // Unchanged
                    Item(
                        token = productCollectionEvent.prepackItems[2].token,
                        productOptionToken = optionTokens[2],
                        productToken = productToken,
                        quantity = 4,
                    ),
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbCollection = session.createYawnCriteria(DbProductCollectionTable) { collections ->
                addEq(collections.token, productCollectionEvent.token)
            }.uniqueResult()!!

            with(dbCollection) {
                assertThat(sourceVersion).isEqualTo(2L)
                assertThat(state).isEqualTo(DRAFT)
            }

            val dbItems = session.createYawnCriteria(DbProductCollectionItemTable) { items ->
                addEq(items.productCollectionToken, productCollectionEvent.token)
            }.list()
            assertThat(dbItems).hasSize(3)
            assertThat(dbItems).allMatch { it.productToken == productToken }

            with(dbItems.single { it.token == productCollectionEvent.prepackItems[0].token }) {
                assertThat(productOptionToken).isEqualTo(optionTokens[0])
                assertThat(quantity).isEqualTo(7L)
            }

            with(dbItems.single { it.token == itemToken4 }) {
                assertThat(productOptionToken).isEqualTo(optionTokens[3])
                assertThat(quantity).isEqualTo(5L)
            }

            with(dbItems.single { it.token == productCollectionEvent.prepackItems[2].token }) {
                assertThat(productOptionToken).isEqualTo(optionTokens[2])
                assertThat(quantity).isEqualTo(4L)
            }
        }
    }

    @Test
    fun `PrePackUtilsDataLoader worked properly`() {
        val productProto = testSetupHelper.getLayoutProduct(productEvent)
        val prePackUtilsProductOptions = productProto.options.map { option ->
            PrePackUtils.DataLoader.PrePackUtilsProduct.PrePackUtilsProductOption(
                token = option.token!!,
                id = null,
                state = option.state,
                name = null,
                description = null,
                variations = option.variations,
                images = option.images,
                prices = option.prices,
                orderabilityType = option.orderabilityType,
                lifecycleState = option.lifecycleState,
                sizingQuantity = listOf(),
                productToken = productProto.token!!.toToken(),
                soldInPrePacks = true,
                brandAvailability = null,
                caseMeasurements = null,
                measurements = null,
                brandCode = null,
                type = null,
                minOrderQuantity = null,
                unitCountPerCartItem = null,
                active = null,
                deleted = null,
                wholesalePriceCents = null,
                retailPriceCents = null,
                retailPrice = null,
                wholesalePrice = null,
                testerPrice = null,
                unitMultiplier = null,
                availableUnits = null,
                displayName = null,
                createdAt = null,
                updatedAt = null,
                gtin = null,
                backorderedUntilDate = null,
                brandToken = productProto.brandToken!!.toToken(),
                expectedShipDate = null,
                expectedShipWindowDays = null,
                stopSellingAt = null,
                hasTesters = null,
                idempotenceToken = null,
                tariffCode = null,
            )
        }

        val prePackUtilsProduct = PrePackUtils.DataLoader.PrePackUtilsProduct(
            productToken = productProto.token!!.toToken(),
            options = prePackUtilsProductOptions,
            variationMap = productProto.variationMap,
            images = productProto.images,
            allowSalesWhenOutOfStock = productProto.allowSalesWhenOutOfStock,
            hasPrePacksAvailable = productProto.hasPrePacksAvailable,
        )
        transactor.callReplicaReadOnly { session ->
            val prepackData = layoutPrePackUtilsDataLoader.findPrepackDataByProductOptionPrimaryKey(
                session,
                listOf(prePackUtilsProduct),
            ).toList()
            assertThat(prepackData).hasSize(3)

            with(prepackData.first { it.itemProductOptionToken == optionTokens[0] }) {
                assertThat(collectionToken).isEqualTo(productCollectionEvent.token)
                assertThat(collectionState).isEqualTo(PUBLISHED)
                assertThat(collectionDescription).isEqualTo(productCollectionEvent.description)
                assertThat(itemProductOptionToken).isEqualTo(optionTokens[0])
                assertThat(itemProductToken).isEqualTo(productToken)
                assertThat(itemQuantity).isEqualTo(2)
            }

            with(prepackData.first { it.itemProductOptionToken == optionTokens[1] }) {
                assertThat(collectionToken).isEqualTo(productCollectionEvent.token)
                assertThat(collectionState).isEqualTo(PUBLISHED)
                assertThat(collectionDescription).isEqualTo(productCollectionEvent.description)
                assertThat(itemProductOptionToken).isEqualTo(optionTokens[1])
                assertThat(itemProductToken).isEqualTo(productToken)
                assertThat(itemQuantity).isEqualTo(3)
            }
        }
    }

    @Test
    fun `getPrepackDataByProductTokensForStates includes draft prepacks with real metadata`() {
        val draftCollectionToken = Token.generate<PREPACK>()
        val draftEvent = ProductCollectionEvent(
            version = 1L,
            token = draftCollectionToken,
            brandToken = productEvent.brandToken,
            state = DRAFT,
            description = "Draft description",
            prepackItems = listOf(
                Item(
                    token = Token.generate(),
                    productOptionToken = optionTokens[3],
                    productToken = productToken,
                    quantity = 5,
                ),
            ),
            inactivePrepackItems = listOf(),
            extraDataForCatalogSync = ProductCollectionEvent.ExtraDataForCatalogSync(
                hasPreorders = false,
                name = "Draft Prepack",
            ),
        )
        eventBus.simulatePublish(draftEvent)

        val publishedOnly = layoutPrePackUtilsDataLoader.getPrepackDataByProductTokensForStates(
            listOf(productToken),
            listOf(PUBLISHED),
            LocaleKey.ENGLISH,
        )
        assertThat(publishedOnly).noneMatch { it.collectionToken == draftCollectionToken }

        val publishedAndDraft = layoutPrePackUtilsDataLoader.getPrepackDataByProductTokensForStates(
            listOf(productToken),
            listOf(PUBLISHED, DRAFT),
            LocaleKey.ENGLISH,
        )
        with(publishedAndDraft.single { it.collectionToken == draftCollectionToken }) {
            assertThat(collectionState).isEqualTo(DRAFT)
            assertThat(collectionUntranslatedName).isEqualTo("Draft Prepack")
            assertThat(collectionDescription).isEqualTo("Draft description")
            assertThat(itemProductOptionToken).isEqualTo(optionTokens[3])
            assertThat(itemQuantity).isEqualTo(5)
        }
    }

    @Test
    fun `uncached prepack data uses exact then broadened localized collection names`() {
        val broadenedFrench = LocaleKey(null, Language.FRA)
        eventBus.simulatePublish(
            ProductCollectionLocalizedDataEvent(
                version = 1L,
                localeKey = broadenedFrench,
                parentToken = productCollectionEvent.token,
                brandToken = productEvent.brandToken,
                nameTranslation = Translation(
                    text = "Nom du lot généralisé",
                    state = Translation.State.TRANSLATED,
                ),
                descriptionTranslation = null,
            ),
        )

        val broadened = layoutPrePackUtilsDataLoader.getPrepackDataByProductTokensForStates(
            productTokens = listOf(productToken),
            states = listOf(PUBLISHED),
            localeKey = LocaleKey.FRENCH_CA,
        )
        assertThat(
            broadened.first { it.collectionToken == productCollectionEvent.token }.collectionTranslatedName,
        ).isEqualTo("Nom du lot généralisé")

        val cached = layoutPrePackUtilsDataLoader.getPrepackDataByProductTokens(listOf(productToken))
        assertThat(
            cached.first { it.collectionToken == productCollectionEvent.token }.collectionTranslatedName,
        ).isNull()

        eventBus.simulatePublish(
            ProductCollectionLocalizedDataEvent(
                version = 1L,
                localeKey = LocaleKey.FRENCH_CA,
                parentToken = productCollectionEvent.token,
                brandToken = productEvent.brandToken,
                nameTranslation = null,
                descriptionTranslation = null,
            ),
        )

        val exactWithoutName = layoutPrePackUtilsDataLoader.getPrepackDataByProductTokensForStates(
            productTokens = listOf(productToken),
            states = listOf(PUBLISHED),
            localeKey = LocaleKey.FRENCH_CA,
        )
        assertThat(
            exactWithoutName.first {
                it.collectionToken == productCollectionEvent.token
            }.collectionTranslatedName,
        ).isNull()

        eventBus.simulatePublish(
            ProductCollectionLocalizedDataEvent(
                version = 2L,
                localeKey = LocaleKey.FRENCH_CA,
                parentToken = productCollectionEvent.token,
                brandToken = productEvent.brandToken,
                nameTranslation = Translation(
                    text = "Nom du lot canadien",
                    state = Translation.State.TRANSLATED,
                ),
                descriptionTranslation = null,
            ),
        )

        val exact = layoutPrePackUtilsDataLoader.getPrepackDataByProductTokensForStates(
            productTokens = listOf(productToken),
            states = listOf(PUBLISHED),
            localeKey = LocaleKey.FRENCH_CA,
        )
        assertThat(
            exact.first { it.collectionToken == productCollectionEvent.token }.collectionTranslatedName,
        ).isEqualTo("Nom du lot canadien")
    }

    @Test
    fun `pending description translations do not drop translated collection names`() {
        eventBus.simulatePublish(
            ProductCollectionLocalizedDataEvent(
                version = 1L,
                localeKey = LocaleKey.FRENCH_CA,
                parentToken = productCollectionEvent.token,
                brandToken = productEvent.brandToken,
                nameTranslation = Translation(
                    text = "Nom du lot canadien",
                    state = Translation.State.TRANSLATED,
                ),
                descriptionTranslation = Translation(
                    text = "Description canadienne",
                    state = Translation.State.PENDING,
                ),
            ),
        )

        val exact = layoutPrePackUtilsDataLoader.getPrepackDataByProductTokensForStates(
            productTokens = listOf(productToken),
            states = listOf(PUBLISHED),
            localeKey = LocaleKey.FRENCH_CA,
        )
        assertThat(
            exact.first { it.collectionToken == productCollectionEvent.token }.collectionTranslatedName,
        ).isEqualTo("Nom du lot canadien")
    }

    @Test
    fun `sync resets collection metadata when extraDataForCatalogSync is absent`() {
        val collectionToken = Token.generate<PREPACK>()
        val eventWithMetadata = ProductCollectionEvent(
            version = 1L,
            token = collectionToken,
            brandToken = productEvent.brandToken,
            state = DRAFT,
            description = "Bundle description",
            prepackItems = listOf(
                Item(
                    token = Token.generate(),
                    productOptionToken = optionTokens[3],
                    productToken = productToken,
                    quantity = 5,
                ),
            ),
            inactivePrepackItems = listOf(),
            extraDataForCatalogSync = ProductCollectionEvent.ExtraDataForCatalogSync(
                hasPreorders = true,
                name = "Named Prepack",
                bundle = STORE_TYPE,
                idempotenceToken = "idem-123",
            ),
        )
        eventBus.simulatePublish(eventWithMetadata)

        transactor.callReplicaReadOnly { session ->
            val dbCollection = session.createYawnCriteria(DbProductCollectionTable) { collections ->
                addEq(collections.token, collectionToken)
            }.uniqueResult()!!
            with(dbCollection) {
                assertThat(name).isEqualTo("Named Prepack")
                assertThat(bundle).isEqualTo(STORE_TYPE)
                assertThat(idempotenceToken).isEqualTo("idem-123")
                assertThat(hasPreorders).isTrue()
            }
        }

        eventBus.simulatePublish(
            eventWithMetadata.copy(
                version = 2L,
                extraDataForCatalogSync = null,
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbCollection = session.createYawnCriteria(DbProductCollectionTable) { collections ->
                addEq(collections.token, collectionToken)
            }.uniqueResult()!!
            with(dbCollection) {
                assertThat(name).isNull()
                assertThat(bundle).isNull()
                assertThat(idempotenceToken).isNull()
                assertThat(hasPreorders).isNull()
            }
        }
    }

    @Test
    fun `collection timestamps from the event are replicated and served by both loader paths`() {
        val sourceCreatedAt = clock.currentDateTime().minusDays(30)
        val sourceUpdatedAt = clock.currentDateTime().minusDays(1)

        testSetupHelper.updatePrepack(productCollectionEvent) { event ->
            event.copy(
                createdAt = sourceCreatedAt,
                updatedAt = sourceUpdatedAt,
                description = "Prepack structure",
                extraDataForCatalogSync = ProductCollectionEvent.ExtraDataForCatalogSync(
                    hasPreorders = false,
                    name = "Cached Prepack",
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbCollection = session.createYawnCriteria(DbProductCollectionTable) { collections ->
                addEq(collections.token, productCollectionEvent.token)
            }.uniqueResult()!!

            with(dbCollection) {
                assertThat(this.sourceCreatedAt).isEqualTo(sourceCreatedAt)
                assertThat(this.sourceUpdatedAt).isEqualTo(sourceUpdatedAt)
            }
        }

        val cached = layoutPrePackUtilsDataLoader.getPrepackDataByProductTokens(listOf(productToken))
        with(cached.first { it.collectionToken == productCollectionEvent.token }) {
            assertThat(collectionCreatedAt).isEqualTo(sourceCreatedAt)
            assertThat(collectionUpdatedAt).isEqualTo(sourceUpdatedAt)
            assertThat(collectionUntranslatedName).isEqualTo("Cached Prepack")
            assertThat(collectionDescription).isEqualTo("Prepack structure")
        }

        val forStates = layoutPrePackUtilsDataLoader.getPrepackDataByProductTokensForStates(
            listOf(productToken),
            listOf(PUBLISHED),
            LocaleKey.ENGLISH,
        )
        with(forStates.first { it.collectionToken == productCollectionEvent.token }) {
            assertThat(collectionCreatedAt).isEqualTo(sourceCreatedAt)
            assertThat(collectionUpdatedAt).isEqualTo(sourceUpdatedAt)
            assertThat(collectionUntranslatedName).isEqualTo("Cached Prepack")
            assertThat(collectionDescription).isEqualTo("Prepack structure")
        }
    }

    @Test
    fun `an event without timestamps leaves the replicated timestamps untouched`() {
        val sourceCreatedAt = clock.currentDateTime().minusDays(30)
        val sourceUpdatedAt = clock.currentDateTime().minusDays(1)

        val withTimestamps = testSetupHelper.updatePrepack(productCollectionEvent) { event ->
            event.copy(
                createdAt = sourceCreatedAt,
                updatedAt = sourceUpdatedAt,
            )
        }

        testSetupHelper.updatePrepack(withTimestamps) { event ->
            event.copy(
                createdAt = null,
                updatedAt = null,
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbCollection = session.createYawnCriteria(DbProductCollectionTable) { collections ->
                addEq(collections.token, productCollectionEvent.token)
            }.uniqueResult()!!

            with(dbCollection) {
                assertThat(this.sourceCreatedAt).isEqualTo(sourceCreatedAt)
                assertThat(this.sourceUpdatedAt).isEqualTo(sourceUpdatedAt)
            }
        }
    }

    @Test
    fun `prepack data falls back to epoch when the collection has no replicated timestamps`() {
        val prepackData = layoutPrePackUtilsDataLoader.getPrepackDataByProductTokens(listOf(productToken))

        with(prepackData.first { it.collectionToken == productCollectionEvent.token }) {
            assertThat(collectionCreatedAt).isEqualTo(DateTime(0))
            assertThat(collectionUpdatedAt).isEqualTo(DateTime(0))
        }
    }
}
