package com.faire.shipments

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.GEONAMES_POSTAL_CODE_MAPPING
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.StateOrProvince
import com.faire.shipments.geonames.DbGeonamesPostalCodeMapping
import com.faire.shipments.geonames.DbGeonamesPostalCodeMappingTable
import com.faire.shipments.geonames.GeonamesPostalCodeMappingQueries
import com.faire.shipping.TestShippingAppModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val GEONAMES_PLACE_NAME = "San Francisco"
private const val POSTAL_CODE = "94107"
private const val LATITUDE = 37.7749
private const val LONGITUDE = -122.4194
private const val NEW_YORK_PLACE_NAME = "Albany"
private const val VANCOUVER_PLACE_NAME = "Vancouver"
private const val NEW_YORK_POSTAL_CODE = "12207"
private const val VANCOUVER_POSTAL_CODE = "V6B 1A1"
private const val NEW_YORK_LATITUDE = 42.6526
private const val NEW_YORK_LONGITUDE = -73.7562
private const val VANCOUVER_LATITUDE = 49.2827
private const val VANCOUVER_LONGITUDE = -123.1207
private const val BATCH_TEST_TOTAL_MATCHING_RECORDS = 501
private const val BATCH_TEST_NON_MATCHING_RECORDS = 1
private const val BATCH_TEST_PLACE_NAME_PREFIX = "Batch place "
private const val BATCH_TEST_POSTAL_CODE_PREFIX = "BPC"
private const val BATCH_TEST_NON_MATCHING_PLACE_NAME = "Batch noise place"
private const val BATCH_TEST_NON_MATCHING_POSTAL_CODE = "BNPC"

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class DbGeonamesPostalCodeMappingTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `factory should persist geonames postal codes mapping`() {
        val token = transactor.callPrimary { session ->
            DbGeonamesPostalCodeMapping.Factory.create(
                session = session,
                country = Country.USA,
                stateOrProvince = StateOrProvince.USA_CA,
                geonamesPlaceName = GEONAMES_PLACE_NAME,
                postalCode = POSTAL_CODE,
                latitude = LATITUDE,
                longitude = LONGITUDE,
            ).token
        }

        transactor.callPrimaryReadOnly { session ->
            val dbGeonamesPostalCodeMapping = findByToken(session = session, token = token)!!
            with(dbGeonamesPostalCodeMapping) {
                assertThat(country).isEqualTo(Country.USA)
                assertThat(stateOrProvince).isEqualTo(StateOrProvince.USA_CA)
                assertThat(geonamesPlaceName).isEqualTo(GEONAMES_PLACE_NAME)
                assertThat(postalCode).isEqualTo(POSTAL_CODE)
                assertThat(latitude).isEqualTo(LATITUDE)
                assertThat(longitude).isEqualTo(LONGITUDE)
            }
        }
    }

    @Test
    fun `queries should return mappings filtered by country and state or province`() {
        val expectedToken = transactor.callPrimary { session ->
            val dbCaliforniaMapping = DbGeonamesPostalCodeMapping.Factory.create(
                session = session,
                country = Country.USA,
                stateOrProvince = StateOrProvince.USA_CA,
                geonamesPlaceName = GEONAMES_PLACE_NAME,
                postalCode = POSTAL_CODE,
                latitude = LATITUDE,
                longitude = LONGITUDE,
            )
            DbGeonamesPostalCodeMapping.Factory.create(
                session = session,
                country = Country.USA,
                stateOrProvince = StateOrProvince.USA_NY,
                geonamesPlaceName = NEW_YORK_PLACE_NAME,
                postalCode = NEW_YORK_POSTAL_CODE,
                latitude = NEW_YORK_LATITUDE,
                longitude = NEW_YORK_LONGITUDE,
            )
            DbGeonamesPostalCodeMapping.Factory.create(
                session = session,
                country = Country.CAN,
                stateOrProvince = StateOrProvince.CAN_BC,
                geonamesPlaceName = VANCOUVER_PLACE_NAME,
                postalCode = VANCOUVER_POSTAL_CODE,
                latitude = VANCOUVER_LATITUDE,
                longitude = VANCOUVER_LONGITUDE,
            )
            dbCaliforniaMapping.token
        }

        transactor.callPrimaryReadOnly { session ->
            val dbGeonamesPostalCodeMappings = GeonamesPostalCodeMappingQueries.findByCountryAndStateOrProvince(
                session = session,
                country = Country.USA,
                stateOrProvince = StateOrProvince.USA_CA,
            )

            assertThat(dbGeonamesPostalCodeMappings).singleElement().satisfies { dbGeonamesPostalCodeMapping ->
                assertThat(dbGeonamesPostalCodeMapping.token).isEqualTo(expectedToken)
                assertThat(dbGeonamesPostalCodeMapping.geonamesPlaceName).isEqualTo(GEONAMES_PLACE_NAME)
            }
        }
    }

    @Test
    fun `queries should return all mappings when results span multiple query batches`() {
        transactor.callPrimary { session ->
            repeat(BATCH_TEST_TOTAL_MATCHING_RECORDS) { index ->
                DbGeonamesPostalCodeMapping.Factory.create(
                    session = session,
                    country = Country.USA,
                    stateOrProvince = StateOrProvince.USA_CA,
                    geonamesPlaceName = "$BATCH_TEST_PLACE_NAME_PREFIX$index",
                    postalCode = "$BATCH_TEST_POSTAL_CODE_PREFIX$index",
                    latitude = LATITUDE + index,
                    longitude = LONGITUDE - index,
                )
            }

            repeat(BATCH_TEST_NON_MATCHING_RECORDS) {
                DbGeonamesPostalCodeMapping.Factory.create(
                    session = session,
                    country = Country.USA,
                    stateOrProvince = StateOrProvince.USA_NY,
                    geonamesPlaceName = BATCH_TEST_NON_MATCHING_PLACE_NAME,
                    postalCode = BATCH_TEST_NON_MATCHING_POSTAL_CODE,
                    latitude = NEW_YORK_LATITUDE,
                    longitude = NEW_YORK_LONGITUDE,
                )
            }
        }

        transactor.callPrimaryReadOnly { session ->
            val dbGeonamesPostalCodeMappings = GeonamesPostalCodeMappingQueries.findByCountryAndStateOrProvince(
                session = session,
                country = Country.USA,
                stateOrProvince = StateOrProvince.USA_CA,
            )

            assertThat(dbGeonamesPostalCodeMappings).hasSize(BATCH_TEST_TOTAL_MATCHING_RECORDS)
            assertThat(dbGeonamesPostalCodeMappings)
                .allMatch { dbGeonamesPostalCodeMapping ->
                    dbGeonamesPostalCodeMapping.country == Country.USA &&
                        dbGeonamesPostalCodeMapping.stateOrProvince == StateOrProvince.USA_CA
                }
        }
    }

    private fun findByToken(
        session: ReadSession,
        token: Token<GEONAMES_POSTAL_CODE_MAPPING>,
    ): DbGeonamesPostalCodeMapping? {
        return session.createYawnCriteria(DbGeonamesPostalCodeMappingTable) { geonamesPostalCodeMapping ->
            addEq(geonamesPostalCodeMapping.token, token)
        }.uniqueResult()
    }
}
