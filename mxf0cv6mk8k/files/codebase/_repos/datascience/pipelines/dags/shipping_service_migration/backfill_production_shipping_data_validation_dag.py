from datetime import datetime, timezone

from airflow.sdk import DAG  # noqa: F401  # required for dag_discovery_safe_mode

from dags.shipping_service_migration.utils.dag_factory import (
    BACKFILL_SCHEDULE_INTERVAL,
    build_shipping_migration_validation_dag,
)
from include.config.constants import IS_PRODUCTION

dag = build_shipping_migration_validation_dag(
    env="production",
    database="analytics",
    alert_on_failure=IS_PRODUCTION,
    is_backfill=True,
    start_date=datetime(2026, 1, 1, tzinfo=timezone.utc),
    schedule=BACKFILL_SCHEDULE_INTERVAL,
    tags=["shipping-migration-production-backfill"],
    # Weekly going forward. catchup=True would enqueue every week since
    # start_date; operators can still Trigger DAG w/ config for a range.
    catchup=False,
)
