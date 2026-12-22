package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.entities.DbCatalogPhysicalMeasurements
import com.faire.persistence.EntityQueries

internal object PhysicalMeasurementsQueries :
    EntityQueries<DbCatalogPhysicalMeasurements>(DbCatalogPhysicalMeasurements::class.java)
