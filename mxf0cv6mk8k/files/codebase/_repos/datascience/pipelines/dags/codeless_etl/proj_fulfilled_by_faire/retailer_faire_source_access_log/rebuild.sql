-- owner: alexandra.cerf@faire.com
-- owning_department: Strategy and Analytics R&D
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- schedule: 1day
-- dag_args: {"start_date": datetime(2026, 12, 7, 0), "catchup": False, "max_active_runs": 1}
-- dependency: xdep:canonical.canonical_retailers.summary {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
-- dependency: ext:global_insider_reporting_stats_canon.insider_memberships {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
--
-- Faire Source retailer access periods for US retailers in XP1/XP2 states.
-- Builds access windows from Insider membership periods, core Faire Source
-- holdout bucketing, the non-Insider rollout ramp, and the post-ramp
-- non-Insider default access path.

with faire_source_launch_constants as (
    -- Key timestamps for Faire Source rollout phases
    select
        '2024-10-15'::timestamp as xp1_launch_timestamp
      , '2025-11-10 16:05:45'::timestamp as xp1_100_rollout_timestamp
      , '2026-05-19'::timestamp as non_insider_launch_timestamp
        -- Access log is day-grain; the non-Insider ramp completed on this day.
      , '2026-06-15'::timestamp as non_insider_default_access_timestamp
)

, faire_source_xp1_states as (
    -- XP1: 22 US states where Faire Source experiment concluded (100% rollout after Nov 10)
    select t.value::varchar as state_code
    from table(flatten(array_construct(
        'AZ', 'CO', 'CT', 'FL', 'ID', 'LA', 'MA', 'MI', 'MN', 'MT', 'NC', 'NJ', 'NV', 'OK', 'OR', 'SC', 'SD', 'TX', 'VA', 'VT', 'WA', 'WI'
    ))) t
)

, faire_source_xp2_states as (
    -- XP2: 27 additional US states where Cart Redesign experiment is active (80% rollout)
    select t.value::varchar as state_code
    from table(flatten(array_construct(
        'AL', 'AR', 'CA', 'DC', 'DE', 'GA', 'IA', 'IL', 'IN', 'KS', 'KY', 'MD', 'ME', 'MO', 'MS', 'ND', 'NE', 'NH', 'NM', 'NY', 'OH', 'PA', 'RI', 'TN', 'UT', 'WV', 'WY'
    ))) t
)

, retailer_states as (
    -- Determine retailer state using address fallback logic.
    -- Priority: retailer address (if postal code exists) > default shipping address.
    select
        r.id as retailer_id
      , r.token as retailer_token
      , r.created_at as retailer_created_at
      , cr.country
      , coalesce(cr.is_faire_employee, false) as is_faire_employee
      , coalesce(
            case when ra.postal_code is not null then upper(ra.state) end
          , upper(dsa.state)
        ) as retailer_state
    from analytics.production.retailers r
    left join analytics.canonical.retailers cr
        on cr.id = r.id
    left join analytics.production.addresses ra
        on r.address_id = ra.id
    left join analytics.production.users u
        on r.owner_id = u.id
    left join analytics.production.addresses dsa
        on u.default_shipping_address_id = dsa.id
)

, retailer_state_groups as (
    -- Current retailer state group from address-derived state. This can be
    -- null for retailers whose current address/default shipping address no
    -- longer exposes state, even if Settings had state when they were bucketed.
    select
        rs.retailer_id
      , rs.retailer_token
      , rs.retailer_created_at
      , rs.country
      , rs.is_faire_employee
      , rs.retailer_state
      , case
            when xp1.state_code is not null then 'faire_source_us_states'
            when xp2.state_code is not null then 'faire_source_cart_redesign_states'
        end as current_state_group
    from retailer_states rs
    left join faire_source_xp1_states xp1
        on xp1.state_code = rs.retailer_state
    left join faire_source_xp2_states xp2
        on xp2.state_code = rs.retailer_state
)

, core_assignments_raw as (
    -- Core Faire Source holdout assignments. The same backend setting serves
    -- the completed XP1 rollout and the ongoing XP2 holdout.
    select
        r.id as retailer_id
      , sa.bucket_name
      , sa.created_at as bucketed_at
      , case
            when sa.bucket_name in (
                'Faire Source US States-treatment',
                'Faire Source US States-control'
            ) then 'xp1'
            when sa.bucket_name in (
                'Faire Source Cart Redesign Rollout-treatment',
                'Faire Source Cart Redesign Rollout-control'
            ) then 'xp2'
        end as core_xp
    from analytics.kinesis.setting_assignments sa
    join analytics.production.retailers r
        on r.token = sa.identifier
    where sa.setting_name = 'FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710'
      and sa.is_pretest = false
      and sa.bucket_name in (
          'Faire Source US States-treatment',
          'Faire Source US States-control',
          'Faire Source Cart Redesign Rollout-treatment',
          'Faire Source Cart Redesign Rollout-control'
      )
)

, core_assignments as (
    select
        retailer_id
      , core_xp
      , bucket_name
      , bucketed_at
      , case
            when bucket_name ilike '%treatment%' then 'treatment'
            when bucket_name ilike '%control%' then 'control'
        end as core_experiment_bucket
    from core_assignments_raw
    qualify row_number() over (partition by retailer_id, core_xp order by bucketed_at asc) = 1
)

, first_core_assignment as (
    -- Settings can keep returning a previously assigned bucket before checking
    -- current audience criteria. When current address-derived state and
    -- assignment disagree, the assignment is better evidence of product access.
    select
        retailer_id
      , case
            when core_xp = 'xp1' then 'faire_source_us_states'
            when core_xp = 'xp2' then 'faire_source_cart_redesign_states'
        end as assigned_state_group
    from core_assignments_raw
    qualify row_number() over (partition by retailer_id order by bucketed_at asc) = 1
)

, xp1_assignments as (
    select
        retailer_id
      , bucket_name as xp1_bucket
      , bucketed_at as xp1_bucketed_at
      , core_experiment_bucket as xp1_experiment_bucket
    from core_assignments
    where core_xp = 'xp1'
)

, xp2_assignments as (
    select
        retailer_id
      , bucket_name as xp2_bucket
      , bucketed_at as xp2_bucketed_at
      , core_experiment_bucket as xp2_experiment_bucket
    from core_assignments
    where core_xp = 'xp2'
)

, faire_source_retailers as (
    -- Retailers who can plausibly have Faire Source access. Prefer the first
    -- core assignment's state group when available because Settings can reuse a
    -- previous bucket before checking current state. Use current address-derived
    -- state only when there is no core assignment evidence.
    select
        rsg.retailer_id
      , rsg.retailer_token
      , rsg.retailer_created_at
      , rsg.country
      , rsg.is_faire_employee
      , rsg.retailer_state
      , coalesce(
            fca.assigned_state_group
          , rsg.current_state_group
        ) as state_group
    from retailer_state_groups rsg
    left join first_core_assignment fca
        on fca.retailer_id = rsg.retailer_id
    left join xp1_assignments xp1
        on xp1.retailer_id = rsg.retailer_id
    left join xp2_assignments xp2
        on xp2.retailer_id = rsg.retailer_id
    where rsg.current_state_group is not null
       or xp1.retailer_id is not null
       or xp2.retailer_id is not null
)

, insider_memberships_us as (
    -- All Insider membership periods for US retailers.
    -- Include all membership states; access lasts through insider_membership_end_at.
    select
        im.retailer_id
      , im.insider_membership_start_at
      , im.insider_membership_end_at
      , im.state as insider_state
      , row_number() over (partition by im.retailer_id order by im.insider_membership_start_at) as membership_period_number
    from analytics.etl_insider.insider_memberships im
    join faire_source_retailers fsr
        on fsr.retailer_id = im.retailer_id
)

, insider_access_windows as (
    -- For each Insider membership period, determine whether that period
    -- qualifies for Faire Source access and calculate the access window.
    select
        usr.retailer_id
      , usr.retailer_token
      , usr.retailer_state
      , usr.state_group
      , im.insider_membership_start_at
      , im.insider_membership_end_at
      , im.membership_period_number
      , xp1.xp1_bucket
      , xp1.xp1_bucketed_at
      , xp1.xp1_experiment_bucket
      , xp2.xp2_bucket
      , xp2.xp2_bucketed_at
      , xp2.xp2_experiment_bucket
      , fsl.xp1_launch_timestamp
      , fsl.xp1_100_rollout_timestamp
      , case
            -- XP1 states: bucketed treatment.
            when usr.state_group = 'faire_source_us_states'
             and xp1.xp1_bucket = 'Faire Source US States-treatment'
             then 1

            -- XP1 states: control or non-bucketed, after Nov 10 rollout.
            when usr.state_group = 'faire_source_us_states'
             and (xp1.xp1_bucket = 'Faire Source US States-control' or xp1.xp1_bucket is null)
             and coalesce(im.insider_membership_end_at, '2999-12-31'::timestamp) >= fsl.xp1_100_rollout_timestamp
             then 1

            -- XP2 states: bucketed treatment only.
            when usr.state_group = 'faire_source_cart_redesign_states'
             and xp2.xp2_bucket = 'Faire Source Cart Redesign Rollout-treatment'
             then 1

            else 0
        end as has_faire_source_access
      , case
            -- XP1 treatment: access starts when bucketed (and has Insider).
            when usr.state_group = 'faire_source_us_states'
             and xp1.xp1_bucket = 'Faire Source US States-treatment'
             then greatest(xp1.xp1_bucketed_at, im.insider_membership_start_at)

            -- XP1 control/non-bucketed: access starts at Nov 10 rollout (if Insider active then).
            when usr.state_group = 'faire_source_us_states'
             and (xp1.xp1_bucket = 'Faire Source US States-control' or xp1.xp1_bucket is null)
             then greatest(fsl.xp1_100_rollout_timestamp, im.insider_membership_start_at)

            -- XP2 treatment: access starts when bucketed (and has Insider).
            when usr.state_group = 'faire_source_cart_redesign_states'
             and xp2.xp2_bucket = 'Faire Source Cart Redesign Rollout-treatment'
             then greatest(xp2.xp2_bucketed_at, im.insider_membership_start_at)
        end as access_start_at
      , im.insider_membership_end_at as access_end_at
      , case
            when usr.state_group = 'faire_source_us_states' and xp1.xp1_bucket = 'Faire Source US States-treatment'
                then 'fs_us_bucketed_treatment'
            when usr.state_group = 'faire_source_us_states' and xp1.xp1_bucket = 'Faire Source US States-control'
                then 'fs_us_control_rollout'
            when usr.state_group = 'faire_source_us_states' and xp1.xp1_bucket is null
                then 'fs_us_100_rollout'
            when usr.state_group = 'faire_source_cart_redesign_states' and xp2.xp2_bucket = 'Faire Source Cart Redesign Rollout-treatment'
                then 'fs_cart_redesign_bucketed_treatment'
        end as access_type
      , coalesce(
            xp1.xp1_experiment_bucket
          , xp2.xp2_experiment_bucket
        ) as experiment_bucket
      , coalesce(
            xp1.xp1_experiment_bucket
          , xp2.xp2_experiment_bucket
        ) as core_experiment_bucket
      , null::varchar as non_insider_ramp_bucket
      , 'insider_at_access_start' as access_membership_context
    from faire_source_retailers usr
    join insider_memberships_us im
        on im.retailer_id = usr.retailer_id
    left join xp1_assignments xp1
        on xp1.retailer_id = usr.retailer_id
    left join xp2_assignments xp2
        on xp2.retailer_id = usr.retailer_id
    cross join faire_source_launch_constants fsl
)

, non_insider_ramp_assignments as (
    -- The ramp setting is an operational rollout overlay across US
    -- non-Insiders. Durable measurement should still respect the core
    -- Faire Source access rules: XP1 states are fully launched, while XP2
    -- states require core holdout treatment.
    select
        fsr.retailer_id
      , fsr.retailer_token
      , fsr.retailer_state
      , fsr.state_group
      , sa.created_at as ramp_assigned_at
      , 'treatment' as non_insider_ramp_bucket
    from analytics.kinesis.setting_assignments sa
    join faire_source_retailers fsr
        on fsr.retailer_token = sa.identifier
    cross join faire_source_launch_constants fsl
    where sa.setting_name = 'FAIRE_SOURCE_FOR_NON_INSIDERS_260324'
      and sa.is_pretest = false
      and sa.bucket_name ilike '%treatment%'
      and sa.created_at >= fsl.non_insider_launch_timestamp
      and fsr.country = 'USA'
      and not fsr.is_faire_employee
    qualify row_number() over (partition by fsr.retailer_id order by sa.created_at asc) = 1
)

, non_insider_access_candidates as (
    -- After the non-Insider rollout stopped recording assignment rows, eligible
    -- non-Insiders can still get access through the default path. Access starts
    -- no earlier than retailer creation day, and still requires core Faire
    -- Source eligibility: XP1 states after launch, or XP2 treatment.
    select
        fsr.retailer_id
      , fsr.retailer_token
      , fsr.retailer_state
      , fsr.state_group
      , greatest(
            case
                when fsr.state_group = 'faire_source_us_states'
                 and xp1.xp1_bucket = 'Faire Source US States-treatment'
                 then xp1.xp1_bucketed_at
                when fsr.state_group = 'faire_source_us_states'
                 then fsl.xp1_100_rollout_timestamp
                when fsr.state_group = 'faire_source_cart_redesign_states'
                 and xp2.xp2_bucket = 'Faire Source Cart Redesign Rollout-treatment'
                 then xp2.xp2_bucketed_at
            end
          , case
                when ra.ramp_assigned_at < fsl.non_insider_default_access_timestamp
                 then ra.ramp_assigned_at
                else fsl.non_insider_default_access_timestamp
            end
          , date_trunc('day', fsr.retailer_created_at)
        ) as access_start_at
      , case
            when ra.ramp_assigned_at < fsl.non_insider_default_access_timestamp
             then 'non_insider_ramp_treatment'
            else 'non_insider_default_access'
        end as access_type
      , 'treatment' as experiment_bucket
      , case
            when fsr.state_group = 'faire_source_us_states' then 'treatment'
            else xp2.xp2_experiment_bucket
        end as core_experiment_bucket
      , case
            when ra.ramp_assigned_at < fsl.non_insider_default_access_timestamp
             then ra.non_insider_ramp_bucket
            else 'post_experiment_default'
        end as non_insider_ramp_bucket
      , 'non_insider_at_access_start' as access_membership_context
    from faire_source_retailers fsr
    left join non_insider_ramp_assignments ra
        on ra.retailer_id = fsr.retailer_id
    left join xp1_assignments xp1
        on xp1.retailer_id = fsr.retailer_id
    left join xp2_assignments xp2
        on xp2.retailer_id = fsr.retailer_id
    cross join faire_source_launch_constants fsl
    where fsr.country = 'USA'
      and not fsr.is_faire_employee
)

, non_insider_access_window_starts as (
    -- Non-Insider access should not overlap Insider access. Start with the
    -- initial non-Insider access timestamp, then restart after any later
    -- Insider membership ends.
    select
        niac.retailer_id
      , niac.retailer_token
      , niac.retailer_state
      , niac.state_group
      , niac.access_type
      , niac.experiment_bucket
      , niac.core_experiment_bucket
      , niac.non_insider_ramp_bucket
      , niac.access_membership_context
      , niac.access_start_at
    from non_insider_access_candidates niac
    where niac.access_start_at is not null
      and niac.core_experiment_bucket is not null

    union

    select
        niac.retailer_id
      , niac.retailer_token
      , niac.retailer_state
      , niac.state_group
      , niac.access_type
      , niac.experiment_bucket
      , niac.core_experiment_bucket
      , niac.non_insider_ramp_bucket
      , niac.access_membership_context
      , im.insider_membership_end_at as access_start_at
    from non_insider_access_candidates niac
    join analytics.etl_insider.insider_memberships im
        on im.retailer_id = niac.retailer_id
        and im.insider_membership_end_at is not null
        and im.insider_membership_end_at > niac.access_start_at
    where niac.access_start_at is not null
      and niac.core_experiment_bucket is not null
)

, non_insider_access as (
    select
        niaws.retailer_id
      , niaws.retailer_token
      , niaws.retailer_state
      , niaws.state_group
      , niaws.access_start_at
      , next_im.insider_membership_start_at as access_end_at
      , niaws.access_type
      , niaws.experiment_bucket
      , niaws.core_experiment_bucket
      , niaws.non_insider_ramp_bucket
      , niaws.access_membership_context
    from non_insider_access_window_starts niaws
    left join analytics.etl_insider.insider_memberships active_im
        on active_im.retailer_id = niaws.retailer_id
        and niaws.access_start_at >= active_im.insider_membership_start_at
        and niaws.access_start_at < coalesce(active_im.insider_membership_end_at, '2999-12-31'::timestamp)
    left join analytics.etl_insider.insider_memberships next_im
        on next_im.retailer_id = niaws.retailer_id
        and next_im.insider_membership_start_at > niaws.access_start_at
    where active_im.retailer_id is null
    qualify row_number() over (
        partition by niaws.retailer_id, niaws.access_start_at
        order by next_im.insider_membership_start_at asc nulls last
    ) = 1
)

, all_access_windows as (
    select
        retailer_id
      , retailer_token
      , retailer_state
      , state_group
      , access_start_at
      , access_end_at
      , access_type
      , experiment_bucket
      , core_experiment_bucket
      , non_insider_ramp_bucket
      , access_membership_context
    from insider_access_windows
    where has_faire_source_access = 1
      and access_start_at is not null
      and (access_end_at is null or access_start_at < access_end_at)

    union all

    select
        retailer_id
      , retailer_token
      , retailer_state
      , state_group
      , access_start_at
      , access_end_at
      , access_type
      , experiment_bucket
      , core_experiment_bucket
      , non_insider_ramp_bucket
      , access_membership_context
    from non_insider_access
    where access_end_at is null
       or access_start_at < access_end_at
)

, access_periods as (
    select
        retailer_id
      , retailer_token
      , retailer_state
      , state_group
      , access_start_at as faire_source_access_start_at
      , access_end_at as faire_source_access_end_at
      , access_type
      , experiment_bucket
      , core_experiment_bucket
      , non_insider_ramp_bucket
      , access_membership_context
      , row_number() over (partition by retailer_id order by access_start_at) as access_period_number
      , case
            when access_end_at is null then 1
            when current_timestamp >= access_start_at and current_timestamp < access_end_at then 1
            else 0
        end as has_current_access
      , case
            when access_end_at is null then null
            when access_membership_context = 'non_insider_at_access_start'
             and access_end_at < current_timestamp
                then 'became_insider'
            when access_end_at < current_timestamp then 'insider_expired'
            else null
        end as ended_reason
    from all_access_windows
)

select
    retailer_id
  , retailer_token
  , retailer_state
  , state_group
  , faire_source_access_start_at
  , faire_source_access_end_at
  , access_type
  , experiment_bucket
  , core_experiment_bucket
  , non_insider_ramp_bucket
  , access_membership_context
  , access_period_number
  , has_current_access
  , ended_reason
from access_periods
order by
    retailer_id
  , access_period_number
