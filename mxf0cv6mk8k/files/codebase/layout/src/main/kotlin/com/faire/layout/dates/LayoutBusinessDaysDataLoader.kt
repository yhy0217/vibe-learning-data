package com.faire.layout.dates

import com.faire.dates.BusinessDaysCalculator
import com.faire.layout.persistence.DbGlobalHolidayTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/**
 * Reads public holidays from Layout's own replica, so [BusinessDaysCalculator] resolves without reaching into
 * another service. Mirrors `CartsBusinessDaysDataLoader`.
 */
@Singleton
internal class LayoutBusinessDaysDataLoader @Inject constructor(
    private val transactor: Transactor,
) : BusinessDaysCalculator.BusinessDaysDataLoader {
    override fun loadHolidaysInYearForCountryForCache(
        keys: Set<BusinessDaysCalculator.CacheKey>,
    ): Map<BusinessDaysCalculator.CacheKey, Set<DateTime>> {
        return keys.associateWith { (country, year) ->
            transactor.callReplicaReadOnly { session ->
                session.createYawnProjectedCriteria(DbGlobalHolidayTable) { holidays ->
                    addEq(holidays.cid.country, country)
                    addBetween(
                        holidays.cid.dateOfHoliday,
                        DateTime(year, 1, 1, 0, 0),
                        DateTime(year + 1, 1, 1, 0, 0),
                    )
                    project(holidays.cid.dateOfHoliday)
                }
                    .set()
            }
        }
    }
}
