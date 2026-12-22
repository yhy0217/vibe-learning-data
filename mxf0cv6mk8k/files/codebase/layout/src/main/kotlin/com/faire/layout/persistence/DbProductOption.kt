package com.faire.layout.persistence

import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.ProductOptionEvent.ProductVariation
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbReplicatedEntity
import com.faire.entity_version.child_entity.ExecuteParentUpdateOutOfBand
import com.faire.persistence.DbEntity
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutProductOption
import com.faire.proto.data.Product.BrandAvailability
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.State
import com.faire.proto.data.ProductOption
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.BatchSize
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.JoinTable
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version
import com.faire.proto.data.ProductVariation as ProtoProductVariation

@YawnEntity
@Entity
@Table(name = "product_options")
@BatchSize(size = 100)
@ExecuteParentUpdateOutOfBand
internal class DbProductOption :
    DbExposedEntity<PRODUCT_OPTION>,
    DbReplicatedEntity<ProductOptionEvent>,
    SerializableForHibernateBugHHH7668,
    Wireable<LayoutProductOption> {
    @Transient
    override val id: Id<DbProductOption> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT_OPTION>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    override fun parentEntities(): List<DbEntity>? {
        return listOfNotNull(product)
    }

    override fun getParentEntities(session: ReadSession): List<DbEntity> {
        if (product != null) return listOf(product!!)
        val resolved = ProductsQueries.singleOrNullByTokenForUpdate(session, productToken)
            ?: throw IllegalStateException("Parent DbProduct $productToken not found for DbProductOption $token")
        return listOf(resolved)
    }

    @Column(name = "product_token", updatable = false, nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_token", referencedColumnName = "token", insertable = false, updatable = false)
    @NotFound(action = NotFoundAction.IGNORE)
    private var product: DbProduct? = null

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var lifecycleState: LifecycleState
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var state: State
        protected set

    @Column
    var brandCode: String? = null

    @Column
    @Enumerated(EnumType.STRING)
    var orderabilityType: ProductOption.OrderabilityType? = null

    @Column
    var expectedShipDate: DateTime? = null

    @Column
    var expectedShipWindowDays: Int? = null

    @OneToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "product_option_images",
        joinColumns = [JoinColumn(name = "product_option_token", referencedColumnName = "token")],
        inverseJoinColumns = [JoinColumn(name = "image_token")],
    )
    var images = mutableSetOf<DbLayoutImage>()

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "product_option_token",
        referencedColumnName = "token",
        insertable = true,
        updatable = false,
    )
    val variations = mutableListOf<DbLayoutProductOptionVariation>()

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "productOptionToken",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    var productOptionInventoryUnits = mutableListOf<DbProductOptionInventoryUnit>()
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "product_option_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
        nullable = false, // Don't let hibernate try to null out `product_option_token` on delete.
    )
    var prices = mutableListOf<DbProductOptionPrice>()

    @Column
    var soldInPrePacks: Boolean? = null

    @Column
    @Enumerated(EnumType.STRING)
    var massUnit: MassUnit? = null
        protected set

    @Column
    var weight: Double? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var distanceUnit: DistanceUnit? = null
        protected set

    @Column
    var length: Double? = null
        protected set

    @Column
    var width: Double? = null
        protected set

    @Column
    var height: Double? = null
        protected set

    @Column
    var name: String? = null
        protected set

    @Column
    var hasTesters: Boolean? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var brandAvailability: BrandAvailability? = null
        protected set

    @Column
    var gtin: String? = null
        protected set

    @Column
    var tariffCode: String? = null
        protected set

    @Column
    var hasCaseMeasurements: Boolean? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var caseMassUnit: MassUnit? = null
        protected set

    @Column
    var caseWeight: Double? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var caseDistanceUnit: DistanceUnit? = null
        protected set

    @Column
    var caseLength: Double? = null
        protected set

    @Column
    var caseWidth: Double? = null
        protected set

    @Column
    var caseHeight: Double? = null
        protected set

    @Column
    var stopSellingAt: DateTime? = null
        protected set

    @Column
    var backorderedUntilDate: DateTime? = null
        protected set

    @Column
    var createdAt: DateTime? = null
        protected set

    @Column
    var idempotenceToken: String? = null
        protected set

    /**
     * Replicated from the monolith-owned `physical_measurements` table, flattened onto the option.
     *
     * Deliberately non-null. The monolith keeps measurements in a separate table so a row can eventually be shared
     * across options, but it creates that row unconditionally in `initialize` and maps it with a non-optional
     * `@OneToOne`, so `ProductOption.measurements` is *always* present there with individually nullable values.
     * Consumers rely on that: both
     * `DimensionsAndWeightInfoSectionProducer`'s `option.measurements ?: return listOf()` and
     * `ProductMetafieldsProducer`'s `option.measurements?.let { dimensionIsSet(it) } ?: false` would take their
     * absent branch — silently dropping a section and disabling metafield filtering — if Layout returned null here.
     * Flattening reproduces the monolith's shape exactly, since "row always exists, values nullable" and "columns
     * always present, values nullable" are the same thing.
     */
    val measurements: Measurements
        get() = Measurements(
            massUnit = massUnit,
            weight = weight,
            distanceUnit = distanceUnit,
            length = length,
            width = width,
            height = height,
        )

    val caseMeasurements: Measurements?
        get() = if (hasCaseMeasurements == true) {
            Measurements(
                massUnit = caseMassUnit,
                weight = caseWeight,
                distanceUnit = caseDistanceUnit,
                length = caseLength,
                width = caseWidth,
                height = caseHeight,
            )
        } else {
            null
        }

    override fun toWire(wireAdapter: WireAdapter): LayoutProductOption {
        return LayoutProductOption(
            brandToken = product?.brandToken?.id,
            token = token.id,
            state = state,
            lifecycleState = lifecycleState,
            productToken = productToken.id,
            brandCode = brandCode,
            images = images.sorted().map { wireAdapter.toWire(it) },
            type = ProductOption.Type.REGULAR,
            version = version,
            orderabilityType = orderabilityType,
            expectedShipDate = expectedShipDate?.millis,
            expectedShipWindowDays = expectedShipWindowDays?.toLong(),
            variations = variations.map { wireAdapter.toWire(it) },
            prices = prices.map { wireAdapter.toWire(it) },
            soldInPrePacks = soldInPrePacks,
            measurements = measurements,
            name = name,
            hasTesters = hasTesters,
            brandAvailability = brandAvailability,
            gtin = gtin,
            tariffCode = tariffCode,
            caseMeasurements = caseMeasurements,
            stopSellingAt = stopSellingAt?.millis,
            idempotenceToken = idempotenceToken,
            backorderedUntilDate = backorderedUntilDate?.millis,
        )
    }

    /**
     * Syncs the entity with the event data.
     * IMPORTANT: When adding new fields to this method, also update hasRelevantChanges() to include the new field.
     */
    override fun sync(event: ProductOptionEvent) {
        productToken = event.productToken
        lifecycleState = event.lifecycleState
        state = event.state
        brandCode = event.brandCode
        orderabilityType = event.orderabilityType
        expectedShipDate = event.expectedShipDate
        expectedShipWindowDays = event.expectedShipWindowDays
        soldInPrePacks = event.soldInPrePacks
        name = event.name
        hasTesters = event.hasTesters == true
        brandAvailability = event.brandAvailability
        gtin = event.globalTradeItemNumber?.code
        tariffCode = event.tariffCode
        sourceVersion = event.version
        syncMeasurements(event)
        syncCaseMeasurements(event)
        syncCatalogSyncFields(event)
    }

    override fun syncChildEntities(
        session: WriteSession,
        event: ProductOptionEvent,
    ) {
        // Prepare all the data we need upfront to reduce database queries
        val productToken = this.productToken
        val dbProduct = if (event.productVariations.isNotEmpty()) {
            ProductsQueries.findByToken(session, productToken)
        } else {
            null
        }

        // Process prices
        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = prices,
            createsAndUpdates = event.prices,
            getUniqueIdentifierFromInput = { priceEvent -> priceEvent.toPricingGeoKey() },
            getUniqueIdentifierFromDbEntity = { dbPrice -> dbPrice.geoKey },
            createDbEntity = { priceEvent -> DbProductOptionPrice.Factory.create(session, priceEvent, this) },
            updateDbEntity = { dbPrice, priceEvent ->
                dbPrice.sync(priceEvent)
                session.update(dbPrice)
            },
            deleteDbEntity = { session.delete(it) },
        )

        if (hasImageChanges(event.images)) {
            syncOptionImages(session, event.images)
        }

        // Process variations with the pre-fetched product
        syncVariations(session, event.productVariations.toSet(), dbProduct)

        // We need this for wire cache bump version get affected before saving child entities
        session.flush()
    }

    override fun initialize(session: WriteSession, event: ProductOptionEvent) {
        token = event.token
    }

    /**
     * Checks if the event contains changes to fields that we care about.
     * Ignores sourceVersion as it changes on every event but doesn't represent meaningful data changes.
     * This is used to skip unnecessary database updates when event data hasn't actually changed.
     *
     * IMPORTANT: This method must be kept in sync with sync() and syncChildEntities().
     * When adding new fields to those methods, also add them here.
     * Each field synced in sync() should have a corresponding comparison here.
     * Each child entity synced in syncChildEntities() should be checked via helper methods.
     */
    internal fun hasRelevantChanges(event: ProductOptionEvent): Boolean {
        // Compare main fields synced in sync() method
        if (productToken != event.productToken ||
            lifecycleState != event.lifecycleState ||
            state != event.state ||
            brandCode != event.brandCode ||
            orderabilityType != event.orderabilityType ||
            expectedShipDate != event.expectedShipDate ||
            expectedShipWindowDays != event.expectedShipWindowDays ||
            soldInPrePacks != event.soldInPrePacks ||
            hasDescriptiveFieldChanges(event)
        ) {
            return true
        }

        // Compare child entities that are synced in syncChildEntities()
        return hasPriceChanges(event.prices) ||
            hasImageChanges(event.images) ||
            hasVariationChanges(event.productVariations)
    }

    private fun hasDescriptiveFieldChanges(event: ProductOptionEvent): Boolean {
        return name != event.name ||
            hasTesters != (event.hasTesters == true) ||
            brandAvailability != event.brandAvailability ||
            gtin != event.globalTradeItemNumber?.code ||
            tariffCode != event.tariffCode ||
            hasMeasurementChanges(event) ||
            caseMeasurements != event.caseMeasurements ||
            hasCatalogSyncFieldChanges(event)
    }

    /**
     * Reads the event's top-level field, not the `extraDataForCatalogSync` copy that `DbBackendProductOption.sync`
     * still uses. That copy is documented as being for the catalogs service alone — non-catalogs consumers are told
     * to use the promoted top-level field — and it is slated for deletion. The carts replica reads the top-level
     * field for the same reason, so this keeps the two replicas consistent.
     */
    private fun syncMeasurements(event: ProductOptionEvent) {
        val source = event.physicalMeasurements ?: return

        massUnit = source.massUnit
        weight = source.weight
        distanceUnit = source.distanceUnit
        length = source.length
        width = source.width
        height = source.height
    }

    /**
     * Measurements have to be compared as well as synced, because a change confined to them would otherwise be
     * skipped entirely and leave the replica stale: nothing else in [sync] would report a difference.
     */
    private fun hasMeasurementChanges(event: ProductOptionEvent): Boolean {
        val source = event.physicalMeasurements ?: return false

        return massUnit != source.massUnit ||
            weight != source.weight ||
            distanceUnit != source.distanceUnit ||
            length != source.length ||
            width != source.width ||
            height != source.height
    }

    private fun syncCaseMeasurements(event: ProductOptionEvent) {
        val source = event.caseMeasurements

        hasCaseMeasurements = source != null
        caseMassUnit = source?.massUnit
        caseWeight = source?.weight
        caseDistanceUnit = source?.distanceUnit
        caseLength = source?.length
        caseWidth = source?.width
        caseHeight = source?.height
    }

    private fun syncCatalogSyncFields(event: ProductOptionEvent) {
        val source = event.extraDataForCatalogSync ?: return

        createdAt = source.createdAt.withMillisOfSecond(0)
        stopSellingAt = source.stopSellingAt?.withMillisOfSecond(0)
        idempotenceToken = source.idempotenceToken
        backorderedUntilDate = source.backorderedUntilDate?.withMillisOfSecond(0)
    }

    private fun hasCatalogSyncFieldChanges(event: ProductOptionEvent): Boolean {
        val source = event.extraDataForCatalogSync ?: return false

        return createdAt?.millis != source.createdAt.withMillisOfSecond(0).millis ||
            stopSellingAt?.millis != source.stopSellingAt?.withMillisOfSecond(0)?.millis ||
            idempotenceToken != source.idempotenceToken ||
            backorderedUntilDate?.millis != source.backorderedUntilDate?.withMillisOfSecond(0)?.millis
    }

    private fun hasPriceChanges(eventPrices: List<ProductOption.Price>): Boolean {
        // First check if the number of prices changed
        if (prices.size != eventPrices.size) return true

        // Then check if any existing prices have changed content
        val pricesByGeoKey = prices.associateBy { it.geoKey }
        return eventPrices.any { eventPrice ->
            val dbPrice = pricesByGeoKey[eventPrice.toPricingGeoKey()]
            dbPrice == null || dbPrice.hasRelevantChanges(eventPrice)
        }
    }

    private fun syncOptionImages(session: WriteSession, eventImages: List<Image>) {
        val desiredImages = eventImages.asSequence()
            .filter { it.token != null }
            .associateBy { it.token!!.toToken<TokenType.IMAGE>() }
        val currentImagesByToken = images.associateBy { it.token }

        if (currentImagesByToken.keys == desiredImages.keys) {
            for ((token, image) in desiredImages) {
                val dbImage = currentImagesByToken.getValue(token)
                if (dbImage.hasRelevantChanges(image)) {
                    dbImage.sync(image)
                    session.update(dbImage)
                }
            }
            return
        }

        val imagesToRemove = currentImagesByToken.filterKeys { it !in desiredImages.keys }
        for (dbImage in imagesToRemove.values) {
            images.remove(dbImage)
        }
        if (imagesToRemove.isNotEmpty()) {
            session.flush()
        }

        for ((token, image) in desiredImages) {
            val dbImage = currentImagesByToken[token]
            if (dbImage != null) {
                if (dbImage.hasRelevantChanges(image)) {
                    dbImage.sync(image)
                    session.update(dbImage)
                }
            } else {
                val existingTokens = images.mapToSet { it.token }
                images.addAll(
                    DbLayoutImage.syncImages(session, images, setOf(image))
                        .filter { it.token !in existingTokens },
                )
            }
        }
    }

    private fun hasImageChanges(eventImages: List<Image>): Boolean {
        // First check if the set of image tokens has changed (additions/removals)
        val currentImageTokens = images.mapToSet { it.token }
        val eventImageTokens = eventImages.mapNotNullToSet { it.token?.toToken<TokenType.IMAGE>() }
        if (currentImageTokens != eventImageTokens) {
            return true
        }

        // Then check if any existing images have changed content
        val imagesByToken = images.associateBy { it.token }
        return eventImages.any { eventImage ->
            val token = eventImage.token?.toToken<TokenType.IMAGE>()
            val dbImage = token?.let { imagesByToken[it] }
            dbImage != null && dbImage.hasRelevantChanges(eventImage)
        }
    }

    private fun hasVariationChanges(eventVariations: List<ProductVariation>): Boolean {
        // First check if the set of variation keys has changed (additions/removals)
        val currentVariationNames = variations.mapToSet { it.cid.name }
        val eventVariationNames = eventVariations.mapToSet { it.name }
        if (currentVariationNames != eventVariationNames) {
            return true
        }

        // Then check if any existing variations have changed content
        val variationsByName = variations.associateBy { it.cid.name }
        return eventVariations.any { eventVariation ->
            val dbVariation = variationsByName[eventVariation.name]
            // Convert event variation to proto variation for comparison
            val protoVariation = ProtoProductVariation(eventVariation.name, eventVariation.value)
            dbVariation != null && dbVariation.hasRelevantChanges(protoVariation)
        }
    }

    private fun syncVariations(
        session: WriteSession,
        eventVariations: Set<ProductVariation>,
        dbProduct: DbProduct?,
    ) {
        val existingVariations = variations.mapToSet { ProductVariation(it.cid.name, it.value) }
        if (eventVariations == existingVariations) return

        // Pre-compute the variation map entries to avoid repeated lookups
        val variationMapEntries = if (dbProduct != null) {
            eventVariations.associate { variation ->
                variation.name to dbProduct.variationMap?.getSpecificEntry(variation.name)
            }
        } else {
            mapOf()
        }

        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = variations,
            createsAndUpdates = eventVariations,
            getUniqueIdentifierFromInput = { it },
            getUniqueIdentifierFromDbEntity = { ProductVariation(it.cid.name, it.value) },
            createDbEntity = { productVariation ->
                val dbProductVariationMapEntry = variationMapEntries[productVariation.name]
                variations.add(
                    session.save(
                        DbLayoutProductOptionVariation(
                            productOption = this,
                            name = productVariation.name,
                            value = productVariation.value,
                            dbLayoutProductVariationMapEntry = dbProductVariationMapEntry,
                        ),
                    ),
                )
            },
            updateDbEntity = { _, _ ->
                // do nothing
            },
            deleteDbEntity = { dbVariation ->
                session.delete(dbVariation)
                variations.remove(dbVariation)
            },
        )
    }
}
