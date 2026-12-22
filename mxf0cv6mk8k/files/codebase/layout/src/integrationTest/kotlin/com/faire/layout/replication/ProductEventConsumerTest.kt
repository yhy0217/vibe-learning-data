package com.faire.layout.replication

import com.faire.address.Country
import com.faire.address.Country.VNM
import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.createProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.images.to1x1Image
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.BrandQueries
import com.faire.layout.persistence.DbProductTable
import com.faire.layout.persistence.DbProduct_DbLocalizedDataTable
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.LocaleKey.Companion.SPANISH
import com.faire.localization.LocalizableStringIdentifier
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.MerchandisingType
import com.faire.proto.data.Product.MerchandisingType.DISPLAY
import com.faire.proto.data.Product.MerchandisingType.MERCHANDISING_TYPE_UNKNOWN
import com.faire.proto.data.Product.MerchandisingType.REGULAR
import com.faire.proto.data.Product.NonReturnableReason.FOOD
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTesterPrice
import com.faire.proto.geo.GeoConstraint
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val FIRST_CUSTOMIZATION: Token<PRODUCT_CUSTOMIZATION> = "pcus_aaaaaaaaaa".toToken()
private val SECOND_CUSTOMIZATION: Token<PRODUCT_CUSTOMIZATION> = "pcus_bbbbbbbbbb".toToken()

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ProductEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var wireAdapter: WireAdapter

    private lateinit var brand: BrandEvent
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        brand = testSetupHelper.createBrand()
        brandToken = brand.token
    }

    @Test
    fun `syncing products works`() {
        val taxonomyType = testSetupHelper.createTaxonomyType(name = "Towel")
        val nameLocalizableStringId = LocalizableStringIdentifier.generate()
        val descriptionLocalizableStringId = LocalizableStringIdentifier.generate()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            name = "Cat Towel",
            machineTranslatedEnglishName = "Cat Towel",
            machineTranslatedEnglishDescription = "This flour sack towel has lots of cats on it",
            taxonomyType = "Towel",
            preorderable = true,
            score = 1001L,
            makerBestSeller = true,
            madeInCountry = VNM,
            nonReturnableReason = FOOD,
            hasActiveCustomizations = true,
            backorderedUntilDate = clock.currentDateTime().plusDays(7),
            expectedShipDate = clock.currentDateTime().plusDays(8),
            expectedShipWindowDays = 14,
            orderByDate = clock.currentDateTime().plusDays(10),
            minOrderQuantity = 18L,
            perStyleMinOrderQuantity = 12L,
            unitMultiplier = 6L,
            allowSalesWhenOutOfStock = true,
            testerPrices = listOf(
                ProductEvent.TesterPrice(
                    version = 1L,
                    country = Country.USA,
                    countryGroup = null,
                    testerPrice = FaireMoney(amountCents = 500L, currency = "USD"),
                ),
            ),
            createProductOption = false,
        )

        testSetupHelper.updateProduct(product.token) { event ->
            event.copy(
                nameLocalizableStringId = nameLocalizableStringId,
                descriptionLocalizableStringId = descriptionLocalizableStringId,
            )
        }

        val option = testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brandToken,
            lifecycleState = PUBLISHED,
            state = FOR_SALE,
            orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
            expectedShipDate = null,
            expectedShipWindowDays = null,
            soldInPrePacks = true,
        )

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!
            with(dbProduct) {
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(lifecycleState).isEqualTo(PUBLISHED)
                assertThat(state).isEqualTo(FOR_SALE)
                assertThat(preorderable).isTrue()
                assertThat(makerBestSeller).isTrue()
                assertThat(machineTranslatedEnglishName).isEqualTo("Cat Towel")
                assertThat(machineTranslatedEnglishDescription).isEqualTo("This flour sack towel has lots of cats on it")
                assertThat(madeInCountry).isEqualTo(VNM)
                assertThat(nonReturnableReason).isEqualTo(FOOD)
                assertThat(hasActiveCustomizations).isTrue()
                assertThat(this.taxonomyType!!.name).isEqualTo(taxonomyType.name)
                assertThat(this.taxonomyType!!.token).isEqualTo(taxonomyType.token)
                assertThat(backorderedUntilDate).isEqualTo(clock.currentDateTime().plusDays(7))
                assertThat(expectedShipDate).isEqualTo(clock.currentDateTime().plusDays(8))
                assertThat(expectedShipWindowDays).isEqualTo(14)
                assertThat(orderByDate).isEqualTo(clock.currentDateTime().plusDays(10))
                assertThat(minOrderQuantity).isEqualTo(18L)
                assertThat(perStyleMinOrderQuantity).isEqualTo(12L)
                assertThat(unitMultiplier).isEqualTo(6L)
                assertThat(allowSalesWhenOutOfStock).isTrue()
                assertThat(this.nameLocalizableStringId).isEqualTo(nameLocalizableStringId)
                assertThat(this.descriptionLocalizableStringId).isEqualTo(descriptionLocalizableStringId)
                assertThat(testerPrices.map { wireAdapter.toWire(it) }).containsExactly(
                    ProductTesterPrice(
                        geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
                        testerPrice = FaireMoney(amountCents = 500L, currency = "USD"),
                    ),
                )
                assertThat(publishedOptions.single().token).isEqualTo(option.token)
            }
        }
    }

    @Test
    fun `replicates display type on create and its replacement on a type-only republish`() {
        val product = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            merchandisingType = DISPLAY,
        )
        assertThat(replicatedMerchandisingType(product.token)).isEqualTo(DISPLAY)

        testSetupHelper.updateProduct(product.token) { event ->
            event.copy(version = product.version, merchandisingType = REGULAR)
        }

        assertThat(replicatedMerchandisingType(product.token)).isEqualTo(REGULAR)
    }

    @Test
    fun `repairs a historical null merchandising type on a same-version display republish`() {
        val product = testSetupHelper.createProductForBrand(brandToken = brandToken, merchandisingType = DISPLAY)
        transactor.callPrimary<Unit> { session ->
            session.doWork { connection ->
                connection.prepareStatement("UPDATE products SET merchandising_type = NULL WHERE token = ?")
                    .use { statement ->
                        statement.setString(1, product.token.id)
                        statement.executeUpdate()
                    }
            }
        }
        assertThat(replicatedMerchandisingType(product.token)).isNull()

        testSetupHelper.updateProduct(product.token) { event -> event.copy(version = product.version) }

        assertThat(replicatedMerchandisingType(product.token)).isEqualTo(DISPLAY)
    }

    @Test
    fun `replicates explicit unknown and ignores an older display event`() {
        val product = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            merchandisingType = DISPLAY,
        )
        testSetupHelper.updateProduct(product.token) { event ->
            event.copy(merchandisingType = MERCHANDISING_TYPE_UNKNOWN)
        }
        assertThat(replicatedMerchandisingType(product.token)).isEqualTo(MERCHANDISING_TYPE_UNKNOWN)

        testSetupHelper.updateProduct(product.token) { event ->
            event.copy(version = product.version, merchandisingType = DISPLAY)
        }

        assertThat(replicatedMerchandisingType(product.token)).isEqualTo(MERCHANDISING_TYPE_UNKNOWN)
    }

    @Test
    fun `syncing images works`() {
        val firstImage = Image(
            Token.generate<IMAGE>().id,
            width = 640,
            height = 480,
            tags = listOf("cool", "hip"),
            type = Image.Type.PRODUCT,
            sequence = 0,
            url = "http://pics.com/first.bmp",
        )
        val secondImage = Image(
            Token.generate<IMAGE>().id,
            width = 1024,
            height = 768,
            tags = listOf("big", "warm"),
            type = Image.Type.PRODUCT,
            sequence = 1,
            url = "http://pics.com/second.bmp",
        )

        val product = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            images = listOf(firstImage, secondImage),
        )

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!
            assertThat(dbProduct.images.map { it.toWire() })
                .containsExactlyInAnyOrder(firstImage.to1x1Image(), secondImage.to1x1Image())
        }

        val updatedSecondImage = secondImage.copy(
            url = "http://pics.com/second-updated.bmp",
            tags = listOf("Product", "hot", "warm"),
        )

        testSetupHelper.updateProduct(product.token) { event ->
            event.copy(
                images = listOf(updatedSecondImage.to1x1Image()),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!
            assertThat(dbProduct.images.map { it.toWire() }).containsExactly(updatedSecondImage.to1x1Image())
        }
    }

    @Test
    fun `syncing products localized data works`() {
        val product = testSetupHelper.createProductForBrand(brandToken)
        testSetupHelper.createProductLocalizedData(
            SPANISH,
            product.token,
            brandToken,
            "name in Spanish",
            description = null,
        )

        testSetupHelper.createProductLocalizedData(
            FRENCH,
            product.token,
            brandToken,
            "name in French",
            "description in French",
        )

        transactor.callReplicaReadOnly { session ->
            val dbTranslations = session.createYawnCriteria(DbProduct_DbLocalizedDataTable) { localizedData ->
                addEq(localizedData.cid.productToken, product.token)
            }.list().map { it.cid.localeId to Pair(it.name, it.description) }
            assertThat(dbTranslations).containsExactlyInAnyOrder(
                FRENCH to Pair("name in French", "description in French"),
                SPANISH to Pair("name in Spanish", null),
            )
            val dbProduct = session.createYawnCriteria(DbProductTable) { prodcuts ->
                addEq(prodcuts.token, product.token)
            }.uniqueResult()!!
            assertThat(dbProduct.localizedData.map { it.cid.localeId }).containsExactlyInAnyOrder(SPANISH, FRENCH)
        }
    }

    @Test
    fun `can load a product without the associated brand`() {
        val product = testSetupHelper.serviceEventFixture.createProduct(
            productToken = "p_newproduct".toToken(),
            brandToken = "b_doesnotexist".toToken(),
            name = "Cat Towel",
            machineTranslatedEnglishName = "Cat Towel",
            machineTranslatedEnglishDescription = "This flour sack towel has lots of cats on it",
        )

        transactor.callReplicaReadOnly { session ->
            assertThat(BrandQueries.findByTokenOrNull(session, product.brandToken)).isNull()

            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!
            with(dbProduct) {
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(brand).isNull()
                assertThat(machineTranslatedEnglishName).isEqualTo("Cat Towel")
                assertThat(machineTranslatedEnglishDescription).isEqualTo("This flour sack towel has lots of cats on it")
            }
        }
    }

    @Test
    fun `does not update entity when no relevant changes detected`() {
        val product = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            name = "Test Product",
            description = "Original Description",
        )

        val originalVersion = transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!.version
        }

        testSetupHelper.updateProduct(product.token) { event ->
            event.copy(version = event.version + 1)
        }

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!
            assertThat(dbProduct.version).isEqualTo(originalVersion)
        }
    }

    @Test
    fun `updates entity when relevant changes detected`() {
        val product = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            name = "Test Product",
            description = "Original Description",
        )

        val originalVersion = transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!.version
        }

        testSetupHelper.updateProduct(product.token) { event ->
            event.copy(
                version = event.version + 1,
                machineTranslatedEnglishName = "Updated Product Name",
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!
            assertThat(dbProduct.version).isGreaterThan(originalVersion)
            assertThat(dbProduct.machineTranslatedEnglishName).isEqualTo("Updated Product Name")
        }
    }

    @Test
    fun `updates entity when only nonReturnableReason changes`() {
        val product = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            nonReturnableReason = null,
        )

        val originalVersion = transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!.version
        }

        testSetupHelper.updateProduct(product.token) { event ->
            event.copy(
                version = event.version + 1,
                nonReturnableReason = FOOD,
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!
            assertThat(dbProduct.version).isGreaterThan(originalVersion)
            assertThat(dbProduct.nonReturnableReason).isEqualTo(FOOD)
        }
    }

    @Test
    fun `syncing tester prices reconciles adds, updates, and removes`() {
        val product = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            testerPrices = listOf(
                ProductEvent.TesterPrice(
                    version = 1L,
                    country = Country.USA,
                    countryGroup = null,
                    testerPrice = FaireMoney(amountCents = 500L, currency = "USD"),
                ),
                ProductEvent.TesterPrice(
                    version = 1L,
                    country = Country.GBR,
                    countryGroup = null,
                    testerPrice = FaireMoney(amountCents = 400L, currency = "GBP"),
                ),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!
            assertThat(dbProduct.testerPrices.map { wireAdapter.toWire(it) }).containsExactlyInAnyOrder(
                ProductTesterPrice(
                    geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
                    testerPrice = FaireMoney(amountCents = 500L, currency = "USD"),
                ),
                ProductTesterPrice(
                    geoConstraint = GeoConstraint(country = Country.GBR.iso3166alpha3),
                    testerPrice = FaireMoney(amountCents = 400L, currency = "GBP"),
                ),
            )
        }

        val originalVersion = transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!.version
        }

        testSetupHelper.updateProduct(product.token) { event ->
            event.copy(
                version = event.version + 1,
                testerPrices = listOf(
                    ProductEvent.TesterPrice(
                        version = 2L,
                        country = Country.USA,
                        countryGroup = null,
                        testerPrice = FaireMoney(amountCents = 550L, currency = "USD"),
                    ),
                    ProductEvent.TesterPrice(
                        version = 1L,
                        country = Country.CAN,
                        countryGroup = null,
                        testerPrice = FaireMoney(amountCents = 700L, currency = "CAD"),
                    ),
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!
            assertThat(dbProduct.version).isGreaterThan(originalVersion)
            assertThat(dbProduct.testerPrices.map { wireAdapter.toWire(it) }).containsExactlyInAnyOrder(
                ProductTesterPrice(
                    geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
                    testerPrice = FaireMoney(amountCents = 550L, currency = "USD"),
                ),
                ProductTesterPrice(
                    geoConstraint = GeoConstraint(country = Country.CAN.iso3166alpha3),
                    testerPrice = FaireMoney(amountCents = 700L, currency = "CAD"),
                ),
            )
        }
    }

    @Test
    fun `splits source name and description from machine translated english text`() {
        val product = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            name = "Toalla de Gato",
            description = "Una toalla con muchos gatos",
            machineTranslatedEnglishName = "Cat Towel",
            machineTranslatedEnglishDescription = "A towel with lots of cats on it",
        )

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!
            assertThat(dbProduct.name).isEqualTo("Toalla de Gato")
            assertThat(dbProduct.description).isEqualTo("Una toalla con muchos gatos")
            assertThat(dbProduct.machineTranslatedEnglishName).isEqualTo("Cat Towel")
            assertThat(dbProduct.machineTranslatedEnglishDescription).isEqualTo("A towel with lots of cats on it")
            assertThat(dbProduct.getEnglishName()).isEqualTo("Cat Towel")
            assertThat(dbProduct.getEnglishDescription()).isEqualTo("A towel with lots of cats on it")
        }
    }

    @Test
    fun `falls back to source name and description when no machine translation is present`() {
        val product = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            name = "Toalla de Gato",
            description = "Una toalla con muchos gatos",
            machineTranslatedEnglishName = null,
            machineTranslatedEnglishDescription = null,
        )

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!
            assertThat(dbProduct.machineTranslatedEnglishName).isNull()
            assertThat(dbProduct.machineTranslatedEnglishDescription).isNull()
            assertThat(dbProduct.getEnglishName()).isEqualTo("Toalla de Gato")
            assertThat(dbProduct.getEnglishDescription()).isEqualTo("Una toalla con muchos gatos")
        }
    }

    @Test
    fun `updates entity on republish when only source name changes at an unchanged version`() {
        val product = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            name = "Old Name",
            machineTranslatedEnglishName = "Old Name",
        )

        val originalSourceVersion = transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!.sourceVersion
        }

        // A republish carries the same version as sourceVersion; here only the source name changed
        // while the machine-translated twin stayed the same. This fails if hasRelevantChanges() still
        // compares the derived (machineTranslatedEnglishName ?: name) value instead of name directly.
        // updateProduct() bumps the event version before calling the modifier, so we reset it back to
        // the stored sourceVersion here to actually publish a republish-shaped event.
        testSetupHelper.updateProduct(product.token) { event ->
            event.copy(name = "New Source Name", version = originalSourceVersion)
        }

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!
            assertThat(dbProduct.sourceVersion).isEqualTo(originalSourceVersion)
            assertThat(dbProduct.name).isEqualTo("New Source Name")
            assertThat(dbProduct.machineTranslatedEnglishName).isEqualTo("Old Name")
        }
    }

    @Test
    fun `updates entity on republish when only machine translated name changes at an unchanged version`() {
        val product = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            name = "Source Name",
            machineTranslatedEnglishName = null,
        )

        val originalSourceVersion = transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!.sourceVersion
        }

        testSetupHelper.updateProduct(product.token) { event ->
            event.copy(machineTranslatedEnglishName = "New MT Name", version = originalSourceVersion)
        }

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!
            assertThat(dbProduct.sourceVersion).isEqualTo(originalSourceVersion)
            assertThat(dbProduct.name).isEqualTo("Source Name")
            assertThat(dbProduct.machineTranslatedEnglishName).isEqualTo("New MT Name")
            assertThat(dbProduct.getEnglishName()).isEqualTo("New MT Name")
        }
    }

    @Test
    fun `persists short description and its localizable string id on create`() {
        val shortDescriptionLocalizableStringId = LocalizableStringIdentifier.generate()
        val template = testSetupHelper.serviceEventFixture.createProduct(
            brandToken = brandToken,
            shortDescription = "A short blurb",
        )
        val product = testSetupHelper.serviceEventFixture.createProduct(
            template.copy(
                extraDataForCatalogSync = template.extraDataForCatalogSync!!.copy(
                    shortDescriptionLocalizableStringId = shortDescriptionLocalizableStringId,
                ),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!
            assertThat(dbProduct.shortDescription).isEqualTo("A short blurb")
            assertThat(dbProduct.shortDescriptionLocalizableStringId).isEqualTo(shortDescriptionLocalizableStringId)
        }
    }

    @Test
    fun `updates entity on republish when only short description changes at an unchanged version`() {
        val product = testSetupHelper.createProductForBrand(brandToken = brandToken)

        val originalSourceVersion = transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!.sourceVersion
        }

        testSetupHelper.updateProduct(product.token) { event ->
            event.copy(
                version = originalSourceVersion,
                extraDataForCatalogSync = event.extraDataForCatalogSync!!.copy(
                    shortDescription = "Updated short description",
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!
            assertThat(dbProduct.sourceVersion).isEqualTo(originalSourceVersion)
            assertThat(dbProduct.shortDescription).isEqualTo("Updated short description")
        }
    }

    @Test
    fun `updates entity on republish when only short description localizable string id changes at an unchanged version`() {
        val product = testSetupHelper.createProductForBrand(brandToken = brandToken)

        val originalSourceVersion = transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!.sourceVersion
        }

        val shortDescriptionLocalizableStringId = LocalizableStringIdentifier.generate()
        testSetupHelper.updateProduct(product.token) { event ->
            event.copy(
                version = originalSourceVersion,
                extraDataForCatalogSync = event.extraDataForCatalogSync!!.copy(
                    shortDescriptionLocalizableStringId = shortDescriptionLocalizableStringId,
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!
            assertThat(dbProduct.sourceVersion).isEqualTo(originalSourceVersion)
            assertThat(dbProduct.shortDescriptionLocalizableStringId).isEqualTo(shortDescriptionLocalizableStringId)
        }
    }

    @Test
    fun `updates entity on republish when only the customization order changes at an unchanged version`() {
        val product = testSetupHelper.createProductForBrand(brandToken = brandToken)
        val originalSourceVersion = transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!.sourceVersion
        }

        testSetupHelper.updateProduct(product.token) { event ->
            event.copy(
                version = originalSourceVersion,
                customizations = listOf(customization(SECOND_CUSTOMIZATION), customization(FIRST_CUSTOMIZATION)),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, product.token)
            }.uniqueResult()!!
            assertThat(dbProduct.customizationTokens).isEqualTo("${SECOND_CUSTOMIZATION.id},${FIRST_CUSTOMIZATION.id}")
        }
    }

    private fun replicatedMerchandisingType(token: Token<PRODUCT>): MerchandisingType? {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbProductTable) { products ->
                addEq(products.token, token)
            }.uniqueResult()!!.merchandisingType
        }
    }

    private fun customization(token: Token<PRODUCT_CUSTOMIZATION>): ProductEvent.Customization {
        return ProductEvent.Customization(
            token = token,
            type = CustomizationType.TEXT,
            required = false,
            minOrderQuantity = 0L,
            additionalCharges = listOf(),
            active = true,
        )
    }
}
