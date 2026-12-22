package com.faire.catalogs.products.backfill

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.catalogs.persistence.tax.queries.TaxonomyTypeAvalaraTaxCodeQueries
import com.faire.catalogs.products.tax.backfill.CategoryToTaxCodeMappingS3Backfill
import com.faire.core.env.Env.Companion.STAGING2
import com.faire.core.env.FakeEnv
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.persistence.Transactor
import com.faire.products.taxonomy.createTaxonomyType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TAXES)
@MiskTest(startService = true)
internal class CategoryToTaxCodeMappingS3BackfillTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Test
    fun `backfill creates taxonomy type avalara tax code from valid CSV line`() {
        val taxonomyType = serviceEventFixture.createTaxonomyType(
            name = "Test Category",
            groupName = "Test Group",
            deleted = false,
        )
        // Fixed format: col 0 = tt_token, col 1 = name (unused), col 2 = recommended_avatax_code
        val csvLine = "${taxonomyType.token.id},Test Category,P0000000"
        val csvContent = csvLine

        env.of(STAGING2) {
            s3Client.put(
                bucketName = S3Buckets.getTempEngineeringBucket(env),
                fileName = "category_to_tax_code_mapping.csv",
                content = csvContent,
            )

            backfila.runBackfill<CategoryToTaxCodeMappingS3Backfill>()
        }

        transactor.callPrimaryReadOnly { session ->
            val dbType = TaxonomyTypeQueries.getTypeByTokenOrNull(session, taxonomyType.token)
            assertThat(dbType).isNotNull()
            val mapping = TaxonomyTypeAvalaraTaxCodeQueries.findByTaxonomyTypeTokenOrNull(session, taxonomyType.token)
            assertThat(mapping).isNotNull()
            assertThat(mapping!!.avalaraTaxCode).isEqualTo("P0000000")
            assertThat(mapping.isRisky).isFalse()
        }
    }

    @Test
    fun `dry run does not persist and logs would-create message`() {
        val taxonomyType = serviceEventFixture.createTaxonomyType(
            name = "Dry Run Category",
            groupName = "Test Group",
            deleted = false,
        )
        val csvLine = "${taxonomyType.token.id},Dry Run Category,P9999999"
        env.of(STAGING2) {
            s3Client.put(
                bucketName = S3Buckets.getTempEngineeringBucket(env),
                fileName = "category_to_tax_code_mapping.csv",
                content = csvLine,
            )
            backfila.runBackfill<CategoryToTaxCodeMappingS3Backfill>(dryRun = true)
        }

        transactor.callPrimaryReadOnly { session ->
            val mapping = TaxonomyTypeAvalaraTaxCodeQueries.findByTaxonomyTypeTokenOrNull(session, taxonomyType.token)
            assertThat(mapping).isNull()
        }
    }
}
