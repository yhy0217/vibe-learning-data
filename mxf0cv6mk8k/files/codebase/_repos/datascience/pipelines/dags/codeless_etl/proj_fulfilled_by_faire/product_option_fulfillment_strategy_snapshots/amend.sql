-- owner: alexandra.cerf@faire.com
-- owning_department: Strategy and Analytics R&D
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- schedule: 1day
-- dag_args: {"start_date": datetime(2026, 12, 15, 0), "catchup": False, "max_active_runs": 1}
-- skip_dependencies: True
-- fill_condition: ds = '{{start}}'::date
--
-- Daily point-in-time snapshots of product option fulfillment strategy.
-- This preserves future Fulfilled by Faire vs. Fulfilled by Brand strategy
-- changes for cart-item and catalog-grain analyses.
--
-- Output table: proj_fulfilled_by_faire.product_option_fulfillment_strategy_snapshots

select
    '{{start}}'::date as ds
  , fs.id
  , fs.product_option_token
  , fs.fulfillment_strategy
  , fs.version
  , fs.created_at
  , fs.updated_at
from analytics.catalogs.product_option_fulfillment_strategy fs
