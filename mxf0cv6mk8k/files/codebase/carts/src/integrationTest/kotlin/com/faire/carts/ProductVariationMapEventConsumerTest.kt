package com.faire.carts

import com.faire.carts.persistence.DbProductOptionLocalizedVariationFields
import com.faire.carts.persistence.DbProductOptionLocalizedVariationFieldsTable
import com.faire.carts.persistence.DbProductOptionTable
import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.catalogs.products.VariationFields
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.createProductVariationMap
import com.faire.catalogs.products.singleProductOptionOrNull
import com.faire.catalogs.products.singleVariationMap
import com.faire.catalogs.products.updateProductOption
import com.faire.catalogs.products.updateProductVariationMap
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.ListAssert
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class ProductVariationMapEventConsumerTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Test
    @RunJobs
    fun `syncing variation style group and style group names`() {
        val product = serviceEventFixture.createProduct()
        val productToken = product.token
        serviceEventFixture.createProductVariationMap(productToken, product.brandToken)

        val productOption1 = serviceEventFixture.createProductOption(
            productToken = productToken,
            variationFieldsByLocale = mapOf(
                LocaleKey.ENGLISH to VariationFields(styleName = "firefly, wool", styleGroupName = "xs"),
                LocaleKey.FRENCH to VariationFields(styleName = "fr:firefly, fr:wool", styleGroupName = "fr:xs"),
            ),
        )

        val productOption2 = serviceEventFixture.createProductOption(
            productToken = productToken,
            variationFieldsByLocale = mapOf(
                LocaleKey.ENGLISH to VariationFields(styleName = "periwinkle, linen", styleGroupName = "L"),
                LocaleKey.FRENCH to VariationFields(styleName = "fr:periwinkle, fr:linen", styleGroupName = "fr:L"),
                LocaleKey.GERMAN to VariationFields(styleName = "de:periwinkle, de:linen", styleGroupName = "de:L"),
            ),
        )

        // consume the queued FetchVariationMapLocalizedDataJobs to ensure they don't pollute test data
        clock.advance(5, TimeUnit.MINUTES)
        jobPublisher.processDelayedJobs()

        updateProductOptionLocalizedData(productOption1.token)

        // when product option are created, corresponding initial entries are created in DbProductOptionLocalizedVariationFields
        // assert that the updated localized data have not sync via product option update
        transactor.callReplicaReadOnly { session ->
            val option1Rows = session.createYawnCriteria(DbProductOptionLocalizedVariationFieldsTable) { fields ->
                addEq(fields.cid.productOptionToken, productOption1.token)
            }
                .list()

            assertThat(option1Rows).containsVariationDataInAnyOrder(
                Triple(LocaleKey.ENGLISH, "firefly, wool", "xs"),
                Triple(LocaleKey.FRENCH, "fr:firefly, fr:wool", "fr:xs"),
            )

            val option2Rows = session.createYawnCriteria(DbProductOptionLocalizedVariationFieldsTable) { fields ->
                addEq(fields.cid.productOptionToken, productOption2.token)
            }
                .list()

            assertThat(option2Rows).containsVariationDataInAnyOrder(
                Triple(LocaleKey.ENGLISH, "periwinkle, linen", "L"),
                Triple(LocaleKey.FRENCH, "fr:periwinkle, fr:linen", "fr:L"),
                Triple(LocaleKey.GERMAN, "de:periwinkle, de:linen", "de:L"),
            )
        }

        serviceEventFixture.updateProductVariationMap(productToken) { productVariationMapEvent ->
            productVariationMapEvent.copy(
                productToken = productToken,
                brandToken = productOption1.brandToken,
                version = serviceEventFixture.singleVariationMap(productToken).version,
                entries = listOf(),
            )
        }
        clock.advance(5, TimeUnit.MINUTES)
        jobPublisher.processDelayedJobs()

        transactor.callReplicaReadOnly { session ->
            val option1Rows = session.createYawnCriteria(DbProductOptionLocalizedVariationFieldsTable) { fields ->
                addEq(fields.cid.productOptionToken, productOption1.token)
            }
                .list()

            // new translation for option1 in german and styleGroupName is updated
            assertThat(option1Rows).containsVariationDataInAnyOrder(
                Triple(LocaleKey.ENGLISH, "firefly, wool", "xs"),
                Triple(LocaleKey.FRENCH, "fr:firefly, fr:wool", "fr:xs"),
                Triple(LocaleKey.GERMAN, "de:firefly, de:wool", "de:xs"),
            )

            // no change to option2
            val option2Rows = session.createYawnCriteria(DbProductOptionLocalizedVariationFieldsTable) { fields ->
                addEq(fields.cid.productOptionToken, productOption2.token)
            }
                .list()

            assertThat(option2Rows).containsVariationDataInAnyOrder(
                Triple(LocaleKey.ENGLISH, "periwinkle, linen", "L"),
                Triple(LocaleKey.FRENCH, "fr:periwinkle, fr:linen", "fr:L"),
                Triple(LocaleKey.GERMAN, "de:periwinkle, de:linen", "de:L"),
            )
        }
    }

    @Test
    @RunJobs
    fun `catalogs version is lower than event version, current job will be ignored`() {
        val product = serviceEventFixture.createProduct()
        val productToken = product.token
        serviceEventFixture.createProductVariationMap(productToken, product.brandToken)

        val productOption1 = serviceEventFixture.createProductOption(
            productToken = productToken,
            variationFieldsByLocale = mapOf(
                LocaleKey.ENGLISH to VariationFields(styleName = "firefly, wool", styleGroupName = "xs"),
                LocaleKey.FRENCH to VariationFields(styleName = "fr:firefly, fr:wool", styleGroupName = "fr:xs"),
            ),
        )

        // consume the queued FetchVariationMapLocalizedDataJobs to ensure they don't pollute test data
        clock.advance(5, TimeUnit.MINUTES)
        jobPublisher.processDelayedJobs()

        updateProductOptionLocalizedData(productOption1.token)

        transactor.callReplicaReadOnly { session ->
            val option1Rows = session.createYawnCriteria(DbProductOptionLocalizedVariationFieldsTable) { fields ->
                addEq(fields.cid.productOptionToken, productOption1.token)
            }
                .list()

            assertThat(option1Rows).containsVariationDataInAnyOrder(
                Triple(LocaleKey.ENGLISH, "firefly, wool", "xs"),
                Triple(LocaleKey.FRENCH, "fr:firefly, fr:wool", "fr:xs"),
            )
        }

        // set event version to be higher than catalogs response version
        // this doesn't use the service fixture, since the "catalogs response" is based on service fixture state
        // and this test is checking for a mismatch between the event and the fetched response
        val event = ProductVariationMapEvent(
            productToken = productToken,
            brandToken = productOption1.brandToken,
            version = serviceEventFixture.singleVariationMap(productToken).version + 1,
            entries = listOf(),
        )
        eventBus.simulatePublish(event)
        clock.advance(5, TimeUnit.MINUTES)
        jobPublisher.processDelayedJobs()

        // no updates
        transactor.callReplicaReadOnly { session ->
            val option1Rows = session.createYawnCriteria(DbProductOptionLocalizedVariationFieldsTable) { fields ->
                addEq(fields.cid.productOptionToken, productOption1.token)
            }
                .list()

            assertThat(option1Rows).containsVariationDataInAnyOrder(
                Triple(LocaleKey.ENGLISH, "firefly, wool", "xs"),
                Triple(LocaleKey.FRENCH, "fr:firefly, fr:wool", "fr:xs"),
            )
        }
    }

    @Test
    @RunJobs
    fun `job completes when product has multiple options but only one has variation map data`() {
        val product = serviceEventFixture.createProduct()
        val productToken = product.token
        serviceEventFixture.createProductVariationMap(productToken, product.brandToken)

        val productOption1 = serviceEventFixture.createProductOption(
            productToken = productToken,
            variationFieldsByLocale = mapOf(
                LocaleKey.ENGLISH to VariationFields(styleName = "blue, cotton", styleGroupName = "M"),
            ),
        )

        val productOption2 = serviceEventFixture.createProductOption(
            productToken = productToken,
            variationFieldsByLocale = mapOf(
                LocaleKey.ENGLISH to VariationFields(styleName = "red, silk", styleGroupName = "L"),
            ),
        )

        // consume the queued FetchVariationMapLocalizedDataJobs to ensure they don't pollute test data
        clock.advance(5, TimeUnit.MINUTES)
        jobPublisher.processDelayedJobs()

        // Trigger a variation map update event - this will create a FetchVariationMapLocalizedDataJob
        // with both product option tokens.
        serviceEventFixture.updateProductVariationMap(productToken) { productVariationMapEvent ->
            productVariationMapEvent.copy(
                productToken = productToken,
                brandToken = product.brandToken,
                version = serviceEventFixture.singleVariationMap(productToken).version,
                entries = listOf(),
            )
        }

        // Delete productOption2's localized variation fields so that only productOption1 has data.
        transactor.callPrimary { session ->
            val option2Rows = session.createYawnCriteria(DbProductOptionLocalizedVariationFieldsTable) { fields ->
                addEq(fields.cid.productOptionToken, productOption2.token)
            }.list()
            for (option2Row in option2Rows) {
                session.delete(option2Row)
            }
        }

        // Sanity-check that productOption2 now has no localized variation fields.
        transactor.callReplicaReadOnly { session ->
            val option2Rows = session.createYawnCriteria(DbProductOptionLocalizedVariationFieldsTable) { fields ->
                addEq(fields.cid.productOptionToken, productOption2.token)
            }.list()
            assertThat(option2Rows).isEmpty()
        }

        // Process the delayed job — must not abort even though productOption2 has no rows.
        clock.advance(5, TimeUnit.MINUTES)
        jobPublisher.processDelayedJobs()

        // productOption1 still has its localized variation fields (job completed successfully).
        transactor.callReplicaReadOnly { session ->
            val option1Rows = session.createYawnCriteria(DbProductOptionLocalizedVariationFieldsTable) { fields ->
                addEq(fields.cid.productOptionToken, productOption1.token)
            }.list()

            assertThat(option1Rows).containsVariationDataInAnyOrder(
                Triple(LocaleKey.ENGLISH, "blue, cotton", "M"),
            )
        }
    }

    @Test
    @RunJobs
    fun `job skips gracefully when none of the product options have localized variation fields`() {
        val product = serviceEventFixture.createProduct()
        val productToken = product.token
        serviceEventFixture.createProductVariationMap(productToken, product.brandToken)

        val productOption1 = serviceEventFixture.createProductOption(
            productToken = productToken,
            variationFieldsByLocale = mapOf(
                LocaleKey.ENGLISH to VariationFields(styleName = "blue, cotton", styleGroupName = "M"),
            ),
        )

        val productOption2 = serviceEventFixture.createProductOption(
            productToken = productToken,
            variationFieldsByLocale = mapOf(
                LocaleKey.ENGLISH to VariationFields(styleName = "red, silk", styleGroupName = "L"),
            ),
        )

        // consume the queued FetchVariationMapLocalizedDataJobs to ensure they don't pollute test data
        clock.advance(5, TimeUnit.MINUTES)
        jobPublisher.processDelayedJobs()

        // Trigger a variation map update — this enqueues a delayed job that carries both
        // option tokens and a non-null variationMapVersion.
        serviceEventFixture.updateProductVariationMap(productToken) { productVariationMapEvent ->
            productVariationMapEvent.copy(
                productToken = productToken,
                brandToken = product.brandToken,
                version = serviceEventFixture.singleVariationMap(productToken).version,
                entries = listOf(),
            )
        }

        // Simulate the race condition where all localized variation rows for this product's
        // options are gone by the time the delayed job executes (e.g., product archived /
        // options swapped in the 5-minute window).
        transactor.callPrimary { session ->
            val allRows = session.createYawnCriteria(DbProductOptionLocalizedVariationFieldsTable) { fields ->
                addIn(fields.cid.productOptionToken, listOf(productOption1.token, productOption2.token))
            }.list()
            for (row in allRows) {
                session.delete(row)
            }
        }

        // The job must skip, not throw IllegalStateException → ABORT.
        clock.advance(5, TimeUnit.MINUTES)
        jobPublisher.processDelayedJobs()

        transactor.callReplicaReadOnly { session ->
            val allRows = session.createYawnCriteria(DbProductOptionLocalizedVariationFieldsTable) { fields ->
                addIn(fields.cid.productOptionToken, listOf(productOption1.token, productOption2.token))
            }.list()
            assertThat(allRows).isEmpty()
        }
    }

    @Test
    @RunJobs
    fun `job does not bump parent DbProductOption version when syncing localized fields`() {
        val product = serviceEventFixture.createProduct()
        val productToken = product.token
        serviceEventFixture.createProductVariationMap(productToken, product.brandToken)

        val productOption = serviceEventFixture.createProductOption(
            productToken = productToken,
            variationFieldsByLocale = mapOf(
                LocaleKey.ENGLISH to VariationFields(styleName = "firefly, wool", styleGroupName = "xs"),
            ),
        )

        // Drain the initial fetch jobs.
        clock.advance(5, TimeUnit.MINUTES)
        jobPublisher.processDelayedJobs()

        // Skew the fixture so the carts DB has stale localized data compared to catalogs:
        //  - Manually bump the local sourceVersion ahead of the fixture so the upcoming
        //    ProductOptionEvent is ignored by the standard replication path (this prevents
        //    the carts side from learning about FRENCH via the ProductOptionEvent).
        //  - Update the fixture's option to also include FRENCH variation fields.
        // After this, when the fetch job runs, the catalogs RPC returns ENGLISH + FRENCH,
        // but carts only has an ENGLISH row — the job must insert a new FRENCH row.
        updateProductOptionLocalizedData(productOption.token)

        // Capture the parent's @Version AFTER the legitimate updates above but BEFORE the
        // fetch job runs. The fetch job must not bump this version when writing the new
        // child rows — bumping it races with concurrent product-option replication writes
        // and causes CRDB WriteTooOldErrors.
        val versionBeforeJob = transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbProductOptionTable) { row ->
                addEq(row.token, productOption.token)
            }.uniqueResult()!!.version
        }

        // Trigger a ProductVariationMapEvent to enqueue the fetch job.
        serviceEventFixture.updateProductVariationMap(productToken) { event ->
            event.copy(
                productToken = productToken,
                brandToken = product.brandToken,
                version = serviceEventFixture.singleVariationMap(productToken).version,
                entries = listOf(),
            )
        }

        clock.advance(5, TimeUnit.MINUTES)
        jobPublisher.processDelayedJobs()

        transactor.callReplicaReadOnly { session ->
            val versionAfterJob = session.createYawnCriteria(DbProductOptionTable) { row ->
                addEq(row.token, productOption.token)
            }.uniqueResult()!!.version
            assertThat(versionAfterJob).isEqualTo(versionBeforeJob)

            // The fetch job should have inserted the new FRENCH row and the GERMAN row that
            // updateProductOptionLocalizedData injected, without bumping the parent version.
            val rows = session.createYawnCriteria(DbProductOptionLocalizedVariationFieldsTable) { fields ->
                addEq(fields.cid.productOptionToken, productOption.token)
            }.list()
            assertThat(rows).containsVariationDataInAnyOrder(
                Triple(LocaleKey.ENGLISH, "firefly, wool", "xs"),
                Triple(LocaleKey.FRENCH, "fr:firefly, fr:wool", "fr:xs"),
                Triple(LocaleKey.GERMAN, "de:firefly, de:wool", "de:xs"),
            )
        }
    }

    private fun updateProductOptionLocalizedData(productOptionToken: Token<PRODUCT_OPTION>) {
        // set the local version to be ahead of the service fixture so that it does not sync during the localized data update
        val serviceFixtureVersion = serviceEventFixture.singleProductOptionOrNull(productOptionToken)!!.version
        transactor.callPrimary { session ->
            val dbProductOption = session.createYawnCriteria(DbProductOptionTable) { productOption ->
                addEq(productOption.token, productOptionToken)
            }.uniqueResult()!!
            dbProductOption.sourceVersion = serviceFixtureVersion + 2
            session.update(dbProductOption)
        }

        serviceEventFixture.updateProductOption(productOptionToken) { productOption ->
            productOption.copy(
                variationFieldsByLocale = mapOf(
                    LocaleKey.GERMAN to VariationFields(
                        styleName = "de:firefly, de:wool",
                        styleGroupName = "de:xs",
                    ),
                    LocaleKey.ENGLISH to VariationFields(
                        styleName = "firefly, wool",
                        styleGroupName = "xs",
                    ),
                    LocaleKey.FRENCH to VariationFields(
                        styleName = "fr:firefly, fr:wool",
                        styleGroupName = "fr:xs",
                    ),
                ),
            )
        }
    }
}

private fun ListAssert<DbProductOptionLocalizedVariationFields>.containsVariationDataInAnyOrder(
    vararg expected: Triple<LocaleKey, String, String>,
) {
    extracting<Triple<LocaleKey, String, String>> { Triple(it.cid.localeId, it.styleName, it.styleGroupName) }
        .containsExactlyInAnyOrder(*expected)
}
