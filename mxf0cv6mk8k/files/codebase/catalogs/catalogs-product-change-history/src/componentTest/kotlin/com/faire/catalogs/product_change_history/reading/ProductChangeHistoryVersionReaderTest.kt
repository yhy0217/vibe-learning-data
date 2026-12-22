package com.faire.catalogs.product_change_history.reading

import com.faire.catalogs.CatalogsDatabaseModule
import com.faire.catalogs.inventory.FakeInventoryLocationReader
import com.faire.catalogs.inventory.api.InventoryLocationReader
import com.faire.catalogs.product_change_history.ProductChangeHistoryTestHelper
import com.faire.catalogs.product_change_history.ProductChangeHistoryTestHelper.ChangeEntryParams
import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryPersistenceModule
import com.faire.catalogs.product_change_history.service.reading.ProductChangeHistoryVersionReader
import com.faire.catalogs.product_change_history.service.reading.parsers.FieldValueParserModule
import com.faire.catalogs.product_change_history.settings.CatalogsProductChangeHistorySettings.EXPOSED_PRODUCT_HISTORY_FIELD_CHANGE_TYPES
import com.faire.common.Token
import com.faire.common.TokenType.API_PARTNER
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.Clock
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.TestCockroachDbModule
import com.faire.proto.data.FaireAutomatedUpdateSource
import com.faire.proto.data.InventoryLocation
import com.faire.proto.data.InventoryQuantity
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductFieldChange.ChangeOperation
import com.faire.proto.data.ProductFieldChange.FieldType.LIFECYCLE_STATE
import com.faire.proto.data.ProductFieldChange.FieldType.ON_HAND_INVENTORY
import com.faire.proto.data.ProductFieldChange.FieldType.OPTION_LIFECYCLE_STATE
import com.faire.settings.FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026
import com.faire.settings.SettingsMutator
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.WebConfig
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val CATALOGS_APP_NAME = "catalogs"

private object ProductChangeHistoryVersionReaderTestModule : KAbstractModule() {
    override fun configure() {
        install(
            BaseFaireMiskTestModule(
                serviceName = CATALOGS_APP_NAME,
                webConfig = WebConfig(port = 0),
                installSettings = true,
                installNoopStringTranslator = true,
            ),
        )
        install(TestCockroachDbModule(CATALOGS_APP_NAME))
        install(CatalogsDatabaseModule)
        install(ProductChangeHistoryPersistenceModule)
        install(FieldValueParserModule())
        bind<InventoryLocationReader>().to<FakeInventoryLocationReader>()
        bindSet<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>>()
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class ProductChangeHistoryVersionReaderTest {
    @MiskTestModule
    private val module = ProductChangeHistoryVersionReaderTestModule

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var productChangeHistoryTestHelper: ProductChangeHistoryTestHelper

    @Inject
    private lateinit var productChangeHistoryVersionReader: ProductChangeHistoryVersionReader

    @Inject
    private lateinit var inventoryLocationReader: FakeInventoryLocationReader

    private val brandToken: Token<BRAND> = Token.generate()
    private val productToken: Token<PRODUCT> = Token.generate()

    @Test
    fun `returns empty response when no entries exist for version`() {
        val response = getVersion(versionId = "non-existent-version")

        assertThat(response.changeVersion).isNull()
    }

    @Test
    fun `returns only entries for the specified product`() {
        val otherProductToken = Token.generate<PRODUCT>()

        productChangeHistoryTestHelper.createChangeEntries(
            listOf(
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-1", DRAFT, PUBLISHED, clock.currentDateTime()),
                productChangeHistoryTestHelper.lifecycleStateChange(otherProductToken, "version-1", DRAFT, PUBLISHED, clock.currentDateTime()),
            ),
        )

        val response = getVersion(versionId = "version-1")

        assertThat(response.changeVersion).isNotNull()
        assertThat(response.changeVersion!!.fieldChanges).hasSize(1)
    }

    @Test
    fun `returns only entries for the specified version`() {
        productChangeHistoryTestHelper.createChangeEntries(
            listOf(
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-1", DRAFT, PUBLISHED, clock.currentDateTime()),
                productChangeHistoryTestHelper.lifecycleStateChange(productToken, "version-2", PUBLISHED, UNPUBLISHED, clock.currentDateTime()),
            ),
        )

        val response = getVersion(versionId = "version-1")

        assertThat(response.changeVersion).isNotNull()
        assertThat(response.changeVersion!!.fieldChanges).hasSize(1)
        assertThat(response.changeVersion!!.versionId).isEqualTo("version-1")
    }

    @Test
    fun `correctly transforms lifecycle state field changes`() {
        productChangeHistoryTestHelper.createChangeEntry(
            productToken = productToken,
            versionId = "version-1",
            fieldName = "lifecycleState",
            beforeValue = DRAFT,
            afterValue = PUBLISHED,
        )

        val response = getVersion(versionId = "version-1")

        assertThat(response.changeVersion).isNotNull()
        assertThat(response.changeVersion!!.fieldChanges).hasSize(1)
        val fieldChange = response.changeVersion!!.fieldChanges.first()
        assertThat(fieldChange.fieldType).isEqualTo(LIFECYCLE_STATE)
        assertThat(fieldChange.lifecycleStateChange).isNotNull()
        assertThat(fieldChange.lifecycleStateChange!!.oldValue).isEqualTo(DRAFT)
        assertThat(fieldChange.lifecycleStateChange!!.newValue).isEqualTo(PUBLISHED)
    }

    @Test
    fun `correctly transforms inventory field changes`() {
        productChangeHistoryTestHelper.createChangeEntry(
            productToken = productToken,
            versionId = "version-1",
            fieldName = "onHandInventory",
            fieldType = ON_HAND_INVENTORY,
            beforeValue = InventoryQuantity(type = InventoryQuantity.Type.QUANTITY, quantity = 50L),
            afterValue = InventoryQuantity(type = InventoryQuantity.Type.QUANTITY, quantity = 75L),
        )

        val response = getVersion(versionId = "version-1")

        assertThat(response.changeVersion).isNotNull()
        assertThat(response.changeVersion!!.fieldChanges).hasSize(1)
        val fieldChange = response.changeVersion!!.fieldChanges.first()
        assertThat(fieldChange.fieldType).isEqualTo(ON_HAND_INVENTORY)
        assertThat(fieldChange.inventoryQuantityChange).isNotNull()
        assertThat(fieldChange.inventoryQuantityChange!!.oldValue!!.quantity).isEqualTo(50L)
        assertThat(fieldChange.inventoryQuantityChange!!.newValue!!.quantity).isEqualTo(75L)
    }

    @Test
    fun `changedAt in response is from latest entry`() {
        val baseTime = clock.currentDateTime()
        val earliestTime = baseTime.minusMinutes(5)

        productChangeHistoryTestHelper.createChangeEntries(
            listOf(
                ChangeEntryParams(
                    productToken = productToken,
                    versionId = "version-1",
                    fieldName = "lifecycleState",
                    beforeValue = DRAFT,
                    afterValue = PUBLISHED,
                    changedAt = baseTime,
                ),
                ChangeEntryParams(
                    productToken = productToken,
                    versionId = "version-1",
                    fieldName = "lifecycleState",
                    beforeValue = PUBLISHED,
                    afterValue = UNPUBLISHED,
                    changedAt = earliestTime,
                ),
            ),
        )

        val response = getVersion(versionId = "version-1")

        assertThat(response.changeVersion).isNotNull()
        assertThat(response.changeVersion!!.changedAt).isEqualTo(baseTime.millis)
    }

    @Test
    fun `includes product option details when change is at option level`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val optionName = "Large / Red"

        productChangeHistoryTestHelper.createChangeEntry(
            productToken = productToken,
            versionId = "version-1",
            fieldName = "lifecycleState",
            beforeValue = PUBLISHED,
            afterValue = UNPUBLISHED,
            productOptionToken = optionToken,
            productOptionName = optionName,
        )

        val response = getVersion(versionId = "version-1")

        assertThat(response.changeVersion).isNotNull()
        assertThat(response.changeVersion!!.fieldChanges).hasSize(1)
        val fieldChange = response.changeVersion!!.fieldChanges.first()
        assertThat(fieldChange.optionDetails).isNotNull()
        assertThat(fieldChange.optionDetails!!.optionToken).isEqualTo(optionToken.id)
        assertThat(fieldChange.optionDetails!!.displayName).isEqualTo(optionName)
    }

    @Test
    fun `populates ADDED, MODIFIED, and REMOVED change operations`() {
        productChangeHistoryTestHelper.createChangeEntries(
            listOf(
                ChangeEntryParams(
                    productToken = productToken,
                    versionId = "version-1",
                    fieldName = "lifecycleState",
                    beforeValue = PUBLISHED,
                    afterValue = UNPUBLISHED,
                    changedAt = clock.currentDateTime(),
                    changeOperation = ChangeOperation.ADDED,
                ),
                ChangeEntryParams(
                    productToken = productToken,
                    versionId = "version-1",
                    fieldName = "lifecycleState",
                    beforeValue = DRAFT,
                    afterValue = PUBLISHED,
                    changedAt = clock.currentDateTime(),
                    changeOperation = ChangeOperation.MODIFIED,
                ),
                ChangeEntryParams(
                    productToken = productToken,
                    versionId = "version-1",
                    fieldName = "lifecycleState",
                    beforeValue = PUBLISHED,
                    afterValue = UNPUBLISHED,
                    changedAt = clock.currentDateTime(),
                    entityIdentifier = "entity-456",
                    changeOperation = ChangeOperation.REMOVED,
                ),
            ),
        )

        val response = getVersion(versionId = "version-1")

        assertThat(response.changeVersion).isNotNull()
        assertThat(response.changeVersion!!.fieldChanges).hasSize(3)

        val operations = response.changeVersion!!.fieldChanges.map { it.operation }
        assertThat(operations).contains(
            ChangeOperation.ADDED,
            ChangeOperation.MODIFIED,
            ChangeOperation.REMOVED,
        )
    }

    @Test
    fun `sorts field changes with product-level changes first, then grouped by option, then by field type`() {
        val optionTokenA = Token.generate<PRODUCT_OPTION>()
        val optionTokenB = Token.generate<PRODUCT_OPTION>()

        productChangeHistoryTestHelper.createChangeEntries(
            listOf(
                // Option B: on hand inventory (lower sort priority than named lifecycle state)
                ChangeEntryParams(
                    productToken = productToken,
                    versionId = "version-1",
                    fieldName = "onHandInventory",
                    fieldType = ON_HAND_INVENTORY,
                    beforeValue = InventoryQuantity(type = InventoryQuantity.Type.QUANTITY, quantity = 50L),
                    afterValue = InventoryQuantity(type = InventoryQuantity.Type.QUANTITY, quantity = 60L),
                    changedAt = clock.currentDateTime(),
                    productOptionToken = optionTokenB,
                    productOptionName = "Option B",
                ),
                // Option A: named option lifecycle state change
                ChangeEntryParams(
                    productToken = productToken,
                    versionId = "version-1",
                    fieldName = "lifecycleState",
                    fieldType = OPTION_LIFECYCLE_STATE,
                    beforeValue = DRAFT,
                    afterValue = PUBLISHED,
                    changedAt = clock.currentDateTime(),
                    productOptionToken = optionTokenA,
                    productOptionName = "Option A",
                ),
                // Product-level lifecycle state (should be 1st - product-level change)
                ChangeEntryParams(
                    productToken = productToken,
                    versionId = "version-1",
                    fieldName = "lifecycleState",
                    fieldType = LIFECYCLE_STATE,
                    beforeValue = DRAFT,
                    afterValue = PUBLISHED,
                    changedAt = clock.currentDateTime(),
                ),
                // Option B: named option lifecycle state change
                ChangeEntryParams(
                    productToken = productToken,
                    versionId = "version-1",
                    fieldName = "lifecycleState",
                    fieldType = OPTION_LIFECYCLE_STATE,
                    beforeValue = PUBLISHED,
                    afterValue = UNPUBLISHED,
                    changedAt = clock.currentDateTime(),
                    productOptionToken = optionTokenB,
                    productOptionName = "Option B",
                ),
                // Option A: on hand inventory
                ChangeEntryParams(
                    productToken = productToken,
                    versionId = "version-1",
                    fieldName = "onHandInventory",
                    fieldType = ON_HAND_INVENTORY,
                    beforeValue = InventoryQuantity(type = InventoryQuantity.Type.QUANTITY, quantity = 10L),
                    afterValue = InventoryQuantity(type = InventoryQuantity.Type.QUANTITY, quantity = 20L),
                    changedAt = clock.currentDateTime(),
                    productOptionToken = optionTokenA,
                    productOptionName = "Option A",
                ),
            ),
        )

        val response = getVersion(versionId = "version-1")

        assertThat(response.changeVersion).isNotNull()
        assertThat(response.changeVersion!!.fieldChanges).hasSize(5)

        val fieldChanges = response.changeVersion!!.fieldChanges

        // Verify product-level change appears first
        assertThat(fieldChanges[0].fieldType).isEqualTo(LIFECYCLE_STATE)
        assertThat(fieldChanges[0].optionDetails).isNull()

        val firstOptionToken = fieldChanges[1].optionDetails?.optionToken
        val secondOptionToken = fieldChanges[3].optionDetails?.optionToken
        assertThat(firstOptionToken).isNotEqualTo(secondOptionToken)

        // Verify option level changes are after product level changes, and grouped by option.
        if (firstOptionToken == optionTokenA.id) {
            // Option A changes
            assertThat(fieldChanges[1].fieldType).isEqualTo(OPTION_LIFECYCLE_STATE)
            assertThat(fieldChanges[1].optionDetails?.optionToken).isEqualTo(optionTokenA.id)
            assertThat(fieldChanges[2].fieldType).isEqualTo(ON_HAND_INVENTORY)
            assertThat(fieldChanges[2].optionDetails?.optionToken).isEqualTo(optionTokenA.id)
            // Option B changes
            assertThat(fieldChanges[3].fieldType).isEqualTo(OPTION_LIFECYCLE_STATE)
            assertThat(fieldChanges[3].optionDetails?.optionToken).isEqualTo(optionTokenB.id)
            assertThat(fieldChanges[4].fieldType).isEqualTo(ON_HAND_INVENTORY)
            assertThat(fieldChanges[4].optionDetails?.optionToken).isEqualTo(optionTokenB.id)
        } else {
            // Option B changes
            assertThat(fieldChanges[1].fieldType).isEqualTo(OPTION_LIFECYCLE_STATE)
            assertThat(fieldChanges[1].optionDetails?.optionToken).isEqualTo(optionTokenB.id)
            assertThat(fieldChanges[2].fieldType).isEqualTo(ON_HAND_INVENTORY)
            assertThat(fieldChanges[2].optionDetails?.optionToken).isEqualTo(optionTokenB.id)
            // Option A changes
            assertThat(fieldChanges[3].fieldType).isEqualTo(OPTION_LIFECYCLE_STATE)
            assertThat(fieldChanges[3].optionDetails?.optionToken).isEqualTo(optionTokenA.id)
            assertThat(fieldChanges[4].fieldType).isEqualTo(ON_HAND_INVENTORY)
            assertThat(fieldChanges[4].optionDetails?.optionToken).isEqualTo(optionTokenA.id)
        }
    }

    @Test
    fun `can be multiple change entries for a given field type in the same version`() {
        productChangeHistoryTestHelper.createChangeEntries(
            listOf(
                ChangeEntryParams(
                    productToken = productToken,
                    versionId = "version-1",
                    fieldName = "onHandInventory",
                    fieldType = ON_HAND_INVENTORY,
                    beforeValue = InventoryQuantity(type = InventoryQuantity.Type.QUANTITY, quantity = 10L),
                    afterValue = InventoryQuantity(type = InventoryQuantity.Type.QUANTITY, quantity = 20L),
                    changedAt = clock.currentDateTime(),
                    productOptionToken = Token.generate<PRODUCT_OPTION>(),
                    productOptionName = "Test Option",
                ),
                ChangeEntryParams(
                    productToken = productToken,
                    versionId = "version-1",
                    fieldName = "onHandInventory",
                    fieldType = ON_HAND_INVENTORY,
                    beforeValue = InventoryQuantity(type = InventoryQuantity.Type.QUANTITY, quantity = 10L),
                    afterValue = InventoryQuantity(type = InventoryQuantity.Type.QUANTITY, quantity = 20L),
                    changedAt = clock.currentDateTime(),
                    productOptionToken = Token.generate<PRODUCT_OPTION>(),
                    productOptionName = "Test Option 2",
                ),
                ChangeEntryParams(
                    productToken = productToken,
                    versionId = "version-1",
                    fieldName = "onHandInventory",
                    fieldType = ON_HAND_INVENTORY,
                    beforeValue = InventoryQuantity(type = InventoryQuantity.Type.QUANTITY, quantity = 10L),
                    afterValue = InventoryQuantity(type = InventoryQuantity.Type.QUANTITY, quantity = 20L),
                    changedAt = clock.currentDateTime(),
                    productOptionToken = Token.generate<PRODUCT_OPTION>(),
                    productOptionName = "Test Option 3",
                ),
            ),
        )

        val response = getVersion(versionId = "version-1")

        assertThat(response.changeVersion).isNotNull()
        assertThat(response.changeVersion!!.fieldChanges).hasSize(3)
        assertThat(response.changeVersion!!.fieldChanges.map { it.fieldType }).containsExactly(
            ON_HAND_INVENTORY,
            ON_HAND_INVENTORY,
            ON_HAND_INVENTORY,
        )
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `filters out fields that fail to parse`() {
        productChangeHistoryTestHelper.createChangeEntries(
            listOf(
                // Field with invalid value (will fail to parse)
                ChangeEntryParams(
                    productToken = productToken,
                    versionId = "version-1",
                    fieldName = "lifecycleState",
                    beforeValue = "INVALID_STATE",
                    afterValue = UNPUBLISHED,
                    changedAt = clock.currentDateTime(),
                ),
                // Valid field
                ChangeEntryParams(
                    productToken = productToken,
                    versionId = "version-1",
                    fieldName = "lifecycleState",
                    beforeValue = UNPUBLISHED,
                    afterValue = PUBLISHED,
                    changedAt = clock.currentDateTime(),
                ),
            ),
        )

        val response = getVersion(versionId = "version-1")

        assertThat(response.changeVersion).isNotNull()
        // Should only return the supported field change
        assertThat(response.changeVersion!!.fieldChanges).hasSize(1)
        assertThat(response.changeVersion!!.fieldChanges.first().fieldType).isEqualTo(LIFECYCLE_STATE)

        assertThat(
            TestErrorAppender.takeLastMessageContaining(
                "Failed to parse field change: Invalid lifecycle state value:",
            ),
        ).isNotNull()
    }

    @Test
    fun `populates actor field with API partner when change is made by API partner`() {
        val apiPartnerToken = Token.generate<API_PARTNER>()

        productChangeHistoryTestHelper.createChangeEntry(
            productToken = productToken,
            versionId = "version-1",
            fieldName = "lifecycleState",
            beforeValue = DRAFT,
            afterValue = PUBLISHED,
            changeUserToken = null,
            changeApiPartnerToken = apiPartnerToken,
        )

        val response = getVersion(versionId = "version-1")

        assertThat(response.changeVersion).isNotNull()
        assertThat(response.changeVersion!!.actor).isNotNull()
        assertThat(response.changeVersion!!.actor!!.apiPartnerReference!!.token).isEqualTo(apiPartnerToken.id)
    }

    @Test
    fun `populates actor field with Shopify automated source when change is from Shopify import`() {
        productChangeHistoryTestHelper.createChangeEntry(
            productToken = productToken,
            versionId = "version-1",
            fieldName = "lifecycleState",
            beforeValue = DRAFT,
            afterValue = PUBLISHED,
            changeUserToken = null,
            changeSource = Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
        )

        val response = getVersion(versionId = "version-1")

        assertThat(response.changeVersion).isNotNull()
        assertThat(response.changeVersion!!.actor).isNotNull()
        with(response.changeVersion!!.actor!!) {
            assertThat(user).isNull()
            assertThat(apiPartnerReference).isNull()
            assertThat(faireAutomatedUpdateSource!!.type).isEqualTo(FaireAutomatedUpdateSource.AutomatedUpdateSourceType.SHOPIFY)
        }
    }

    @Test
    fun `filters out lifecycle state changes on default product options`() {
        val defaultOptionToken = Token.generate<PRODUCT_OPTION>()

        productChangeHistoryTestHelper.createChangeEntries(
            listOf(
                ChangeEntryParams(
                    productToken = productToken,
                    versionId = "version-1",
                    fieldName = "lifecycleState",
                    fieldType = OPTION_LIFECYCLE_STATE,
                    beforeValue = DRAFT,
                    afterValue = PUBLISHED,
                    changedAt = clock.currentDateTime(),
                    productOptionToken = defaultOptionToken,
                    productOptionName = null, // Default option - should be filtered
                ),
            ),
        )

        val response = getVersion(versionId = "version-1")

        // Should return empty because default option lifecycle changes are filtered
        assertThat(response.changeVersion).isNotNull()
        assertThat(response.changeVersion!!.fieldChanges).isEmpty()
    }

    @Test
    fun `includes lifecycle state changes on named product options`() {
        val namedOptionToken = Token.generate<PRODUCT_OPTION>()

        productChangeHistoryTestHelper.createChangeEntries(
            listOf(
                ChangeEntryParams(
                    productToken = productToken,
                    versionId = "version-2",
                    fieldName = "lifecycleState",
                    fieldType = OPTION_LIFECYCLE_STATE,
                    beforeValue = DRAFT,
                    afterValue = PUBLISHED,
                    changedAt = clock.currentDateTime(),
                    productOptionToken = namedOptionToken,
                    productOptionName = "Size: Large", // Named option - should be included
                ),
            ),
        )

        val response = getVersion(versionId = "version-2")

        assertThat(response.changeVersion).isNotNull()
        assertThat(response.changeVersion!!.fieldChanges).hasSize(1)
        val fieldChange = response.changeVersion!!.fieldChanges.first()
        assertThat(fieldChange.fieldType).isEqualTo(OPTION_LIFECYCLE_STATE)
        assertThat(fieldChange.lifecycleStateChange!!.oldValue).isEqualTo(DRAFT)
        assertThat(fieldChange.lifecycleStateChange!!.newValue).isEqualTo(PUBLISHED)
        assertThat(fieldChange.optionDetails!!.displayName).isEqualTo("Size: Large")
    }

    @Test
    fun `filters out field types not in exposed set`() {
        settingsMutator.writeSingleValue(EXPOSED_PRODUCT_HISTORY_FIELD_CHANGE_TYPES, setOf(LIFECYCLE_STATE))

        productChangeHistoryTestHelper.createChangeEntries(
            listOf(
                ChangeEntryParams(
                    productToken = productToken,
                    versionId = "version-filter-1",
                    fieldName = "lifecycleState",
                    fieldType = LIFECYCLE_STATE,
                    beforeValue = DRAFT,
                    afterValue = PUBLISHED,
                    changedAt = clock.currentDateTime(),
                ),
                ChangeEntryParams(
                    productToken = productToken,
                    versionId = "version-filter-1",
                    fieldName = "onHandInventory",
                    fieldType = ON_HAND_INVENTORY,
                    beforeValue = InventoryQuantity(type = InventoryQuantity.Type.QUANTITY, quantity = 50L),
                    afterValue = InventoryQuantity(type = InventoryQuantity.Type.QUANTITY, quantity = 75L),
                    changedAt = clock.currentDateTime(),
                ),
            ),
        )

        val response = getVersion(versionId = "version-filter-1")

        assertThat(response.changeVersion).isNotNull()
        // Only LIFECYCLE_STATE should be included (ON_HAND_INVENTORY is filtered out)
        assertThat(response.changeVersion!!.fieldChanges).hasSize(1)
        assertThat(response.changeVersion!!.fieldChanges.first().fieldType).isEqualTo(LIFECYCLE_STATE)
    }

    @Test
    fun `when all changes are on disabled field types, change version is empty`() {
        settingsMutator.writeSingleValue(
            setting = EXPOSED_PRODUCT_HISTORY_FIELD_CHANGE_TYPES,
            value = setOf(ON_HAND_INVENTORY),
        )

        productChangeHistoryTestHelper.createChangeEntries(
            listOf(
                ChangeEntryParams(
                    productToken = productToken,
                    versionId = "version-filter-2",
                    fieldName = "lifecycleState",
                    fieldType = LIFECYCLE_STATE,
                    beforeValue = DRAFT,
                    afterValue = PUBLISHED,
                    changedAt = clock.currentDateTime(),
                ),
            ),
        )

        val response = getVersion(versionId = "version-filter-2")

        assertThat(response.changeVersion).isNull()
    }

    @Test
    fun `resolves inventory location of on-hand changes when multi-location is enabled`() {
        val brandLocation = inventoryLocation(InventoryLocation.ManagedBy.BRAND)
        val faireLocation = inventoryLocation(InventoryLocation.ManagedBy.FAIRE)
        inventoryLocationReader.setLocations(brandToken, listOf(brandLocation, faireLocation))
        productChangeHistoryTestHelper.createChangeEntries(
            listOf(
                productChangeHistoryTestHelper.inventoryChange(
                    productToken = productToken,
                    versionId = "version-location",
                    from = 10L,
                    to = 20L,
                    changedAt = clock.currentDateTime(),
                ).copy(inventoryLocationToken = faireLocation.inventoryLocationToken!!.toToken<INVENTORY_LOCATION>()),
                productChangeHistoryTestHelper.inventoryChange(
                    productToken = productToken,
                    versionId = "version-location",
                    from = 10L,
                    to = 30L,
                    changedAt = clock.currentDateTime(),
                ),
                productChangeHistoryTestHelper.inventoryChange(
                    productToken = productToken,
                    versionId = "version-location",
                    from = 10L,
                    to = 40L,
                    changedAt = clock.currentDateTime(),
                ).copy(inventoryLocationToken = Token.generate<INVENTORY_LOCATION>()),
                productChangeHistoryTestHelper.lifecycleStateChange(
                    productToken = productToken,
                    versionId = "version-location",
                    from = DRAFT,
                    to = PUBLISHED,
                    changedAt = clock.currentDateTime(),
                ),
            ),
        )

        settingsMutator.writeSingleValue(ENABLE_FBF_MULTI_LOCATION_261026, false, brandToken.id)
        assertThat(getVersion(versionId = "version-location").changeVersion!!.fieldChanges.map { it.inventoryLocation })
            .containsOnlyNulls()

        settingsMutator.writeSingleValue(ENABLE_FBF_MULTI_LOCATION_261026, true, brandToken.id)
        val locationsByFieldChange = getVersion(versionId = "version-location").changeVersion!!.fieldChanges
            .associate { it.inventoryQuantityChange?.newValue?.quantity to it.inventoryLocation?.managedBy }
        assertThat(locationsByFieldChange).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                20L to InventoryLocation.ManagedBy.FAIRE,
                30L to InventoryLocation.ManagedBy.BRAND,
                40L to null,
                null to null,
            ),
        )
    }

    private fun inventoryLocation(managedBy: InventoryLocation.ManagedBy): InventoryLocation {
        return InventoryLocation(
            inventoryLocationToken = Token.generate<INVENTORY_LOCATION>().id,
            managedBy = managedBy,
        )
    }

    private fun getVersion(versionId: String) = productChangeHistoryVersionReader.getProductChangeHistoryVersion(
        brandToken = brandToken,
        productToken = productToken,
        versionId = versionId,
    )
}
