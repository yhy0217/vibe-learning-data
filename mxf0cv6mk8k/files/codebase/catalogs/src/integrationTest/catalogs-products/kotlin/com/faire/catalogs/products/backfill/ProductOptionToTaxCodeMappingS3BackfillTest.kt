package com.faire.catalogs.products.backfill

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.tax.queries.ProductOptionAvalaraTaxCodeQueries
import com.faire.catalogs.products.tax.backfill.ProductOptionToTaxCodeMappingS3Backfill
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.env.Env.Companion.STAGING2
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TAXES)
@MiskTest(startService = true)
internal class ProductOptionToTaxCodeMappingS3BackfillTest {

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
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var optionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setUp() {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)
        optionToken = product.options.single().token!!.toToken()
    }

    @Test
    fun `backfill creates product option avalara tax code from valid CSV line`() {
        // Fixed format: col 3 = product_option_token, col 9 = recommended_avatax_code
        val csvLine = "a,b,c,${optionToken.id},e,f,g,h,i,P0000000"
        env.of(STAGING2) {
            s3Client.put(
                bucketName = S3Buckets.getTempEngineeringBucket(env),
                fileName = "product_option_to_tax_code_mapping.csv",
                content = csvLine,
            )
            backfila.runBackfill<ProductOptionToTaxCodeMappingS3Backfill>()
        }

        transactor.callPrimaryReadOnly { session ->
            val dbOption = ProductOptionQueries.findByTokenOrNull(session, optionToken)
            assertThat(dbOption).isNotNull()
            val mapping = ProductOptionAvalaraTaxCodeQueries.findByProductOptionTokenOrNull(session, optionToken)
            assertThat(mapping).isNotNull()
            assertThat(mapping!!.avalaraTaxCode).isEqualTo("P0000000")
            assertThat(mapping.source).isEqualTo("backfill")
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `dry run does not persist and logs would-create message`() {
        val csvLine = "a,b,c,${optionToken.id},e,f,g,h,i,P9999999"
        env.of(STAGING2) {
            s3Client.put(
                bucketName = S3Buckets.getTempEngineeringBucket(env),
                fileName = "product_option_to_tax_code_mapping.csv",
                content = csvLine,
            )
            backfila.runBackfill<ProductOptionToTaxCodeMappingS3Backfill>(dryRun = true)
        }

        transactor.callPrimaryReadOnly { session ->
            val mapping = ProductOptionAvalaraTaxCodeQueries.findByProductOptionTokenOrNull(session, optionToken)
            assertThat(mapping).isNull()
        }

        assertThat(TestInfoAppender.messages).anyMatch { message ->
            message.contains("Dry run: would create/update mapping") &&
                message.contains(optionToken.id) &&
                message.contains("P9999999")
        }
    }
}
