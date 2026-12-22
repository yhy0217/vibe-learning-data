package com.faire.layout.replication

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.catalogs.products.ProductVariationMapEvent.Entry
import com.faire.catalogs.products.ProductVariationMapEvent.Value
import com.faire.catalogs.products.createProductVariationMap
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.infra.FaireCdns.FAIRE_CDN_BASE_URL
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbLayoutProductVariationMap
import com.faire.layout.persistence.DbLayoutProductVariationMapEntryValueImageJoinTable
import com.faire.layout.persistence.LayoutImageQueries
import com.faire.layout.persistence.ProductVariationMapQueries
import com.faire.layout.replication.SimpleProductVariationMapEntry.Companion.COLOR_VARIATION_NAME
import com.faire.layout.replication.SimpleProductVariationMapEntry.Companion.SIZE_VARIATION_NAME
import com.faire.localization.LocalizableStringIdentifier
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.EntryName
import com.faire.proto.data.ProductVariationType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val RED_ENTRY_VALUE = "Red"
private const val MATERIAL_ENTRY = "Material"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH)
internal class ProductVariationMapEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var wireAdapter: WireAdapter

    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent

    @BeforeEach
    fun setup() {
        this.brand = testSetupHelper.createBrand()
        this.product = testSetupHelper.createProductForBrand(brand.token)
    }

    @Test
    fun `can replicate product variation maps`() {
        val testData = createEventAndGetTestData()
        val productVariationMapEvent = testData.productVariationMapEvent
        val fullEntriesByName = testData.fullEntriesByName
        val fullValuesByName = testData.fullValuesByName

        // The test setup helper publishes the event after creation, but we publish it again here to
        // test that event consumption is idempotent
        eventBus.simulatePublish(productVariationMapEvent)

        transactor.callReplicaReadOnly { session ->
            with(singleByProductToken(session, productVariationMapEvent.productToken)) {
                assertThat(brandToken).isEqualTo(productVariationMapEvent.brandToken)
                assertThat(this.product?.token).isEqualTo(productVariationMapEvent.productToken)

                assertThat(entries).hasSize(fullEntriesByName.size)
                assertThat(entries).isSortedAccordingTo(compareBy { it.cid.name })
                assertThat(entries).allSatisfy { dbEntry ->
                    val fullEntry = fullEntriesByName.getValue(dbEntry.cid.name.normalizedName)
                    assertThat(dbEntry.type).isEqualTo(fullEntry.type)
                    assertThat(dbEntry.cid.productToken).isEqualTo(productVariationMapEvent.productToken)

                    assertThat(dbEntry.valueEntries).hasSize(fullEntry.values.size)
                    assertThat(dbEntry.valueEntries).isSortedAccordingTo(compareBy { it.orderIndex })
                }

                val allValueEntries = entries.flatMap { it.valueEntries }
                assertThat(allValueEntries).hasSize(fullValuesByName.size)
                assertThat(allValueEntries).allSatisfy { dbValue ->
                    val fullValue = fullValuesByName.getValue(dbValue.cid.value)
                    assertThat(dbValue.orderIndex).isEqualTo(fullValue.orderIndex)
                    assertThat(dbValue.images.singleOrNull()?.toWire()).isEqualTo(fullValue.images.singleOrNull())
                }
            }
        }
    }

    @Test
    fun `retains a shared image after the last variation map reference to it is removed`() {
        val testData = createEventAndGetTestData()
        val productVariationMapEvent = testData.productVariationMapEvent

        val originalColorImageTokens = testData.fullEntriesByName.getValue(COLOR_VARIATION_NAME).values
            .map { it.images.single().token!! }

        // Create another product with the exact same variation map which points to the same images
        // This simulates duplicating a product in the product editor which leads to this state
        val otherProduct = testSetupHelper.createProductForBrand(brand.token)
        val otherProductVariationMap = productVariationMapEvent.copy(productToken = otherProduct.token)
        eventBus.simulatePublish(otherProductVariationMap)

        // The variation maps should be identical

        val wiredOtherProductVariationMap = transactor.callReplicaReadOnly { session ->
            val dbProductVariationMap = singleByProductToken(session, product.token)
            val dbOtherProductVariationMap = singleByProductToken(
                session,
                otherProduct.token,
            )

            val wOtherProductVariationMap = wireAdapter.toWire(dbOtherProductVariationMap)
            assertThat(wOtherProductVariationMap).isEqualTo(wireAdapter.toWire(dbProductVariationMap))
            wOtherProductVariationMap
        }

        // Remove all entries from the original map
        eventBus.simulatePublish(productVariationMapEvent.copy(entries = listOf()))

        transactor.callReplicaReadOnly { session ->
            val dbProductVariationMap = singleByProductToken(session, product.token)
            val dbOtherProductVariationMap = singleByProductToken(
                session,
                otherProduct.token,
            )

            assertThat(wireAdapter.toWire(dbProductVariationMap).entries).isEmpty()
            // The other product should still have the same variation map
            assertThat(wireAdapter.toWire(dbOtherProductVariationMap)).isEqualTo(wiredOtherProductVariationMap)

            for (originalImageToken in originalColorImageTokens) {
                assertThat(LayoutImageQueries.existsWithToken(session, originalImageToken)).isTrue()
            }
        }

        // remove image from the other product's variation map
        eventBus.simulatePublish(
            otherProductVariationMap.copy(
                entries = otherProductVariationMap.entries.map { entry ->
                    entry.copy(values = entry.values.map { it.copy(images = listOf()) })
                },
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbOtherProductVariationMap = singleByProductToken(
                session,
                otherProduct.token,
            )

            assertThat(dbOtherProductVariationMap.entries.single { it.type == ProductVariationType.COLOR }.valueEntries)
                .allSatisfy { dbValue -> assertThat(dbValue.images).isEmpty() }

            // The shared image row is retained even though no variation map references it anymore
            for (originalImageToken in originalColorImageTokens) {
                assertThat(LayoutImageQueries.existsWithToken(session, originalImageToken)).isTrue()
            }
        }
    }

    @Test
    fun `can update entries and values in existing map`() {
        val testData = createEventAndGetTestData()
        val productVariationMapEvent = testData.productVariationMapEvent
        val fullEntriesByName = testData.fullEntriesByName

        val entryToUpdate = fullEntriesByName.getValue(COLOR_VARIATION_NAME)
        val originalColorImageTokens = entryToUpdate.values.map { it.images.single().token!! }

        val updatedColorEntryValues = entryToUpdate.values.reversed().mapIndexed { idx, value ->
            value.copy(value = "New ${value.value}", images = listOf(testSetupHelper.createImage()), orderIndex = idx)
        }
        val updatedColorEntry = fullEntriesByName.getValue(COLOR_VARIATION_NAME).copy(
            name = "New $COLOR_VARIATION_NAME",
            values = updatedColorEntryValues,
        )
        val updatedProductVariationMap = productVariationMapEvent.copy(
            entries = productVariationMapEvent.entries.map {
                if (it.name == COLOR_VARIATION_NAME) updatedColorEntry else it
            },
        )
        eventBus.simulatePublish(updatedProductVariationMap)
        eventBus.simulatePublish(updatedProductVariationMap) // should be idempotent

        transactor.callReplicaReadOnly { session ->
            val dbProductVariationMap = singleByProductToken(
                session = session,
                productToken = productVariationMapEvent.productToken,
            )

            assertThat(dbProductVariationMap.entries).isSortedAccordingTo(compareBy { it.cid.name })
            with(dbProductVariationMap.entries.first { it.type == ProductVariationType.COLOR }) {
                assertThat(cid.name.normalizedName).isEqualTo(updatedColorEntry.name)

                assertThat(valueEntries).hasSize(updatedColorEntry.values.size)
                assertThat(valueEntries.map { it.cid.value }).allMatch { it.startsWith("New") }
                assertThat(valueEntries.map { it.images.single().token }).containsExactlyInAnyOrderElementsOf(
                    updatedColorEntryValues.map { it.images.single().token!!.toToken() },
                )
                assertThat(valueEntries).isSortedAccordingTo(compareBy { it.orderIndex })
            }

            for (originalImageToken in originalColorImageTokens) {
                assertThat(LayoutImageQueries.existsWithToken(session, originalImageToken)).isTrue()
            }
        }
    }

    @Test
    fun `can update non-color entry values`() {
        val testData = createEventAndGetTestData()
        val productVariationMapEvent = testData.productVariationMapEvent
        val fullEntriesByName = testData.fullEntriesByName

        val entryToUpdate = fullEntriesByName.getValue(MATERIAL_ENTRY)
        val updatedMaterialEntryValues = (listOf("Cotton", "Wool") + entryToUpdate.values.map { it.value })
            .mapIndexed { idx, value -> ProductVariationMapEvent.Value(value = value, orderIndex = idx) }
        val updatedMaterialEntry = entryToUpdate.copy(values = updatedMaterialEntryValues)
        val updatedProductVariationMap = productVariationMapEvent.copy(
            entries = productVariationMapEvent.entries.map { if (it.name == MATERIAL_ENTRY) updatedMaterialEntry else it },
        )
        eventBus.simulatePublish(updatedProductVariationMap)
        eventBus.simulatePublish(updatedProductVariationMap) // should be idempotent

        transactor.callReplicaReadOnly { session ->
            val dbProductVariationMap = singleByProductToken(
                session = session,
                productToken = productVariationMapEvent.productToken,
            )

            assertThat(dbProductVariationMap.entries).isSortedAccordingTo(compareBy { it.cid.name })
            with(dbProductVariationMap.entries.firstOrNull { it.cid.name == EntryName(MATERIAL_ENTRY) }!!) {
                assertThat(cid.name.normalizedName).isEqualTo(updatedMaterialEntry.name)

                assertThat(valueEntries).hasSize(updatedMaterialEntry.values.size)
                assertThat(valueEntries.map { it.cid.value }).containsExactlyElementsOf(updatedMaterialEntryValues.map { it.value })
                assertThat(valueEntries.flatMap { it.images }).isEmpty()
                assertThat(valueEntries).isSortedAccordingTo(compareBy { it.orderIndex })
            }
        }
    }

    @Test
    fun `can remove entries and values in existing map`() {
        val testData = createEventAndGetTestData()
        val productVariationMapEvent = testData.productVariationMapEvent
        val fullEntriesByName = testData.fullEntriesByName
        val originalRedImageToken = testData.fullValuesByName.getValue(RED_ENTRY_VALUE).images.single().token!!

        val colorEntry = fullEntriesByName.getValue(COLOR_VARIATION_NAME)
        val updatedColorEntry = colorEntry.copy(
            values = colorEntry.values.filter { it.value != RED_ENTRY_VALUE },
        )
        val updatedProductVariationMap = productVariationMapEvent.copy(
            entries = productVariationMapEvent.entries
                .filter { it.name != MATERIAL_ENTRY }
                .map { entry -> if (entry.name == COLOR_VARIATION_NAME) updatedColorEntry else entry },
        )
        eventBus.simulatePublish(updatedProductVariationMap)
        eventBus.simulatePublish(updatedProductVariationMap) // should be idempotent

        transactor.callReplicaReadOnly { session ->
            val dbProductVariationMap = singleByProductToken(
                session = session,
                productToken = productVariationMapEvent.productToken,
            )

            assertThat(dbProductVariationMap.entries).noneMatch { it.cid.name.normalizedName == MATERIAL_ENTRY }
            with(dbProductVariationMap.entries.single { it.cid.name.normalizedName == COLOR_VARIATION_NAME }) {
                assertThat(valueEntries).isNotEmpty()
                assertThat(valueEntries).noneMatch { it.cid.value == RED_ENTRY_VALUE }
            }

            // The shared image row is retained even though no variation map references it anymore
            assertThat(LayoutImageQueries.existsWithToken(session, originalRedImageToken)).isTrue()
        }
    }

    @Test
    fun `can remove color entries in existing map`() {
        val testData = createEventAndGetTestData()
        val productVariationMapEvent = testData.productVariationMapEvent

        val updatedProductVariationMap = productVariationMapEvent.copy(
            entries = productVariationMapEvent.entries
                .filter { it.name != COLOR_VARIATION_NAME },
        )
        eventBus.simulatePublish(updatedProductVariationMap)
        eventBus.simulatePublish(updatedProductVariationMap) // should be idempotent

        transactor.callReplicaReadOnly { session ->
            val dbProductVariationMap = singleByProductToken(
                session = session,
                productToken = productVariationMapEvent.productToken,
            )

            assertThat(dbProductVariationMap.entries).noneMatch { it.cid.name.normalizedName == COLOR_VARIATION_NAME }

            // The shared image rows are retained even though no variation map references them anymore
            for (value in testData.fullEntriesByName.getValue(COLOR_VARIATION_NAME).values) {
                assertThat(LayoutImageQueries.existsWithToken(session, value.images.single().token!!)).isTrue()
            }
        }
    }

    @Test
    fun `can remove image from entry value`() {
        val testData = createEventAndGetTestData()
        val productVariationMapEvent = testData.productVariationMapEvent
        val fullEntriesByName = testData.fullEntriesByName
        val originalRedImageToken = testData.fullValuesByName.getValue(RED_ENTRY_VALUE).images.single().token!!

        val colorEntry = fullEntriesByName.getValue(COLOR_VARIATION_NAME)
        val updatedColorEntry = colorEntry.copy(
            values = colorEntry.values.map { if (it.value == RED_ENTRY_VALUE) it.copy(images = listOf()) else it },
        )
        val updatedProductVariationMap = productVariationMapEvent.copy(
            entries = productVariationMapEvent.entries
                .map { entry -> if (entry.name == COLOR_VARIATION_NAME) updatedColorEntry else entry },
        )
        eventBus.simulatePublish(updatedProductVariationMap)
        eventBus.simulatePublish(updatedProductVariationMap) // should be idempotent

        transactor.callReplicaReadOnly { session ->
            val dbProductVariationMap = singleByProductToken(
                session = session,
                productToken = productVariationMapEvent.productToken,
            )

            with(dbProductVariationMap.entries.single { it.cid.name.normalizedName == COLOR_VARIATION_NAME }) {
                assertThat(valueEntries.map { it.cid.value }).hasSize(2)
                assertThat(valueEntries.map { value -> value.images.singleOrNull()?.token?.id })
                    .doesNotContain(originalRedImageToken)
            }
        }
    }

    @Test
    fun `can add image to entry value`() {
        val testData = createEventAndGetTestData(createWithoutImages = true)
        val productVariationMapEvent = testData.productVariationMapEvent
        val fullEntriesByName = testData.fullEntriesByName

        val colorEntry = fullEntriesByName.getValue(COLOR_VARIATION_NAME)
        val updatedColorEntry = colorEntry.copy(
            values = colorEntry.values.map { it.copy(images = listOf(testSetupHelper.createImage())) },
        )
        val updatedProductVariationMap = productVariationMapEvent.copy(
            entries = productVariationMapEvent.entries
                .map { entry -> if (entry.name == COLOR_VARIATION_NAME) updatedColorEntry else entry },
        )
        eventBus.simulatePublish(updatedProductVariationMap)
        eventBus.simulatePublish(updatedProductVariationMap) // should be idempotent

        transactor.callReplicaReadOnly { session ->
            val dbProductVariationMap = singleByProductToken(
                session = session,
                productToken = productVariationMapEvent.productToken,
            )

            with(dbProductVariationMap.entries.single { it.cid.name.normalizedName == COLOR_VARIATION_NAME }) {
                assertThat(valueEntries.mapToSet { it.cid.value }).hasSize(2)
                assertThat(valueEntries.mapToSet { value -> value.images.singleOrNull()?.token?.id }).hasSize(2)
            }
        }
    }

    @Test
    fun `can replace entry value and image`() {
        val testData = createEventAndGetTestData()
        val productVariationMapEvent = testData.productVariationMapEvent
        val fullEntriesByName = testData.fullEntriesByName

        val colorEntry = fullEntriesByName.getValue(COLOR_VARIATION_NAME)
        val updatedColorEntry = colorEntry.copy(
            values = listOf("Red", "Purple").mapIndexed { index, color ->
                Value(
                    value = color,
                    orderIndex = index,
                    images = listOf(testSetupHelper.createImage(imagePath = "$COLOR_VARIATION_NAME/$color/2")),
                )
            },
        )
        val updatedProductVariationMap = productVariationMapEvent.copy(
            entries = productVariationMapEvent.entries
                .map { entry -> if (entry.name == COLOR_VARIATION_NAME) updatedColorEntry else entry },
        )
        eventBus.simulatePublish(updatedProductVariationMap)
        eventBus.simulatePublish(updatedProductVariationMap) // should be idempotent

        transactor.callReplicaReadOnly { session ->
            val dbProductVariationMap = singleByProductToken(
                session = session,
                productToken = productVariationMapEvent.productToken,
            )

            with(dbProductVariationMap.entries.single { it.cid.name.normalizedName == COLOR_VARIATION_NAME }) {
                assertThat(valueEntries.mapToSet { it.cid.value }).containsExactly("Red", "Purple")
                assertThat(valueEntries.mapToSet { value -> value.images.singleOrNull()?.token?.id }).hasSize(2)
            }

            // The shared image rows are retained even though no variation map references them anymore
            for (value in testData.fullEntriesByName.getValue(COLOR_VARIATION_NAME).values) {
                assertThat(LayoutImageQueries.existsWithToken(session, value.images.single().token!!)).isTrue()
            }
        }
    }

    @Test
    fun `can replace entry value image multiple times`() {
        val testData = createEventAndGetTestData()
        val productVariationMapEvent = testData.productVariationMapEvent
        val fullEntriesByName = testData.fullEntriesByName

        val colorEntry = fullEntriesByName.getValue(COLOR_VARIATION_NAME)
        val updatedColorEntry1 = colorEntry.copy(
            values = colorEntry.values.map { value ->
                value.copy(
                    images = listOf(testSetupHelper.createImage(imagePath = "$COLOR_VARIATION_NAME/${value.value}/2")),
                )
            },
        )
        val productVariationMapUpdate1 = productVariationMapEvent.copy(
            entries = productVariationMapEvent.entries
                .map { entry -> if (entry.name == COLOR_VARIATION_NAME) updatedColorEntry1 else entry },
        )
        eventBus.simulatePublish(productVariationMapUpdate1)
        eventBus.simulatePublish(productVariationMapUpdate1) // should be idempotent

        transactor.callReplicaReadOnly { session ->
            val dbProductVariationMap = singleByProductToken(
                session = session,
                productToken = productVariationMapEvent.productToken,
            )

            with(dbProductVariationMap.entries.single { it.cid.name.normalizedName == COLOR_VARIATION_NAME }) {
                assertThat(valueEntries.mapToSet { it.cid.value }).containsExactly("Red", "Blue")
                assertThat(valueEntries.mapToSet { value -> value.images.singleOrNull()?.url }).containsExactly(
                    "${FAIRE_CDN_BASE_URL}/$COLOR_VARIATION_NAME/Red/2",
                    "${FAIRE_CDN_BASE_URL}/$COLOR_VARIATION_NAME/Blue/2",
                )
            }

            // The shared image row is retained, but its join to this variation value is removed
            for (value in testData.fullEntriesByName.getValue(COLOR_VARIATION_NAME).values) {
                val imageToken = value.images.single().token!!.toToken<IMAGE>()
                assertThat(LayoutImageQueries.existsWithToken(session, imageToken)).isTrue()
                assertThat(imageJoinExists(session, imageToken)).isFalse()
            }
        }

        val updatedColorEntry2 = colorEntry.copy(
            values = colorEntry.values.map { value ->
                value.copy(
                    images = listOf(testSetupHelper.createImage(imagePath = "$COLOR_VARIATION_NAME/${value.value}/3")),
                )
            },
        )
        val productVariationMapUpdate2 = productVariationMapEvent.copy(
            entries = productVariationMapEvent.entries
                .map { entry -> if (entry.name == COLOR_VARIATION_NAME) updatedColorEntry2 else entry },
        )
        eventBus.simulatePublish(productVariationMapUpdate2)
        eventBus.simulatePublish(productVariationMapUpdate2) // should be idempotent

        transactor.callReplicaReadOnly { session ->
            val dbProductVariationMap = singleByProductToken(
                session = session,
                productToken = productVariationMapEvent.productToken,
            )

            with(dbProductVariationMap.entries.single { it.cid.name.normalizedName == COLOR_VARIATION_NAME }) {
                assertThat(valueEntries.mapToSet { it.cid.value }).containsExactly("Red", "Blue")
                assertThat(valueEntries.mapToSet { value -> value.images.singleOrNull()?.url }).containsExactly(
                    "${FAIRE_CDN_BASE_URL}/$COLOR_VARIATION_NAME/Red/3",
                    "${FAIRE_CDN_BASE_URL}/$COLOR_VARIATION_NAME/Blue/3",
                )
            }

            // The shared image row is retained, but its join to this variation value is removed
            for (value in updatedColorEntry1.values) {
                val imageToken = value.images.single().token!!.toToken<IMAGE>()
                assertThat(LayoutImageQueries.existsWithToken(session, imageToken)).isTrue()
                assertThat(imageJoinExists(session, imageToken)).isFalse()
            }
        }
    }

    @Test
    fun `persists entry and value localizable string ids on create and update`() {
        val nameLocalizableStringId = LocalizableStringIdentifier.generate()
        val valueLocalizableStringId = LocalizableStringIdentifier.generate()

        val productVariationMapEvent = testSetupHelper.serviceEventFixture.createProductVariationMap(
            productToken = product.token,
            brandToken = brand.token,
            entries = listOf(
                Entry(
                    name = "Color",
                    type = ProductVariationType.COLOR,
                    nameLocalizableStringId = nameLocalizableStringId,
                    values = listOf(
                        Value(value = "Red", orderIndex = 0, valueLocalizableStringId = valueLocalizableStringId),
                    ),
                ),
            ),
        )

        val originalSourceVersion = transactor.callReplicaReadOnly { session ->
            val dbMap = singleByProductToken(session, product.token)
            assertThat(dbMap.entries.single().nameLocalizableStringId).isEqualTo(nameLocalizableStringId)
            assertThat(dbMap.entries.single().valueEntries.single().valueLocalizableStringId)
                .isEqualTo(valueLocalizableStringId)
            dbMap.sourceVersion
        }

        // productVariationMapEvent.version is left unchanged here (equal to the stored sourceVersion), so
        // this republishes rather than performing a normal version-bumped update.
        val updatedNameLocalizableStringId = LocalizableStringIdentifier.generate()
        val updatedValueLocalizableStringId = LocalizableStringIdentifier.generate()
        val updatedProductVariationMap = productVariationMapEvent.copy(
            entries = listOf(
                Entry(
                    // Same name so this exercises the "update existing entry" path, not delete+recreate.
                    name = "Color",
                    type = ProductVariationType.COLOR,
                    nameLocalizableStringId = updatedNameLocalizableStringId,
                    values = listOf(
                        // Same value so this exercises the "update existing value" path.
                        Value(value = "Red", orderIndex = 0, valueLocalizableStringId = updatedValueLocalizableStringId),
                    ),
                ),
            ),
        )
        assertThat(updatedProductVariationMap.version).isEqualTo(originalSourceVersion)
        eventBus.simulatePublish(updatedProductVariationMap)

        transactor.callReplicaReadOnly { session ->
            val dbMap = singleByProductToken(session, product.token)
            assertThat(dbMap.sourceVersion).isEqualTo(originalSourceVersion)
            val dbEntry = dbMap.entries.single()
            assertThat(dbEntry.nameLocalizableStringId).isEqualTo(updatedNameLocalizableStringId)
            assertThat(dbEntry.valueEntries.single().valueLocalizableStringId).isEqualTo(updatedValueLocalizableStringId)
        }
    }

    @Test
    fun `can update entry with different case name`() {
        // Create initial variation map with lowercase entry name "hole"
        val simpleEntries = listOf(
            SimpleProductVariationMapEntry(
                name = "hole",
                values = listOf("Small", "Medium", "Large"),
            ),
        )
        val productVariationMapEvent = testSetupHelper.createProductVariationMap(
            productToken = product.token,
            brandToken = brand.token,
            entries = simpleEntries,
        )

        // Verify initial entry is created
        transactor.callReplicaReadOnly { session ->
            val dbProductVariationMap = singleByProductToken(session, product.token)
            assertThat(dbProductVariationMap.entries).hasSize(1)
            with(dbProductVariationMap.entries.single()) {
                assertThat(cid.name.normalizedName).isEqualTo("hole")
                assertThat(valueEntries.map { it.cid.value }).containsExactly("Small", "Medium", "Large")
            }
        }

        // Update with uppercase "HOLE" and modified values
        val updatedEntry = Entry(
            name = "HOLE",
            values = listOf(
                Value(value = "XSmall", orderIndex = 0),
                Value(value = "XLarge", orderIndex = 1),
            ),
            type = ProductVariationType.SIZE,
        )
        val updatedProductVariationMap = productVariationMapEvent.copy(
            entries = listOf(updatedEntry),
        )
        eventBus.simulatePublish(updatedProductVariationMap)
        eventBus.simulatePublish(updatedProductVariationMap) // should be idempotent

        // Verify that the existing entry was updated (not duplicated)
        transactor.callReplicaReadOnly { session ->
            val dbProductVariationMap = singleByProductToken(session, product.token)

            // Should still have only one entry, not two
            assertThat(dbProductVariationMap.entries).hasSize(1)

            with(dbProductVariationMap.entries.single()) {
                // Name should be updated to match the event (source of truth)
                // The entry is deleted and recreated with the new name
                assertThat(cid.name.normalizedName).isEqualTo("HOLE")
                assertThat(cid.name).isEqualTo(EntryName("HOLE"))

                // Values should be updated
                assertThat(valueEntries.map { it.cid.value }).containsExactly("XSmall", "XLarge")
                assertThat(valueEntries).isSortedAccordingTo(compareBy { it.orderIndex })

                // Verify child values also have the updated entry name
                assertThat(valueEntries).allSatisfy { valueEntry ->
                    assertThat(valueEntry.cid.productVariationMapEntryName.normalizedName).isEqualTo("HOLE")
                }
            }
        }
    }

    @Test
    fun `orders entries by case-insensitive name like catalogs`() {
        testSetupHelper.createProductVariationMap(
            productToken = product.token,
            brandToken = brand.token,
            entries = listOf("Size", "material", "Stain Color", "color").map { name ->
                SimpleProductVariationMapEntry(name = name, values = listOf("A"))
            },
        )

        transactor.callReplicaReadOnly { session ->
            val dbProductVariationMap = singleByProductToken(session, product.token)
            assertThat(dbProductVariationMap.entries.map { it.cid.name.normalizedName })
                .containsExactly("color", "material", "Size", "Stain Color")
            assertThat(wireAdapter.toWire(dbProductVariationMap).entries.map { it.name })
                .containsExactly("color", "material", "Size", "Stain Color")
        }
    }

    private fun imageJoinExists(session: ReadSession, imageToken: Token<IMAGE>): Boolean {
        return session.createYawnCriteria(DbLayoutProductVariationMapEntryValueImageJoinTable) { image ->
            addIn(image.cid.imageToken, imageToken)
        }.exists()
    }

    private fun singleByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): DbLayoutProductVariationMap {
        return ProductVariationMapQueries.findByProductTokens(session, listOf(productToken)).single()
    }

    private fun createEventAndGetTestData(createWithoutImages: Boolean = false): ProductVariationMapReplicationTestData {
        val colors = listOf(RED_ENTRY_VALUE, "Blue")
        val simpleEntries = listOf(
            SimpleProductVariationMapEntry(
                name = COLOR_VARIATION_NAME,
                values = colors,
                valueImages = if (!createWithoutImages) {
                    colors.map { testSetupHelper.createImage(imagePath = "$COLOR_VARIATION_NAME/$it") }
                } else {
                    listOf()
                },
            ),
            SimpleProductVariationMapEntry(
                name = SIZE_VARIATION_NAME,
                values = listOf("S", "M", "L"),
            ),
            SimpleProductVariationMapEntry(
                name = MATERIAL_ENTRY,
                values = listOf("Silk", "Synthetic"),
            ),
        )
        val productVariationMapEvent = testSetupHelper.createProductVariationMap(
            productToken = product.token,
            brandToken = brand.token,
            entries = simpleEntries,
        )
        val fullEntries = simpleEntries.toFullEntries()

        return ProductVariationMapReplicationTestData(
            productVariationMapEvent = productVariationMapEvent,
            fullEntriesByName = fullEntries.associateBy { it.name },
            fullValuesByName = fullEntries.flatMap { it.values }.associateBy { it.value },
        )
    }
}

private data class ProductVariationMapReplicationTestData(
    val productVariationMapEvent: ProductVariationMapEvent,
    val fullEntriesByName: Map<String, Entry>,
    val fullValuesByName: Map<String, Value>,
)
