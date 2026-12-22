package com.faire.shipping.persistence.entities

import com.faire.persistence.DbEntity
import javax.persistence.MappedSuperclass

/**
 * Column layout shared by every entity mapped to the `retailers` table on the shipping side.
 *
 * Shipping replicates only a retailer's existence, so there are no shared application-logic columns to declare yet.
 * The base exists so that both versions of the table are provably the same projection: `id`, `token`, `version` and
 * `source_version` are mapped differently by each version, and the monolith's own `retailers` columns are not
 * replicated into CockroachDB at all.
 */
@MappedSuperclass
abstract class DbShippingRetailerBase : DbEntity
