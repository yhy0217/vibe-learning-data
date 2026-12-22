-- owner: alexandra.cerf@faire.com
-- owning_pod_path: Strategy and Analytics R&D > Value > Fulfillment

-- Status periods are half-open intervals and cannot overlap for a brand.
with ordered_periods as (
    select
        brand_id
      , status_start_at
      , max(coalesce(status_end_at, '9999-12-31'::timestamp)) over (
            partition by brand_id
            order by status_start_at
            rows between unbounded preceding and 1 preceding
        ) as prior_status_end_at
    from {{ params.table }}
)

select
    count_if(
        prior_status_end_at is not null
        and status_start_at < prior_status_end_at
    ) = 0 as check_passes
from ordered_periods
