package com.faire.shipping.guaranteed_dtf.service

import com.faire.common.mapToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.csv.CsvResult
import com.faire.csv.rows.NonEmptyRowSequence
import com.faire.persistence.Transactor
import com.faire.shipments.shipping_profile.BrandShippingPreferenceQueries
import com.faire.shipments.shipping_profile.DbBrandShippingPreference
import com.faire.shipments.shipping_profile.DbBrandShippingPreference.ShippingFeesTerms.DEFAULT_SHIPPING_FEES_TERMS
import com.faire.shipments.shipping_profile.DbBrandShippingPreference.ShippingFeesTerms.UPFRONT_DUTIES_TAXES_FEES
import com.opencsv.CSVReader
import com.opencsv.exceptions.CsvException
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.io.IOException

private val logger = Logger.getLogger(ProductArea.DUTIES)

/** Processes CSV files from S3 to update brand eligibility for Guaranteed Duties, Taxes, and Fees. */
@Singleton
@TagProductArea(ProductArea.DUTIES)
class GuaranteedDtfBrandEligibilityService @Inject internal constructor(
    private val s3Client: S3Client,
    private val transactor: Transactor,
    private val brandShippingPreferenceFactory: DbBrandShippingPreference.Factory,
) {
    /** Reads and parses the brand eligibility CSV from S3, returning null when missing, empty or malformed. */
    fun readEligibilityData(s3BucketName: String, s3FileName: String): List<GuaranteedDtfBrandEligibilityData>? {
        try {
            return s3Client.readFile(s3BucketName, s3FileName) { inputStream ->
                val csvReader = CSVReader(inputStream.bufferedReader())
                val csvReaderIterator = csvReader.iterator()
                if (!csvReaderIterator.hasNext()) {
                    logger.error("Unable to read file from S3: File should not be empty")
                    return@readFile null
                }
                val parsedResults = GuaranteedDtfBrandEligibilityCsvParser(NonEmptyRowSequence(csvReaderIterator)).parse()
                val successes = mutableListOf<GuaranteedDtfBrandEligibilityData>()
                for (result in parsedResults) {
                    when (result) {
                        is CsvResult.Success -> successes.add(result.value.data)
                        is CsvResult.Failure -> {
                            logger.error("Unable to parse csv file: ${result.error}")
                            return@readFile null
                        }
                    }
                }
                return@readFile successes
            }
        } catch (e: IOException) {
            logger.error("Unable to read file from S3: ${e.message}")
            return null
        } catch (e: CsvException) {
            logger.error("Unable to parse csv file: ${e.message}")
            return null
        }
    }

    /**
     * Applies the eligibility rows to brand shipping preferences in one transaction, returning how many brands changed.
     * Callers should pass bounded chunks and must route to the owner DB first.
     */
    fun updateBrandEligibility(eligibilityData: List<GuaranteedDtfBrandEligibilityData>): Int {
        return transactor.callPrimary { session ->
            val preferences = BrandShippingPreferenceQueries.getBrandShippingPreferencesForBrands(
                session = session,
                brandTokens = eligibilityData.mapToSet { it.brandToken },
            ).toMutableMap()

            var changedCount = 0
            for (data in eligibilityData) {
                val newShippingFeesTerms = data.shippingFeesTerms()
                val existingPreference = preferences[data.brandToken]
                if (existingPreference == null) {
                    preferences[data.brandToken] = brandShippingPreferenceFactory.create(
                        session = session,
                        brandToken = data.brandToken,
                        defaultShippingFeesTerms = newShippingFeesTerms,
                    )
                    changedCount++
                } else if (existingPreference.defaultShippingFeesTerms != newShippingFeesTerms) {
                    existingPreference.defaultShippingFeesTerms = newShippingFeesTerms
                    session.update(existingPreference)
                    changedCount++
                }
            }
            changedCount
        }
    }

    private fun GuaranteedDtfBrandEligibilityData.shippingFeesTerms(): DbBrandShippingPreference.ShippingFeesTerms {
        return if (eligibleForUpfrontDtf) UPFRONT_DUTIES_TAXES_FEES else DEFAULT_SHIPPING_FEES_TERMS
    }
}
