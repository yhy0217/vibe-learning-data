package com.faire.shipping.pallet_shipping.service.brand_eligibility

import com.faire.common.mapToSet
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.csv.CsvResult
import com.faire.csv.rows.NonEmptyRowSequence
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.Transactor
import com.faire.shipping.pallet_shipping.persistence.brand_eligibility.DbPalletShippingBrandEligibility
import com.faire.shipping.pallet_shipping.persistence.brand_eligibility.PalletShippingBrandEligibilityQueries
import com.opencsv.CSVReader
import com.opencsv.exceptions.CsvException
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.io.IOException

private val logger = Logger.getLogger(ProductArea.SHIPPING)

private const val MAX_LOGGED_ERRORS = 5

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class PalletShippingBrandEligibilityIngestService @Inject constructor(
    private val s3Client: S3Client,
    @CrdbReadWrite private val transactor: Transactor,
) {
    /** Reads and parses the eligibility CSV from S3, returning null when missing, empty or malformed. */
    fun readEligibilityData(s3BucketName: String, s3FileName: String): List<PalletShippingBrandEligibilityData>? {
        try {
            return s3Client.readFile(s3BucketName, s3FileName) { inputStream ->
                val csvReaderIterator = CSVReader(inputStream.bufferedReader()).iterator()
                if (!csvReaderIterator.hasNext()) {
                    logger.error(
                        "Unable to read file from S3: File should not be empty",
                        CustomLogDetails.metadata("bucket" to s3BucketName, "file" to s3FileName),
                    )
                    return@readFile null
                }
                val parsedResults = PalletShippingBrandEligibilityCsvParser(
                    NonEmptyRowSequence(csvReaderIterator),
                ).parse()
                val successes = mutableListOf<PalletShippingBrandEligibilityData>()
                for (result in parsedResults) {
                    when (result) {
                        is CsvResult.Success -> successes.add(result.value.data)
                        is CsvResult.Failure -> {
                            logger.error(
                                "Unable to parse csv file",
                                CustomLogDetails.metadata(
                                    "bucket" to s3BucketName,
                                    "file" to s3FileName,
                                    "errors" to result.error.take(MAX_LOGGED_ERRORS),
                                ),
                            )
                            return@readFile null
                        }
                    }
                }
                if (successes.isEmpty()) {
                    logger.error(
                        "Unable to read file from S3: File should not be empty",
                        CustomLogDetails.metadata("bucket" to s3BucketName, "file" to s3FileName),
                    )
                    return@readFile null
                }
                return@readFile successes
            }
        } catch (e: IOException) {
            logger.error(e, "Unable to read file from S3", CustomLogDetails.metadata("bucket" to s3BucketName, "file" to s3FileName))
            return null
        } catch (e: CsvException) {
            logger.error(e, "Unable to parse csv file", CustomLogDetails.metadata("bucket" to s3BucketName, "file" to s3FileName))
            return null
        }
    }

    /**
     * Upserts `dag_eligible` for the given brands in one transaction, returning how many rows changed. Never touches
     * `admin_override`, and never removes or flips rows for brands that are not in [eligibilityData].
     */
    fun upsertDagEligibility(eligibilityData: List<PalletShippingBrandEligibilityData>): Int {
        val eligibleByBrand = eligibilityData.associate { it.brandToken to it.eligibleForPalletShipping }
        return transactor.callPrimary { session ->
            val existingByBrand = PalletShippingBrandEligibilityQueries.findByBrandTokens(
                session = session,
                brandTokens = eligibilityData.mapToSet { it.brandToken },
            ).associateBy { it.brandToken }

            var changedCount = 0
            for ((brandToken, eligible) in eligibleByBrand) {
                val dbExisting = existingByBrand[brandToken]
                if (dbExisting == null) {
                    DbPalletShippingBrandEligibility.Factory.create(
                        session = session,
                        brandToken = brandToken,
                        isEligibleFromDag = eligible,
                        adminOverride = null,
                    )
                    changedCount++
                } else if (dbExisting.isEligibleFromDag != eligible) {
                    dbExisting.updateIsEligibleFromDag(session, eligible)
                    changedCount++
                }
            }
            changedCount
        }
    }
}
