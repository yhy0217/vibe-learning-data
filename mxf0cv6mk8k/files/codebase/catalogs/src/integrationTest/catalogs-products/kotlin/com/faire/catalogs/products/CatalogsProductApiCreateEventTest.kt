package com.faire.catalogs.products

import com.faire.address.GeoConstraints
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.images.uploadImage
import com.faire.catalogs.taxonomy.ProductTaxonomyAttributeValueEvent
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test_scenario.CatalogsProductWithAttributesTestScenario
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.event.VersionedEntityEvent
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.ProductAreaTagProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.metrics.FakeMetricsClient
import com.faire.metrics.metricLabels
import com.faire.metrics.model.TypedMetric
import com.faire.product.ProductCreationSource
import com.faire.product.ProductMetricLabels
import com.faire.products.taxonomy.getTaxonomyTypeByEnglishName
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.State
import com.faire.proto.data.ProductInformation
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.proto.product.BrandProductUpdate
import com.faire.scenario.TestScenarioRunner
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.taxonomy.toTaxonomyType
import com.faire.test.RunJobs
import com.faire.translator.client.jobs.RequestMachineTranslationJob
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductApiCreateEventTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var metricsClient: FakeMetricsClient

    @Inject
    private lateinit var taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: CatalogsProductWithAttributesTestScenario.Factory

    private lateinit var brandUserTester: BrandUserTester
    private lateinit var brand: BrandEvent

    private lateinit var attribute: TaxonomyAttribute
    private lateinit var attributeValues: List<TaxonomyAttributeValue>
    private lateinit var redAttributeValue: TaxonomyAttributeValue
    private lateinit var greenAttributeValue: TaxonomyAttributeValue
    private lateinit var blueAttributeValue: TaxonomyAttributeValue
    private lateinit var colorTaxonomyAttribute: ProductTaxonomyAttribute

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUserTester = testScenario.brandUser

        metricsClient.resetMetrics()

        jobPublisher.clearJobs<RequestMachineTranslationJob>()

        attribute = testScenario.attribute
        attributeValues = testScenario.attributeValues
        redAttributeValue = testScenario.redAttributeValue
        greenAttributeValue = testScenario.greenAttributeValue
        blueAttributeValue = testScenario.blueAttributeValue
        colorTaxonomyAttribute = testScenario.colorTaxonomyAttribute
    }

    @Test
    @RunJobs
    fun `when a brand creates a product, it increments product creation counter metric`() {
        brandUserTester.createProduct(createProductProto())

        val expectedCreationSource = ProductCreationSource(
            createdBy = Product.CreatedBy.BRAND,
            createdByUserToken = null,
            createdWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
            createdWithApiPartnerToken = null,
        )

        with(
            metricsClient.getLastMetricByTypeAndIdentifier(
                TypedMetric.MetricType.COUNTER,
                ProductMetricLabels.PRODUCT_CREATION_COUNT_COUNTER,
            )!!,
        ) {
            assertThat(metric.value).isEqualTo(1.0)

            val expectedMetricLabels = ProductAreaTagProvider.of(ProductArea.PRODUCTS).metricLabels +
                ProductMetricLabels.forProductCreatedSource(expectedCreationSource)

            for (expectedMetric in expectedMetricLabels) {
                assertThat(metric.dimensions).containsEntry(expectedMetric.labelName, expectedMetric.labelValue)
            }
        }
    }

    @Test
    @RunJobs
    fun `when a brand creates a product, it produces a product creation event`() {
        var product = createProductProto()
        eventBus.clearAllEvents()

        product = brandUserTester.createProduct(product).product!!

        with(eventBus.listPublishedEvents<ProductCreationEvent>().single()) {
            assertThat(token).isEqualTo(product.token?.toToken<PRODUCT>())
            assertThat(brandToken).isEqualTo(product.brandToken?.toToken<BRAND>())
            assertThat(time).isEqualTo(clock.currentDateTime())
            assertThat(source).isEqualTo(
                ProductCreationSource(
                    createdWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
                    createdBy = Product.CreatedBy.BRAND,
                    createdByUserToken = brandUserTester.getOwnerToken(),
                    createdWithApiPartnerToken = null,
                ),
            )
        }
    }

    @Test
    @RunJobs
    fun `brand creates product produces only one-ish ProductEvent`() {
        val product = createProductProto()
        eventBus.clearAllEvents()

        brandUserTester.createProduct(product)

        val events = eventBus.listPublishedEvents<ProductEvent>()

        assertThat(events).hasSizeGreaterThanOrEqualTo(1)
        assertAllEventsAreEqualIgnoringVersion(events)
    }

    @Test
    @RunJobs
    fun `brand creates product produces a ProductEvent carrying localizable string ids`() {
        val product = createProductProto()
        eventBus.clearAllEvents()

        brandUserTester.createProduct(product)

        with(eventBus.listPublishedEvents<ProductEvent>().first()) {
            assertThat(nameLocalizableStringId).isNotNull()
            assertThat(descriptionLocalizableStringId).isNotNull()
            assertThat(extraDataForCatalogSync?.shortDescriptionLocalizableStringId).isNotNull()
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `brand creates product produces, only one-ish product localized data event`() {
        val productProto = createProductProto()
        val product = brandUserTester.createProduct(productProto).product!!

        // 1 event for each translation to french/english/german
        assertThat(
            eventBus.listPublishedEvents<ProductLocalizedDataEvent>()
                .asSequence()
                .filter { it.parentToken.id == product.token }
                .groupBy { it.localeKey }
                .map { it.value.count() }
                .maxOrNull(),
        ).isEqualTo(1)
    }

    @Test
    @RunJobs
    fun `when a brand updates a product, it produces only one-ish product event`() {
        var product = createProductProto()
        product = brandUserTester.createProduct(product).product!!
        eventBus.clearAllEvents()

        brandUserTester.updateProduct(
            product.toBrandProductUpdate().copy(
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::name)
                    .add(BrandProductUpdate::description)
                    .build(),
                name = "new name",
                description = "new description",
            ),
        )

        val events = eventBus.listPublishedEvents<ProductEvent>()
        assertThat(events).hasSizeGreaterThanOrEqualTo(1)
        assertAllEventsAreEqualIgnoringVersion(events)
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `when a brand updates a product, it produces only one-ish product localized data event`() {
        var product = createProductProto()
        product = brandUserTester.createProduct(product).product!!
        eventBus.clearAllEvents()

        brandUserTester.updateProduct(
            product.toBrandProductUpdate().copy(
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::name)
                    .add(BrandProductUpdate::description)
                    .build(),
                name = "new name",
                description = "new description",
            ),
        )

        // 1 event for the translations
        assertThat(
            eventBus.listPublishedEvents<ProductLocalizedDataEvent>()
                .groupBy { it.localeKey }
                .map { it.value.count() }
                .maxOrNull(),
        )
            .isEqualTo(1)
    }

    @Test
    @RunJobs
    fun `when a brand creates a product with an option, it produces a ProductOptionCreationSourceEvent`() {
        val product = createProductProto()
        eventBus.clearAllEvents()

        val createdProduct = brandUserTester.createProduct(product).product!!

        val events = eventBus.listPublishedEvents<ProductOptionCreationSourceEvent>()

        assertThat(events).hasSize(1)

        with(events.single()) {
            assertThat(productOptionToken).isEqualTo(createdProduct.options.single().token?.toToken<PRODUCT_OPTION>())
            assertThat(createdBy).isEqualTo(Product.CreatedBy.BRAND)
            assertThat(createdByUserToken).isEqualTo(brandUserTester.getOwnerToken())
            assertThat(createdWith).isEqualTo(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT)
            assertThat(createdWithApiPartnerToken).isNull()
        }
    }

    @Test
    @RunJobs
    fun `when a brand creates a product with an option, it produces a ProductOptionCreationEvent`() {
        val product = createProductProto()
        eventBus.clearAllEvents()

        val option = brandUserTester.createProduct(product).product!!.options.single()

        with(eventBus.listPublishedEvents<ProductOptionCreationEvent>().single()) {
            assertThat(token).isEqualTo(option.token?.toToken<PRODUCT_OPTION>())
            assertThat(brandToken).isEqualTo(option.brandToken?.toToken<BRAND>())
            assertThat(time).isEqualTo(clock.currentDateTime())
            assertThat(source).isEqualTo(
                ProductCreationSource(
                    createdWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
                    createdBy = Product.CreatedBy.BRAND,
                    createdByUserToken = brandUserTester.getOwnerToken(),
                    createdWithApiPartnerToken = null,
                ),
            )
        }
    }

    @Test
    @RunJobs
    fun `when a brand creates a product with an option, it produces a ProductOptionEvent`() {
        val product = createProductProto()
        eventBus.clearAllEvents()

        brandUserTester.createProduct(product)

        // Creating the option writes its inventory and then reads it back, which flushes the option mid-transaction
        // and leads to a second ProductOptionEvent.
        assertThat(eventBus.listPublishedEvents<ProductOptionEvent>()).hasSize(2)
    }

    @Test
    @RunJobs
    fun `when a brand updates a product option, it produces a ProductOptionEvent`() {
        val product = brandUserTester.createProduct(createProductProto()).product!!
        eventBus.clearAllEvents()

        brandUserTester.updateProduct(
            product.toBrandProductUpdate().run {
                copy(
                    updateMask = FieldMaskBuilder<BrandProductUpdate>()
                        .add(BrandProductUpdate::options)
                        .build(),
                    options = options.map { option ->
                        option.copy(
                            updateMask = FieldMaskBuilder<ProductOption>()
                                .add(ProductOption::brandCode)
                                .build(),
                            brandCode = "SKU-0001",
                        )
                    },
                )
            },
        )

        assertThat(eventBus.listPublishedEvents<ProductOptionEvent>()).hasSize(1)
    }

    @Test
    @RunJobs
    fun `when a brand creates a product with information, it produces a product information event`() {
        val productUpdate = createProductProto()

        val product = brandUserTester.createProduct(productUpdate).product!!
        val productInformation = product.productInformation.single()

        with(eventBus.listPublishedEvents<ProductInformationEvent>().single()) {
            assertThat(productToken).isEqualTo(product.token?.toToken<PRODUCT>())
            assertThat(brandToken).isEqualTo(product.brandToken?.toToken<BRAND>())
            assertThat(fieldName).isEqualTo(productInformation.fieldName)
            assertThat(fieldContent).isEqualTo(productInformation.fieldContent)
            assertThat(fieldContentLocalizableStringId).isNotNull()
        }
    }

    @Test
    @RunJobs
    fun `when a brand creates a product, it produces a single ProductCreationSourceEvent`() {
        val product = createProductProto()
        eventBus.clearAllEvents()

        brandUserTester.createProduct(product)

        assertThat(eventBus.listPublishedEvents<ProductCreationSourceEvent>()).hasSize(1)
    }

    @Test
    @RunJobs
    fun `when a brand updates a product, it does not produce any ProductCreationSourceEvent`() {
        val product = brandUserTester.createProduct(createProductProto()).product!!
        eventBus.clearAllEvents()

        brandUserTester.updateProduct(product.copy(name = "new name"))

        assertThat(eventBus.listPublishedEvents<ProductCreationSourceEvent>()).isEmpty()
    }

    @Test
    @RunJobs
    fun `when a brand updates a product option, it does not produce any ProductOptionCreationSourceEvent`() {
        val product = brandUserTester.createProduct(createProductProto()).product!!
        eventBus.clearAllEvents()

        brandUserTester.updateProduct(
            product.copy(
                options = listOf(
                    product.options.single().copy(
                        brandCode = "SKU-0001",
                    ),
                ),
            ),
        )

        assertThat(eventBus.listPublishedEvents<ProductOptionCreationSourceEvent>()).isEmpty()
    }

    @Test
    @RunJobs()
    fun `when brand creates a product with 2 taxonomy attribute values, it produces exactly 2 ProductTaxonomyAttributeValueEvents`() {
        val product = createProductProto()
        brandUserTester.createProduct(product).product!!

        val events = eventBus.listPublishedEvents<ProductTaxonomyAttributeValueEvent>()
        assertThat(events).hasSize(2)
        assertThat(events).allMatch { event ->
            event.brandToken.id == product.brandToken &&
                event.taxonomyAttributeToken.id == colorTaxonomyAttribute.token
        }
        assertThat(events).allMatch { event -> event.strValueLocalizableStringId != null }
    }

    @Test
    @RunJobs
    fun `when a brand updates a new product taxonomy value, it produces exactly 3 ProductTaxonomyAttributeValueEvent`() {
        // 2 events for deleting the existing 2 attributes, 1 event for creating the new attribute
        taxonomyTypeTestUtils.createTaxonomiesForTest()

        val product = brandUserTester.createProduct(createProductProto()).product!!
        eventBus.clearAllEvents()

        val updatedColorAttributeValues = listOf(
            ProductTaxonomyAttributeValue(
                token = blueAttributeValue.token,
                slug = "tv-color-blue",
                value_ = "Blue",
            ),
        )

        brandUserTester.updateProduct(
            product.toBrandProductUpdate().copy(
                attributeValues = listOf(
                    ProductTaxonomyAttributeValues(
                        attribute = colorTaxonomyAttribute,
                        values = updatedColorAttributeValues,
                    ),
                ),
            ),
        )
        val events = eventBus.listPublishedEvents<ProductTaxonomyAttributeValueEvent>()

        assertThat(events).hasSize(3)
        assertThat(events).allMatch { event ->
            event.brandToken.id == product.brandToken &&
                event.taxonomyAttributeToken.id == colorTaxonomyAttribute.token
        }
    }

    private fun createProductProto(): Product {
        taxonomyTypeTestUtils.createTaxonomiesForTest()

        val colorAttributeValues = listOf(
            ProductTaxonomyAttributeValue(
                token = redAttributeValue.token,
                slug = "tv-color-red",
                value_ = "Red",
            ),
            ProductTaxonomyAttributeValue(
                token = greenAttributeValue.token,
                slug = "tv-color-green",
                value_ = "Green",
            ),
        )

        return Product(
            brandToken = brand.token.id,
            images = listOf(brandUserTester.uploadImage()),
            lifecycleState = LifecycleState.PUBLISHED,
            name = "MyProduct",
            description = "My product description",
            shortDescription = "My product short description",
            minOrderQuantity = 8,
            unitMultiplier = 4,
            preorderable = false,
            options = listOf(
                ProductOption(
                    hasTesters = false,
                    images = listOf(brandUserTester.uploadImage()),
                    prices = listOf(
                        ProductOption.Price(
                            wholesalePrice = moneyOf(5_00, USD),
                            retailPrice = moneyOf(20_00, USD),
                            geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                        ),
                    ),
                ),
            ),
            state = State.FOR_SALE,
            variationMap = ProductVariationMap(),
            attributeValues = listOf(
                ProductTaxonomyAttributeValues(
                    attribute = colorTaxonomyAttribute,
                    values = colorAttributeValues,
                ),
            ),
            taxonomyType = serviceEventFixture.getTaxonomyTypeByEnglishName(name = "Bath Caddy").toTaxonomyType(),
            productInformation = listOf(
                ProductInformation(
                    fieldName = ProductInformation.FieldName.FOOD_AND_BEVERAGE_INGREDIENTS,
                    fieldContent = "My product information",
                ),
            ),
        )
    }

    /**
     * When a product is created/updated it's necessary to create resources in other services that may emit its own
     * events, then when these events are consumed by the catalogs service it updates the product version which leads
     * to additional [ProductEvent]s.
     *
     * Currently, only product images need to be sent to the images service (backend-monolith), this is simulated in
     * tests by the [com.faire.images.FakeInternalImageServiceApi].
     *
     * Given that, this function ensures all events resulted from the product creation/update are equal because none of
     * the additional events should update anything else than the product version.
     */
    private fun assertAllEventsAreEqualIgnoringVersion(events: List<VersionedEntityEvent>) {
        assertThat(events.zipWithNext()).allSatisfy { (eventA, eventB) ->
            assertThat(eventA)
                .usingRecursiveComparison()
                .ignoringFields(VersionedEntityEvent::version.name, VersionedEntityEvent::hashCode.name)
                .isEqualTo(eventB)
        }
    }
}
