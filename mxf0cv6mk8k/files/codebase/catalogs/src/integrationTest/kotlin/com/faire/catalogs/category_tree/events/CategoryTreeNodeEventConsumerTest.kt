package com.faire.catalogs.category_tree.events

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.categories.CategoryTreeNodeProductEvent
import com.faire.catalogs.category_tree.jobs.DeleteCategoryTreeNodeProductLinksChunkJob
import com.faire.catalogs.category_tree.jobs.DeleteCategoryTreeNodeProductLinksJob
import com.faire.catalogs.category_tree.jobs.handlers.DeleteCategoryTreeNodeProductLinksChunkJobHandler
import com.faire.catalogs.category_tree.jobs.handlers.DeleteCategoryTreeNodeProductLinksJobHandler
import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNodeImageJoin
import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNodeProduct
import com.faire.catalogs.category_tree.persistence.queries.CategoryTreeNodeProductQueries
import com.faire.catalogs.category_tree.persistence.queries.CategoryTreeNodeQueries
import com.faire.catalogs.persistence.entities.DbProductReference.Companion.toProductReference
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.TokenType
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.TokenType.IMAGE
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.createImage
import com.faire.images.updateImage
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.persistence.Transactor
import com.faire.products.taxonomy.createCategoryTreeNode
import com.faire.products.taxonomy.createCategoryTreeNodeLocalizedData
import com.faire.products.taxonomy.updateCategoryTreeNode
import com.faire.products.taxonomy.updateCategoryTreeNodeLocalizedData
import com.faire.proto.data.Image
import com.faire.scenario.TestScenarioRunner
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class CategoryTreeNodeEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var tokenGenerator: StatefulFakeTokenGenerator

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var productFetcher: CatalogProductFetcher

    @Inject
    private lateinit var dbCategoryTreeNodeProductFactory: DbCatalogCategoryTreeNodeProduct.Factory

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var deleteLinksJobHandler: DeleteCategoryTreeNodeProductLinksJobHandler

    @Inject
    private lateinit var deleteLinksChunkJobHandler: DeleteCategoryTreeNodeProductLinksChunkJobHandler

    @Test
    fun `upserting category tree nodes replicate correctly`() {
        val firstImage = Image(
            tokenGenerator.generateToken<IMAGE>(TokenType.IMAGE).id,
            width = 640,
            height = 480,
            tags = listOf("cool", "hip"),
            type = Image.Type.PRODUCT,
            sequence = 0,
            url = "http://pics.com/first.bmp",
        )
        serviceEventFixture.createImage(firstImage)
        val secondImage = Image(
            tokenGenerator.generateToken<IMAGE>(TokenType.IMAGE).id,
            width = 1024,
            height = 768,
            tags = listOf("big", "warm"),
            type = Image.Type.PRODUCT,
            sequence = 1,
            url = "http://pics.com/second.bmp",
        )
        serviceEventFixture.createImage(secondImage)

        val categoryTreeNode = serviceEventFixture.createCategoryTreeNode(
            englishDisplayName = "Test Node",
            token = tokenGenerator.generateToken(TokenType.CATEGORY_TREE_NODE),
            parentNodeToken = tokenGenerator.generateToken(TokenType.CATEGORY_TREE_NODE),
            position = 15,
            active = true,
            pathIdentifier = "path_to_node",
            treeLevel = 2,
            images = setOf(firstImage, secondImage),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbNode = CategoryTreeNodeQueries.findByToken(session, categoryTreeNode.token)
            with(dbNode) {
                assertThat(englishDisplayName).isEqualTo("Test Node")
                assertThat(token).isEqualTo(categoryTreeNode.token)
                assertThat(parentNodeToken).isEqualTo(categoryTreeNode.parentNodeToken)
                assertThat(position).isEqualTo(15)
                assertThat(active).isTrue()
                assertThat(deleted).isFalse()
                assertThat(pathIdentifier).isEqualTo("path_to_node")
                assertThat(treeLevel).isEqualTo(2)
                assertThat(images.map { wireAdapter.toWire(it) }).containsExactlyInAnyOrder(firstImage, secondImage)
            }

            assertThat(
                DbCatalogCategoryTreeNodeImageJoin.getForCategoryTreeNode(session, categoryTreeNode.token)
                    .map { it.imageToken },
            ).containsExactlyInAnyOrder(firstImage.token!!.toToken(), secondImage.token!!.toToken())
        }

        serviceEventFixture.updateCategoryTreeNode(categoryTreeNode.token) { event ->
            event.copy(
                englishDisplayName = "Test Node (Should be deleted)",
                deleted = true,
                images = setOf(secondImage),
            )
        }

        val updatedSecondImage = secondImage.copy(
            url = "http://pics.com/second-updated.bmp",
            tags = listOf("Product", "hot", "warm"),
        )
        serviceEventFixture.updateImage(updatedSecondImage.token!!.toToken()) { event ->
            event.copy(
                url = "http://pics.com/second-updated.bmp",
                tags = setOf("Product", "hot", "warm"),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbNode = CategoryTreeNodeQueries.findByToken(session, categoryTreeNode.token)
            with(dbNode) {
                assertThat(englishDisplayName).isEqualTo("Test Node (Should be deleted)")
                assertThat(token).isEqualTo(categoryTreeNode.token)
                assertThat(parentNodeToken).isEqualTo(categoryTreeNode.parentNodeToken)
                assertThat(position).isEqualTo(15)
                assertThat(active).isTrue()
                assertThat(deleted).isTrue()
                assertThat(pathIdentifier).isEqualTo("path_to_node")
                assertThat(treeLevel).isEqualTo(2)
                assertThat(images.map { wireAdapter.toWire(it) }).containsExactly(updatedSecondImage)
            }

            assertThat(
                DbCatalogCategoryTreeNodeImageJoin.getForCategoryTreeNode(session, categoryTreeNode.token)
                    .map { it.imageToken },
            ).containsExactlyInAnyOrder(updatedSecondImage.token!!.toToken())
        }
    }

    @Test
    fun `deleting category tree node deletes and republishes product links`() {
        val scenario = testScenarioRunner.setup(testScenarioFactory)
        val categoryTreeNode = serviceEventFixture.createCategoryTreeNode(
            englishDisplayName = "Deleted Node",
            token = tokenGenerator.generateToken(TokenType.CATEGORY_TREE_NODE),
            pathIdentifier = "deleted_node",
        )
        transactor.callPrimary { session ->
            dbCategoryTreeNodeProductFactory.link(
                session = session,
                categoryTreeNode = CategoryTreeNodeQueries.findByToken(session, categoryTreeNode.token),
                product = productFetcher.findByToken(session, scenario.product.token!!.toToken()).toProductReference(),
            )
        }
        eventBus.clearAllEvents()
        jobPublisher.clearAllJobs()

        serviceEventFixture.updateCategoryTreeNode(categoryTreeNode.token) { it.copy(deleted = true) }

        deleteLinksJobHandler.handle(
            jobPublisher.publishedJobs<DeleteCategoryTreeNodeProductLinksJob>().single(),
        )
        deleteLinksChunkJobHandler.handle(
            jobPublisher.publishedJobs<DeleteCategoryTreeNodeProductLinksChunkJob>().single(),
        )

        transactor.callPrimaryReadOnly { session ->
            val link = CategoryTreeNodeProductQueries.getOrNull(
                session = session,
                categoryTreeNodeToken = categoryTreeNode.token,
                productToken = scenario.product.token!!.toToken(),
            )!!
            assertThat(link.deleted).isTrue()
        }
        assertThat(eventBus.takeEvents<CategoryTreeNodeProductEvent>())
            .singleElement()
            .satisfies { assertThat(it.deleted).isTrue() }

        jobPublisher.clearAllJobs()
        serviceEventFixture.updateCategoryTreeNode(categoryTreeNode.token) {
            it.copy(englishDisplayName = "Still Deleted")
        }
        assertThat(jobPublisher.publishedJobs<DeleteCategoryTreeNodeProductLinksJob>()).isEmpty()
    }

    @Test
    fun `category tree node localized data can sync independently from category tree node`() {
        val token = tokenGenerator.generateToken<CATEGORY_TREE_NODE>(TokenType.CATEGORY_TREE_NODE)
        val localizedData = serviceEventFixture.createCategoryTreeNodeLocalizedData(
            token = token,
            displayNameTranslation = Translation.userProvided("display-name-tr"),
            uniqueDisplayNameTranslation = Translation.userProvided("unique-display-name-tr"),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbAttributeValue = CategoryTreeNodeQueries.findByTokenOrNull(session, token)
            assertThat(dbAttributeValue).isNull()

            val dbLocalizedData = CategoryTreeNodeQueries.findLocalizedDataByTokenAndLocaleOrNull(
                session = session,
                token = token,
                localeKey = LocaleKey.ENGLISH,
            )
            assertThat(dbLocalizedData).isNotNull()
            assertThat(dbLocalizedData!!.displayNameTranslation?.toTranslation())
                .isEqualTo(localizedData.displayNameTranslation)
            assertThat(dbLocalizedData.uniqueDisplayNameTranslation?.toTranslation())
                .isEqualTo(localizedData.uniqueDisplayNameTranslation)
        }

        // Now associate,
        val taxonomyAttribute = serviceEventFixture.createCategoryTreeNode(
            pathIdentifier = "test_category",
            englishDisplayName = "Test category",
            token = token,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbAttribute = CategoryTreeNodeQueries.findByToken(session, taxonomyAttribute.token)
            assertThat(dbAttribute.localizedData).singleElement().satisfies { dbLocalizedData ->
                assertThat(dbLocalizedData).isNotNull()
                assertThat(dbLocalizedData!!.displayNameTranslation?.toTranslation())
                    .isEqualTo(localizedData.displayNameTranslation)
                assertThat(dbLocalizedData.uniqueDisplayNameTranslation?.toTranslation())
                    .isEqualTo(localizedData.uniqueDisplayNameTranslation)
            }
        }
    }

    @Test
    fun `upsert category tree node localized data`() {
        val token = tokenGenerator.generateToken<CATEGORY_TREE_NODE>(TokenType.CATEGORY_TREE_NODE)
        val localizedData = serviceEventFixture.createCategoryTreeNodeLocalizedData(
            token = token,
            localeKey = LocaleKey.FRENCH,
            displayNameTranslation = Translation.userProvided("display-name-tr"),
            uniqueDisplayNameTranslation = Translation.userProvided("unique-display-name-tr"),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbAttributeValue = CategoryTreeNodeQueries.findByTokenOrNull(session, token)
            assertThat(dbAttributeValue).isNull()

            val dbLocalizedData = CategoryTreeNodeQueries.findLocalizedDataByTokenAndLocaleOrNull(
                session = session,
                token = token,
                localeKey = LocaleKey.FRENCH,
            )
            assertThat(dbLocalizedData).isNotNull()
            assertThat(dbLocalizedData!!.localeKey).isEqualTo(LocaleKey.FRENCH)
            assertThat(dbLocalizedData.displayNameTranslation?.toTranslation())
                .isEqualTo(localizedData.displayNameTranslation)
            assertThat(dbLocalizedData.uniqueDisplayNameTranslation?.toTranslation())
                .isEqualTo(localizedData.uniqueDisplayNameTranslation)
        }

        val updated = serviceEventFixture.updateCategoryTreeNodeLocalizedData(token, LocaleKey.FRENCH) { event ->
            event.copy(
                displayNameTranslation = event.displayNameTranslation.copy(text = "new-display-name-tr"),
                uniqueDisplayNameTranslation = event.uniqueDisplayNameTranslation!!.copy(text = "new-unique-display-name-tr"),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbLocalizedData = CategoryTreeNodeQueries.findLocalizedDataByTokenAndLocaleOrNull(
                session = session,
                token = token,
                localeKey = LocaleKey.FRENCH,
            )

            assertThat(dbLocalizedData).isNotNull()
            assertThat(dbLocalizedData!!.localeKey).isEqualTo(LocaleKey.FRENCH)
            assertThat(dbLocalizedData.displayNameTranslation?.toTranslation())
                .isEqualTo(updated.displayNameTranslation)
            assertThat(dbLocalizedData.uniqueDisplayNameTranslation?.toTranslation())
                .isEqualTo(updated.uniqueDisplayNameTranslation)
        }
    }
}
