package com.faire.catalogs.persistence.prepack

import com.faire.catalogs.CatalogsAppConfig
import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.catalogs.CatalogsProductsPersistenceModule
import com.faire.catalogs.CatalogsSchemaValidatorModule
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMap
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductCollection
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductCollectionItem
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries.PrepackItemOfProduct
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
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
import com.faire.images.ImageUpdater
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.Brand
import com.faire.proto.data.Image
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollection.State.ARCHIVED
import com.faire.proto.data.ProductCollection.State.DRAFT
import com.faire.proto.data.ProductCollection.State.PUBLISHED
import com.faire.proto.product.BrandProductOptionUpdate
import jakarta.inject.Inject
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING

private fun productCollectionQueriesTestModule(): KAbstractModule {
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
            install(TestCockroachDbModule(CATALOGS_APP_NAME))
            install(CatalogsSchemaValidatorModule)
            install(LocalizableStringReadModule)
            install(CatalogsProductsPersistenceModule)

            bind<WireAdapter>().to<UncachedWireAdapter>()
            bind<WireCacheLocaleSpecificUpdater>().to<NoOpWireCacheUpdater>()
            bind<ImageUpdater>().toInstance(NoopImageUpdater)
        }
    }
}

private object NoopImageUpdater : ImageUpdater {
    override fun updateInSession(
        session: WriteSession,
        displayableEntity: DbDisplayableEntity<out DbImageEntity>,
        images: List<Image>,
        ownerUserToken: Token<USER>?,
    ) = Unit

    override fun setTags(
        session: WriteSession,
        dbImageEntity: DbImageEntity,
        tags: Set<String>,
    ) = Unit

    override fun removeTag(
        session: WriteSession,
        dbImageEntity: DbImageEntity,
        tag: String,
    ) = Unit

    override fun setType(
        session: WriteSession,
        dbImageEntity: DbImageEntity,
        type: Image.Type?,
    ) = Unit

    override fun addTag(
        session: WriteSession,
        dbImageEntity: DbImageEntity,
        tag: String,
    ) = Unit
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREPACKS)
internal class ProductCollectionQueriesTest {
    @MiskTestModule
    private val module = productCollectionQueriesTestModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var dbProductOptionFactory: DbCatalogProductOption.Factory

    @Inject
    private lateinit var productCollectionItemFactory: DbCatalogProductCollectionItem.Factory

    @Inject
    private lateinit var replicatedEntityWriteEnforcer: ReplicatedEntityWriteEnforcer

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `findActiveItemSignaturesForPrepacksByProductOptionTokens returns full active item signatures`() {
        val product = seedProductWithOptions(listOf("S", "M", "L"))
        val prepackToken = seedPrepackWithItems(
            brandToken = product.brandToken,
            optionTokensByName = product.optionTokensByName,
            itemQuantitiesByOptionName = mapOf("S" to 1L, "M" to 2L, "L" to 3L),
        )
        softDeleteProductOption(product.optionTokensByName.getValue("L"))

        val signatures = transactor.callPrimaryReadOnly { session ->
            ProductCollectionQueries.findActiveItemSignaturesForPrepacksByProductOptionTokens(
                session = session,
                productOptionTokens = setOf(product.optionTokensByName.getValue("S")),
                states = listOf(PUBLISHED),
                excludedPrepackToken = null,
            )
        }

        assertThat(signatures.map { it.prepackToken }).containsOnly(prepackToken)
        assertThat(signatures.map { it.productOptionToken to it.quantity })
            .containsExactlyInAnyOrder(
                product.optionTokensByName.getValue("S") to 1L,
                product.optionTokensByName.getValue("M") to 2L,
            )
    }

    @Test
    fun `findActiveItemSignaturesForPrepacksByProductOptionTokens excludes requested prepack`() {
        val product = seedProductWithOptions(listOf("S", "M"))
        val prepackToken = seedPrepackWithItems(
            brandToken = product.brandToken,
            optionTokensByName = product.optionTokensByName,
            itemQuantitiesByOptionName = mapOf("S" to 1L, "M" to 2L),
        )

        val signatures = transactor.callPrimaryReadOnly { session ->
            ProductCollectionQueries.findActiveItemSignaturesForPrepacksByProductOptionTokens(
                session = session,
                productOptionTokens = setOf(product.optionTokensByName.getValue("S")),
                states = listOf(PUBLISHED),
                excludedPrepackToken = prepackToken,
            )
        }

        assertThat(signatures).isEmpty()
    }

    @Test
    fun `prepackItemsOfProductByStates returns each item with its pack, state and per-pack quantity`() {
        val product = seedProductWithOptions(listOf("S", "M", "L"))
        val publishedToken = seedPrepackWithItems(
            brandToken = product.brandToken,
            optionTokensByName = product.optionTokensByName,
            itemQuantitiesByOptionName = mapOf("S" to 1L, "M" to 2L),
            state = PUBLISHED,
        )
        val draftToken = seedPrepackWithItems(
            brandToken = product.brandToken,
            optionTokensByName = product.optionTokensByName,
            itemQuantitiesByOptionName = mapOf("M" to 3L),
            state = DRAFT,
        )
        seedPrepackWithItems(
            brandToken = product.brandToken,
            optionTokensByName = product.optionTokensByName,
            itemQuantitiesByOptionName = mapOf("L" to 1L),
            state = ARCHIVED,
        )

        val items = transactor.callPrimaryReadOnly { session ->
            ProductCollectionQueries.prepackItemsOfProductByStates(
                session = session,
                brandToken = product.brandToken,
                productToken = product.productToken,
                states = listOf(PUBLISHED, DRAFT),
            )
        }

        val optionTokens = product.optionTokensByName
        assertThat(items).containsExactlyInAnyOrder(
            PrepackItemOfProduct(PUBLISHED, publishedToken, optionTokens.getValue("S"), 1L),
            PrepackItemOfProduct(PUBLISHED, publishedToken, optionTokens.getValue("M"), 2L),
            PrepackItemOfProduct(DRAFT, draftToken, optionTokens.getValue("M"), 3L),
        )
    }

    @Test
    fun `prepackItemsOfProductsByStates groups the items of each product of the brand`() {
        val product = seedProductWithOptions(listOf("S", "M"))
        val otherProduct = seedProductWithOptions(listOf("L"), brandToken = product.brandToken)
        val otherBrandProduct = seedProductWithOptions(listOf("XL"))
        val publishedToken = seedPrepackWithItems(
            brandToken = product.brandToken,
            optionTokensByName = product.optionTokensByName,
            itemQuantitiesByOptionName = mapOf("S" to 1L, "M" to 2L),
            state = PUBLISHED,
        )
        val otherPublishedToken = seedPrepackWithItems(
            brandToken = product.brandToken,
            optionTokensByName = otherProduct.optionTokensByName,
            itemQuantitiesByOptionName = mapOf("L" to 4L),
            state = PUBLISHED,
        )
        seedPrepackWithItems(
            brandToken = product.brandToken,
            optionTokensByName = product.optionTokensByName,
            itemQuantitiesByOptionName = mapOf("M" to 3L),
            state = ARCHIVED,
        )
        seedPrepackWithItems(
            brandToken = otherBrandProduct.brandToken,
            optionTokensByName = otherBrandProduct.optionTokensByName,
            itemQuantitiesByOptionName = mapOf("XL" to 5L),
            state = PUBLISHED,
        )

        val itemsByProduct = transactor.callPrimaryReadOnly { session ->
            ProductCollectionQueries.prepackItemsOfProductsByStates(
                session = session,
                brandToken = product.brandToken,
                productTokens = listOf(product.productToken, otherProduct.productToken, otherBrandProduct.productToken),
                states = listOf(PUBLISHED),
            )
        }

        assertThat(itemsByProduct).containsOnlyKeys(product.productToken, otherProduct.productToken)
        assertThat(itemsByProduct.getValue(product.productToken)).containsExactlyInAnyOrder(
            PrepackItemOfProduct(PUBLISHED, publishedToken, product.optionTokensByName.getValue("S"), 1L),
            PrepackItemOfProduct(PUBLISHED, publishedToken, product.optionTokensByName.getValue("M"), 2L),
        )
        assertThat(itemsByProduct.getValue(otherProduct.productToken)).containsExactly(
            PrepackItemOfProduct(PUBLISHED, otherPublishedToken, otherProduct.optionTokensByName.getValue("L"), 4L),
        )
    }

    @Test
    fun `findPrePacksByProductTokens orders by token`() {
        val product = seedProductWithOptions(listOf("S"))
        val sortedTokens = List(3) { Token.generate<PREPACK>() }.sortedBy { it.id }
        sortedTokens.asReversed().forEach { collectionToken ->
            seedPrepackWithItems(
                brandToken = product.brandToken,
                optionTokensByName = product.optionTokensByName,
                itemQuantitiesByOptionName = mapOf("S" to 1L),
                collectionToken = collectionToken,
            )
        }

        val returnedTokens = transactor.callPrimaryReadOnly { session ->
            ProductCollectionQueries.findPrePacksByProductTokens(
                session = session,
                productTokens = listOf(product.productToken),
                states = listOf(PUBLISHED),
            ).map { it.token }
        }

        assertThat(returnedTokens).containsExactlyElementsOf(sortedTokens)
    }

    private fun seedProductWithOptions(
        optionNames: List<String>,
        brandToken: Token<BRAND>? = null,
    ): SeededProduct {
        return replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("FD-349897") {
            transactor.callPrimary { session ->
                val dbBrand = brandToken?.let { session.getByToken(DbCatalogBrand::class, it)!! } ?: seedBrand(session)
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

                val optionTokensByName = optionNames.associateWith { optionName ->
                    val dbProductOption = dbProductOptionFactory.create(
                        session = session,
                        dbProduct = dbProduct,
                        productOption = BrandProductOptionUpdate(brandCode = optionName),
                    )
                    dbProduct.addOption(dbProductOption)
                    dbProductOption.token
                }
                session.update(dbProduct)

                SeededProduct(
                    productToken = productToken,
                    brandToken = dbBrand.token,
                    optionTokensByName = optionTokensByName,
                )
            }
        }
    }

    private fun seedBrand(session: WriteSession): DbCatalogBrand {
        val brandToken = Token.generate<BRAND>()
        val event = brandEvent(brandToken, clock.currentDateTime())
        val dbBrand = DbCatalogBrand()
        dbBrand.initialize(session, event)
        dbBrand.sync(event)
        session.save(dbBrand)
        return dbBrand
    }

    private fun seedPrepackWithItems(
        brandToken: Token<BRAND>,
        optionTokensByName: Map<String, Token<PRODUCT_OPTION>>,
        itemQuantitiesByOptionName: Map<String, Long>,
        state: ProductCollection.State = PUBLISHED,
        collectionToken: Token<PREPACK>? = null,
    ): Token<PREPACK> {
        return transactor.callPrimary { session ->
            val dbProductCollection = DbCatalogProductCollection(
                brandToken = brandToken,
                state = state,
                idempotenceToken = null,
                name = "Test Prepack",
                description = null,
            )
            collectionToken?.let { dbProductCollection.token = it }
            session.save(dbProductCollection)

            itemQuantitiesByOptionName.entries.forEachIndexed { index, (optionName, quantity) ->
                val productOption = ProductOptionQueries.findByToken(session, optionTokensByName.getValue(optionName))
                productCollectionItemFactory.create(
                    session = session,
                    collection = dbProductCollection,
                    productOption = productOption,
                    quantity = quantity,
                    ordering = index + 1,
                )
            }

            dbProductCollection.token
        }
    }

    private fun softDeleteProductOption(optionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            val deletedOption = ProductOptionQueries.findByToken(session, optionToken)
            deletedOption.states.delete()
            session.update(deletedOption)
        }
    }

    private data class SeededProduct(
        val productToken: Token<PRODUCT>,
        val brandToken: Token<BRAND>,
        val optionTokensByName: Map<String, Token<PRODUCT_OPTION>>,
    )
}

private fun brandEvent(brandToken: Token<BRAND>, now: DateTime): com.faire.brands.BrandEvent {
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
