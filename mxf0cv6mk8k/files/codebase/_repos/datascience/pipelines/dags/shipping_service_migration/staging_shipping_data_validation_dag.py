from datetime import datetime, timezone

from airflow.sdk import DAG  # noqa: F401  # required for dag_discovery_safe_mode

from dags.shipping_service_migration.utils.dag_factory import (
    build_shipping_migration_validation_dag,
)

dag = build_shipping_migration_validation_dag(
    env="staging",
    database="staging_analytics",
    is_backfill=False,
    start_date=datetime(2026, 1, 1, tzinfo=timezone.utc),
    schedule="0 */4 * * *",  # every 4 hours
    tags=["shipping-migration-staging"],
    catchup=False,
)
