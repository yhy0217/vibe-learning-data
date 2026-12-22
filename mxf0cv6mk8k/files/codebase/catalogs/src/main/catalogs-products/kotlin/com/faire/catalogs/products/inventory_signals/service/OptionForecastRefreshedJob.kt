package com.faire.catalogs.products.inventory_signals.service

import com.faire.catalogs.products.inventory_signals.OptionForecastRefreshedJobHandler
import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.annotations.DataSciencePublishedJob

/**
 * Notice from data science that the forecast behind Inventory Insights days-of-supply has been
 * recomputed for a set of product options. Published daily by an Airflow DAG straight into SQS rather
 * than by backend code, hence [DataSciencePublishedJob].
 *
 * Carries no forecast values — only which options moved. [OptionForecastRefreshedJobHandler]
 * converts the raw strings and publishes one [MaybeRecomputeOptionInventorySignalsJob].
 *
 * Nothing validates the body before it reaches here, and Gson instantiates this class without
 * running its constructor, so Kotlin's non-null checks never fire and a malformed body arrives as
 * nulls rather than as a parse error. The declared type says so instead of pretending otherwise.
 *
 * @property productOptionTokens options whose forecast changed, kept as the raw strings the DAG emits.
 *   Gson parses this body with no `Token` adapter registered, so a `Token<PRODUCT_OPTION>` would not
 *   survive the wire; the consumer converts after parsing. The property name is load-bearing — Gson's
 *   snake_case policy maps it to the DAG's `product_option_tokens` key, and a key the DAG renamed or
 *   dropped leaves the whole list null. Elements are nullable in turn because Gson's list adapter
 *   does not enforce the element type either.
 */
@DataSciencePublishedJob
internal data class OptionForecastRefreshedJob(
    val productOptionTokens: List<String?>?,
) : MqJob
