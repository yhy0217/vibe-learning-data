-- owner: alexandra.cerf@faire.com
-- owning_department: Strategy and Analytics R&D
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- schedule: 1day
-- dag_args: {"start_date": datetime(2026, 12, 1, 0), "catchup": False, "max_active_runs": 1}
-- alert_slack_channels: #fbf-fs-data-alerts
-- dependency: xdep:canonical.canonical_brands.summary {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
-- dependency: xdep:canonical.canonical_brand_orders.summary {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
-- data_checks: checks/one_status_per_brand_start.check.sql, checks/non_overlapping_status_windows.check.sql
--
-- Brand-level Fulfilled by Faire / Faire Source status periods.
-- Uses backend status changes + historical ECL changes, plus first-FbF-order
-- / FS-launch backfill rows for brands whose FbF history predates both sources.

with launch_constants as (
    select
        '2025-10-15 14:10:11'::timestamp as faire_source_launch_at
)

, canonical_brands as (
    select
        cb.id as brand_id
      , cb.token as brand_token
      , cb.name as brand_name
    from analytics.canonical.brands cb
    where cb.token is not null
)

, first_fbf_orders as (
    select
        cbo.brand_id
      , min(fbfd.created_at) as first_fbf_order_created_at
    from analytics.canonical.brand_orders cbo
    join analytics.production.fulfilled_by_faire_details fbfd
        on fbfd.brand_order_id = cbo.id
    join canonical_brands cb
        on cb.brand_id = cbo.brand_id
    where cbo.created_at >= '2025-01-01'
    group by 1
)

, backend_status_changes_unscoped as (
    select
        cb.brand_id
      , bsc.changed_at as status_start_at
      , bsc.from_status::varchar as old_status
      , bsc.to_status::varchar as status
      , 'brand_fulfilled_by_faire_status_changes' as status_source
      , 3 as status_source_order
    from analytics.production.brand_fulfilled_by_faire_status_changes bsc
    join canonical_brands cb
        on cb.brand_token = bsc.brand_token
    where coalesce(bsc.from_status, '') <> coalesce(bsc.to_status, '')
      and bsc.to_status is not null
)

, ecl_status_changes_unscoped as (
    select
        ecl.entity_id as brand_id
      , ecl.changed_at as status_start_at
      , ecl.old_value::varchar as old_status
      , ecl.new_value::varchar as status
      , 'time_turner_ecl' as status_source
      , 2 as status_source_order
    from service_engineering.time_turner_ecl ecl
    join canonical_brands cb
        on cb.brand_id = ecl.entity_id
    where ecl.table_name = 'brands'
      and ecl.column_name = 'fulfilledByFaireStatus'
      and coalesce(ecl.old_value, '') <> coalesce(ecl.new_value, '')
      and ecl.new_value is not null
      and not (
          ecl.old_value is null
          and ecl.new_value = 'NOT_ENROLLED'
          and date(ecl.changed_at) = '2025-09-05'::date
      )
)

, current_brand_status_unscoped as (
    select
        pb.id as brand_id
      , pb.fulfilled_by_faire_status as current_status
      , pb.fulfilled_by_faire_status_updated_at as current_status_updated_at
    from analytics.production.brands pb
    join canonical_brands cb
        on cb.brand_id = pb.id
    where pb.fulfilled_by_faire_status is not null
      and (
          startswith(pb.fulfilled_by_faire_status, 'ENROLLED_WITH')
          or (
              pb.fulfilled_by_faire_status = 'NOT_ENROLLED'
              and pb.fulfilled_by_faire_status_updated_at is not null
          )
      )
)

, ever_fbf_brands as (
    -- Scope the log to brands that have ever participated in FbF / Faire Source.
    -- Keep NOT_ENROLLED periods for these brands so churn and re-enrollment
    -- windows are represented.
    --
    -- ECL changes do not independently scope brands into this log. time_turner_ecl
    -- can record ENROLLED_WITH transitions that never persisted to
    -- production.brands, so require corroboration via FBF orders, backend status
    -- changes, or a meaningful production.brands enrollment state instead. ECL
    -- rows for corroborated brands are still included in real_status_changes_raw.
    select distinct brand_id
    from first_fbf_orders

    union

    select distinct brand_id
    from backend_status_changes_unscoped
    where startswith(coalesce(old_status, ''), 'ENROLLED_WITH')
       or startswith(status, 'ENROLLED_WITH')

    union

    select distinct brand_id
    from current_brand_status_unscoped
    where startswith(current_status, 'ENROLLED_WITH')
       or (
           current_status = 'NOT_ENROLLED'
           and current_status_updated_at is not null
       )
)

, real_status_changes_raw as (
    select
        brand_id
      , status_start_at
      , old_status
      , status
      , status_source
      , status_source_order
    from backend_status_changes_unscoped
    where brand_id in (select brand_id from ever_fbf_brands)

    union all

    select
        brand_id
      , status_start_at
      , old_status
      , status
      , status_source
      , status_source_order
    from ecl_status_changes_unscoped
    where brand_id in (select brand_id from ever_fbf_brands)
)

, real_status_changes as (
    select
        brand_id
      , status_start_at
      , old_status
      , status
      , status_source
      , status_source_order
    from real_status_changes_raw
    qualify row_number() over (
        partition by brand_id, status_start_at
        order by status_source_order desc, status desc
    ) = 1
)

, first_real_status_change as (
    select
        brand_id
      , status_start_at as first_real_status_change_at
      , old_status as status_before_first_real_change
    from real_status_changes
    qualify row_number() over (
        partition by brand_id
        order by status_start_at, status_source_order, status
    ) = 1
)

, current_brand_status as (
    select
        brand_id
      , current_status
      , current_status_updated_at
    from current_brand_status_unscoped
    where brand_id in (select brand_id from ever_fbf_brands)
)

, inferred_initial_status as (
    select
        efb.brand_id
      , ffo.first_fbf_order_created_at
      , greatest(lc.faire_source_launch_at, ffo.first_fbf_order_created_at) as faire_source_started_at
      , frsc.first_real_status_change_at
      , coalesce(
            case
                when startswith(frsc.status_before_first_real_change, 'ENROLLED_WITH')
                    then frsc.status_before_first_real_change
            end
          , 'ENROLLED_WITH_BENEFITS_US'
        ) as inferred_faire_source_status
    from ever_fbf_brands efb
    join first_fbf_orders ffo
        on ffo.brand_id = efb.brand_id
    cross join launch_constants lc
    left join first_real_status_change frsc
        on frsc.brand_id = efb.brand_id
)

, fbf_go_live_backfill as (
    -- Brands that shipped through FbF before Faire Source launched were FbF-only
    -- until the FS launch date.
    select
        iis.brand_id
      , iis.first_fbf_order_created_at as status_start_at
      , 'ENROLLED_WITHOUT_BENEFITS_US' as status
      , 'first_fbf_order_backfill' as status_source
      , 1 as status_source_order
    from inferred_initial_status iis
    cross join launch_constants lc
    where iis.first_fbf_order_created_at < lc.faire_source_launch_at
      and (
          iis.first_real_status_change_at is null
          or iis.first_fbf_order_created_at < iis.first_real_status_change_at
      )
)

, faire_source_go_live_backfill as (
    -- Faire Source started at launch for brands already on FbF, otherwise at
    -- the brand's first FbF order. The status value comes from the first known
    -- real transition's from_state when available, otherwise the historical
    -- default. Do not infer a historical period from current status: a later
    -- brand transition must not rewrite the launch-period timeline.
    select
        iis.brand_id
      , iis.faire_source_started_at as status_start_at
      , iis.inferred_faire_source_status as status
      , 'faire_source_go_live_backfill' as status_source
      , 1 as status_source_order
    from inferred_initial_status iis
    where iis.first_real_status_change_at is null
       or iis.faire_source_started_at < iis.first_real_status_change_at
)

, status_changes_raw as (
    select
        brand_id
      , status_start_at
      , status
      , status_source
      , status_source_order
    from fbf_go_live_backfill

    union all

    select
        brand_id
      , status_start_at
      , status
      , status_source
      , status_source_order
    from faire_source_go_live_backfill

    union all

    select
        brand_id
      , status_start_at
      , status
      , status_source
      , status_source_order
    from real_status_changes
)

, status_changes as (
    select
        brand_id
      , status_start_at
      , status
      , status_source
      , status_source_order
    from status_changes_raw
    qualify row_number() over (
        partition by brand_id, status_start_at
        order by status_source_order desc, status desc
    ) = 1
)

, latest_known_status as (
    select
        brand_id
      , status_start_at
      , status
    from status_changes
    qualify row_number() over (
        partition by brand_id
        order by status_start_at desc, status_source_order desc, status desc
    ) = 1
)

, production_current_fallbacks as (
    -- The backend status-change table should carry transitions going forward.
    -- This fallback repairs the current open period if the latest known status
    -- from synthetic + real changes is missing or lagging in Snowflake.
    select
        cbs.brand_id
      , cbs.current_status_updated_at as status_start_at
      , cbs.current_status as status
      , 'production_current_fallback' as status_source
      , 5 as status_source_order
    from current_brand_status cbs
    left join latest_known_status lks
        on lks.brand_id = cbs.brand_id
    where cbs.current_status_updated_at is not null
      and (
          lks.brand_id is null
          or (
              lks.status <> cbs.current_status
              and cbs.current_status_updated_at >= lks.status_start_at
          )
      )
)

, status_changes_with_current_fallback as (
    select
        brand_id
      , status_start_at
      , status
      , status_source
      , status_source_order
    from status_changes

    union all

    select
        brand_id
      , status_start_at
      , status
      , status_source
      , status_source_order
    from production_current_fallbacks
)

, final_status_changes as (
    select
        brand_id
      , status_start_at
      , status
      , status_source
      , status_source_order
    from status_changes_with_current_fallback
    qualify row_number() over (
        partition by brand_id, status_start_at
        order by status_source_order desc, status desc
    ) = 1
)

, status_periods as (
    select
        brand_id
      , status
      , status_start_at
      , lead(status_start_at) over (
            partition by brand_id
            order by status_start_at
        ) as status_end_at
      , lead(status) over (
            partition by brand_id
            order by status_start_at
        ) as next_status
      , lead(status_source) over (
            partition by brand_id
            order by status_start_at
        ) as next_status_source
      , row_number() over (
            partition by brand_id
            order by status_start_at
        ) as status_period_number
      , count_if(startswith(status, 'ENROLLED_WITH')) over (
            partition by brand_id
            order by status_start_at
            rows between unbounded preceding and 1 preceding
        ) as prior_enrolled_periods
      , status_source
    from final_status_changes
)

, status_dimensions as (
    select
        brand_id
      , status
      , startswith(status, 'ENROLLED_WITH') as is_on_fbf
      , startswith(status, 'ENROLLED_WITH_BENEFITS_') as is_on_faire_source
      , status_start_at
      , status_end_at
      , status_period_number
      , status_end_at is null as has_current_status
      , case
            when status_end_at is null then null
            when next_status_source = 'faire_source_go_live_backfill'
                then 'faire_source_launched'
            when startswith(status, 'ENROLLED_WITH_BENEFITS_')
                and startswith(next_status, 'ENROLLED_WITHOUT_BENEFITS_')
                then 'fs_paused'
            when startswith(status, 'ENROLLED_WITHOUT_BENEFITS_')
                and startswith(next_status, 'ENROLLED_WITH_BENEFITS_')
                then 'fs_re_enabled'
            when startswith(status, 'ENROLLED_WITH')
                and next_status = 'NOT_ENROLLED'
                then 'churned'
            when status = 'NOT_ENROLLED'
                and startswith(next_status, 'ENROLLED_WITH')
                and coalesce(prior_enrolled_periods, 0) > 0
                then 're_enrolled'
            when status = 'NOT_ENROLLED'
                and startswith(next_status, 'ENROLLED_WITH')
                then 'enrolled'
            else 'status_changed'
        end as ended_reason
      , status_source
    from status_periods
)

select
    md5(concat(
        sd.brand_id::varchar
      , '|'
      , to_varchar(sd.status_start_at, 'YYYY-MM-DD HH24:MI:SS.FF9')
    )) as id
  , sd.brand_id
  , cb.brand_token
  , cb.brand_name
  , sd.status
  , sd.is_on_fbf
  , sd.is_on_faire_source
  , sd.status_start_at
  , sd.status_end_at
  , sd.status_period_number
  , sd.has_current_status
  , sd.ended_reason
  , null::varchar as changed_by
  , sd.status_source
from status_dimensions sd
join canonical_brands cb
    on cb.brand_id = sd.brand_id
