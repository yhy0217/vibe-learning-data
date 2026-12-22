package com.faire.backfila.client

import app.cash.backfila.protos.clientservice.KeyRange
import okio.ByteString

/**
 * Contains information available at any stage in a backfill. [range] is the primary key range the backfill was created
 * with, set when it is created and null after.
 */
open class BaseBackfillConfig<Param : Any>(
    open val parameters: Param,
    open val parametersMap: Map<String, ByteString>,
    open val dryRun: Boolean = true,
    open val range: KeyRange? = null,
)

/** Contains information available after a backfill has been created. */
class BackfillConfig<Param : Any>(
    override val parameters: Param,
    override val parametersMap: Map<String, ByteString>,
    override val dryRun: Boolean = true,
    val backfillId: String,
) : BaseBackfillConfig<Param>(parameters, parametersMap, dryRun)
