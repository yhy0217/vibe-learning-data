package com.faire.carts.loaders

import com.faire.carts.persistence.DbGlobalHolidayTable
import com.faire.dates.BusinessDaysCalculator
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class CartsBusinessDaysDataLoader @Inject constructor(
    private val transactor: Transactor,
) : BusinessDaysCalculator.BusinessDaysDataLoader {
    override fun loadHolidaysInYearForCountryForCache(
        keys: Set<BusinessDaysCalculator.CacheKey>,
    ): Map<BusinessDaysCalculator.CacheKey, Set<DateTime>> {
        return keys.associateWith { (country, year) ->
            transactor.callReplicaReadOnly { session ->
                session.createYawnProjectedCriteria(DbGlobalHolidayTable) { holidays ->
                    addEq(holidays.country, country)
                    addBetween(
                        holidays.dateOfHoliday,
                        DateTime(year, 1, 1, 0, 0),
                        DateTime(year + 1, 1, 1, 0, 0),
                    )
                    project(holidays.dateOfHoliday)
                }
                    .set()
            }
        }
    }
}
