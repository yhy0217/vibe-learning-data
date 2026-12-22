-- owner: max.vanostrillo@faire.com
-- owning_department: Strategy and Analytics R&D
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- schedule: 1day
-- dag_args: {"start_date": datetime(2026, 12, 18, 0), "catchup": False, "max_active_runs": 1}
--
-- Per-retailer Faire Source access table: one row per US, non-employee
-- retailer (including no-access / control / unresolved-state rows so holdout
-- and not-yet-eligible populations are explicit).
--
-- Successor methodology to retailer_faire_source_access_log: since the
-- 2026-06-15 non-Insider GA, access never lapses, so the durable fact is
-- first_access_at rather than access windows. For point-in-time access checks
-- on pre-GA dates, combine first_access_at with an Insider-membership overlap
-- against etl_insider.insider_memberships (Insider paths only; ramp-treatment
-- access needs no Insider check).
--
-- Eligibility mirrors backend FaireFulfillmentEligibilityChecker:
--   FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710
--   AND (Insider OR FAIRE_SOURCE_FOR_NON_INSIDERS_260324)
-- with the non-Insider setting concluded at 100% treatment on 2026-06-15.
--
-- Access phases:
--   Phase 1 (pre 2026-05-19):        Insider-gated.
--     XP1 states: XP1 treatment, or control/unbucketed after the 2025-11-10
--     100% rollout. XP2 states: XP2 (cart redesign) treatment only.
--   Phase 2 (2026-05-19..2026-06-15): Insider paths unchanged; non-Insiders
--     gain access via ramp treatment (FAIRE_SOURCE_FOR_NON_INSIDERS_260324)
--     if in an XP1 state or XP2 core treatment.
--   Phase 3 (post 2026-06-15):       Insider status ignored.
--     XP1 states: everyone; access starts greatest(cutover, signup).
--     XP2 states: core treatment only; starts greatest(cutover, bucketed_at).
--     XP2 control/unbucketed: no access (active 20% holdout).
--
-- Control cohort: XP2-state retailers bucketed into the cart-redesign core
-- CONTROL (the durable 20% holdout that never gets FS access) receive
-- first_control_at entries mirroring the treatment access paths, so clean
-- T vs C comparisons are possible:
--   Insiders enter at greatest(xp2_bucketed_at, insider_start) (pre-GA).
--   Non-Insiders enter at greatest(2026-05-19, xp2_bucketed_at) -- the date
--   non-Insiders joined the measurable population via the ramp XP.
--   Post-GA bucketed controls enter at bucketing.
-- measurement_cohort / cohort_entered_at combine access + control entries.
--
-- State resolution matches BackendAudienceProfileDataAccessor:
-- retailer address (if postal code present) > default shipping address.

with faire_source_launch_constants as (
    select
        '2024-10-15'::timestamp as xp1_launch_timestamp
      , '2025-11-10 16:05:45'::timestamp as xp1_100_rollout_timestamp
      , '2026-05-19'::timestamp as non_insider_ramp_start_timestamp
        -- Setting concluded to 100% treatment; last ramp assignment observed
        -- 2026-06-15 15:01:20 UTC.
      , '2026-06-15 15:01:21'::timestamp as non_insider_ga_timestamp
)

, faire_source_xp1_states as (
    -- XP1: 22 US states where the original Faire Source experiment concluded
    -- (100% treatment after 2025-11-10).
    select t.value::varchar as state_code
    from table(flatten(array_construct(
        'AZ', 'CO', 'CT', 'FL', 'ID', 'LA', 'MA', 'MI', 'MN', 'MT', 'NC', 'NJ', 'NV', 'OK', 'OR', 'SC', 'SD', 'TX', 'VA', 'VT', 'WA', 'WI'
    ))) t
)

, faire_source_xp2_states as (
    -- XP2: 27 additional US states in the Cart Redesign experiment (80% treatment, active holdout).
    select t.value::varchar as state_code
    from table(flatten(array_construct(
        'AL', 'AR', 'CA', 'DC', 'DE', 'GA', 'IA', 'IL', 'IN', 'KS', 'KY', 'MD', 'ME', 'MO', 'MS', 'ND', 'NE', 'NH', 'NM', 'NY', 'OH', 'PA', 'RI', 'TN', 'UT', 'WV', 'WY'
    ))) t
)

, retailer_states as (
    select
        r.id as retailer_id
      , r.token as retailer_token
      , r.created_at as retailer_signup_at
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

, us_retailers as (
    select
        rs.retailer_id
      , rs.retailer_token
      , rs.retailer_signup_at
      , rs.retailer_state
      , case
            when xp1.state_code is not null then 'xp1_states'
            when xp2.state_code is not null then 'xp2_states'
            when rs.retailer_state is null then 'state_unresolved'
            else 'ineligible_state'  -- AK, HI, and non-state values
        end as eligibility_group
    from retailer_states rs
    left join faire_source_xp1_states xp1
        on xp1.state_code = rs.retailer_state
    left join faire_source_xp2_states xp2
        on xp2.state_code = rs.retailer_state
    where rs.country = 'USA'
      and not rs.is_faire_employee
)

, core_assignments_raw as (
    -- Core Faire Source holdout assignments; the same backend setting serves
    -- the concluded XP1 rollout and the ongoing XP2 holdout.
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

, non_insider_ramp_assignments as (
    -- Ramp assignments (treatment AND control) kept for measurement context;
    -- only treatment generates access.
    select
        usr.retailer_id
      , sa.created_at as ramp_assigned_at
      , case
            when sa.bucket_name ilike '%treatment%' then 'treatment'
            when sa.bucket_name ilike '%control%' then 'control'
        end as non_insider_ramp_bucket
    from analytics.kinesis.setting_assignments sa
    join us_retailers usr
        on usr.retailer_token = sa.identifier
    cross join faire_source_launch_constants fsl
    where sa.setting_name = 'FAIRE_SOURCE_FOR_NON_INSIDERS_260324'
      and sa.is_pretest = false
      and sa.created_at >= fsl.non_insider_ramp_start_timestamp
      and sa.created_at < fsl.non_insider_ga_timestamp
    qualify row_number() over (partition by usr.retailer_id order by sa.created_at asc) = 1
)

, insider_memberships as (
    select
        im.retailer_id
      , im.insider_membership_start_at
      , im.insider_membership_end_at
    from analytics.etl_insider.insider_memberships im
    join us_retailers usr
        on usr.retailer_id = im.retailer_id
)

-- ---------------------------------------------------------------------------
-- Access-start candidates. Each CTE emits (retailer_id, access_start_at,
-- access_type, access_phase); first_access takes the earliest.
-- Insider paths are capped at the phase-3 cutover: any later start is
-- dominated by (and better labeled as) the phase-3 default paths.
-- ---------------------------------------------------------------------------

, insider_xp1_treatment_access as (
    select
        usr.retailer_id
      , greatest(xp1.xp1_bucketed_at, im.insider_membership_start_at) as access_start_at
      , 'fs_us_bucketed_treatment' as access_type
      , 'phase1_insider' as access_phase
    from us_retailers usr
    join insider_memberships im
        on im.retailer_id = usr.retailer_id
    join xp1_assignments xp1
        on xp1.retailer_id = usr.retailer_id
    cross join faire_source_launch_constants fsl
    where usr.eligibility_group = 'xp1_states'
      and xp1.xp1_bucket = 'Faire Source US States-treatment'
      and greatest(xp1.xp1_bucketed_at, im.insider_membership_start_at)
          < coalesce(im.insider_membership_end_at, '2999-12-31'::timestamp)
      and greatest(xp1.xp1_bucketed_at, im.insider_membership_start_at)
          < fsl.non_insider_ga_timestamp
)

, insider_xp1_rollout_access as (
    -- XP1 control/unbucketed Insiders gained access at the 2025-11-10 100% rollout.
    select
        usr.retailer_id
      , greatest(fsl.xp1_100_rollout_timestamp, im.insider_membership_start_at) as access_start_at
      , case
            when xp1.xp1_bucket = 'Faire Source US States-control' then 'fs_us_control_rollout'
            else 'fs_us_100_rollout'
        end as access_type
      , 'phase1_insider' as access_phase
    from us_retailers usr
    join insider_memberships im
        on im.retailer_id = usr.retailer_id
    left join xp1_assignments xp1
        on xp1.retailer_id = usr.retailer_id
    cross join faire_source_launch_constants fsl
    where usr.eligibility_group = 'xp1_states'
      and (xp1.xp1_bucket = 'Faire Source US States-control' or xp1.xp1_bucket is null)
      and coalesce(im.insider_membership_end_at, '2999-12-31'::timestamp) >= fsl.xp1_100_rollout_timestamp
      and greatest(fsl.xp1_100_rollout_timestamp, im.insider_membership_start_at)
          < fsl.non_insider_ga_timestamp
)

, insider_xp2_treatment_access as (
    select
        usr.retailer_id
      , greatest(xp2.xp2_bucketed_at, im.insider_membership_start_at) as access_start_at
      , 'fs_cart_redesign_bucketed_treatment' as access_type
      , case
            when greatest(xp2.xp2_bucketed_at, im.insider_membership_start_at)
                 < fsl.non_insider_ramp_start_timestamp
                then 'phase1_insider'
            else 'phase2_insider'
        end as access_phase
    from us_retailers usr
    join insider_memberships im
        on im.retailer_id = usr.retailer_id
    join xp2_assignments xp2
        on xp2.retailer_id = usr.retailer_id
    cross join faire_source_launch_constants fsl
    where usr.eligibility_group = 'xp2_states'
      and xp2.xp2_bucket = 'Faire Source Cart Redesign Rollout-treatment'
      and greatest(xp2.xp2_bucketed_at, im.insider_membership_start_at)
          < coalesce(im.insider_membership_end_at, '2999-12-31'::timestamp)
      and greatest(xp2.xp2_bucketed_at, im.insider_membership_start_at)
          < fsl.non_insider_ga_timestamp
)

, non_insider_ramp_access as (
    -- Phase 2: non-Insiders in ramp treatment, gated by the core setting
    -- (XP1 state, or XP2 core treatment).
    select
        ra.retailer_id
      , ra.ramp_assigned_at as access_start_at
      , 'non_insider_ramp_treatment' as access_type
      , 'phase2_non_insider_ramp' as access_phase
    from non_insider_ramp_assignments ra
    join us_retailers usr
        on usr.retailer_id = ra.retailer_id
    left join xp2_assignments xp2
        on xp2.retailer_id = ra.retailer_id
    where ra.non_insider_ramp_bucket = 'treatment'
      and not exists (
          select 1
          from insider_memberships im
          where im.retailer_id = ra.retailer_id
            and ra.ramp_assigned_at >= im.insider_membership_start_at
            and ra.ramp_assigned_at < coalesce(im.insider_membership_end_at, '2999-12-31'::timestamp)
      )
      and (
          usr.eligibility_group = 'xp1_states'
          or xp2.xp2_bucket = 'Faire Source Cart Redesign Rollout-treatment'
      )
)

, phase3_xp1_default_access as (
    -- Phase 3: every XP1-state retailer has access regardless of Insider status.
    select
        usr.retailer_id
      , greatest(fsl.non_insider_ga_timestamp, usr.retailer_signup_at) as access_start_at
      , 'fs_us_post_non_insider_default' as access_type
      , 'phase3_default' as access_phase
    from us_retailers usr
    cross join faire_source_launch_constants fsl
    where usr.eligibility_group = 'xp1_states'
)

, phase3_xp2_treatment_access as (
    -- Phase 3: XP2 core treatment regardless of Insider status.
    select
        usr.retailer_id
      , greatest(fsl.non_insider_ga_timestamp, xp2.xp2_bucketed_at) as access_start_at
      , 'fs_cart_redesign_post_non_insider' as access_type
      , 'phase3_default' as access_phase
    from us_retailers usr
    join xp2_assignments xp2
        on xp2.retailer_id = usr.retailer_id
    cross join faire_source_launch_constants fsl
    where usr.eligibility_group = 'xp2_states'
      and xp2.xp2_bucket = 'Faire Source Cart Redesign Rollout-treatment'
)

, all_access_candidates as (
    select retailer_id, access_start_at, access_type, access_phase from insider_xp1_treatment_access
    union all
    select retailer_id, access_start_at, access_type, access_phase from insider_xp1_rollout_access
    union all
    select retailer_id, access_start_at, access_type, access_phase from insider_xp2_treatment_access
    union all
    select retailer_id, access_start_at, access_type, access_phase from non_insider_ramp_access
    union all
    select retailer_id, access_start_at, access_type, access_phase from phase3_xp1_default_access
    union all
    select retailer_id, access_start_at, access_type, access_phase from phase3_xp2_treatment_access
)

, first_access as (
    select
        retailer_id
      , access_start_at as first_access_at
      , access_type as first_access_type
      , access_phase as first_access_phase
    from all_access_candidates
    where access_start_at <= current_timestamp
    qualify row_number() over (partition by retailer_id order by access_start_at asc, access_type asc) = 1
)

-- ---------------------------------------------------------------------------
-- Control-entry candidates: XP2 core-control retailers (durable 20% holdout,
-- never get FS access). Entries mirror the treatment access paths so T vs C
-- populations are comparable at any point in time.
-- ---------------------------------------------------------------------------

, xp2_control_insider_entry as (
    -- Mirror of insider_xp2_treatment_access: an Insider control retailer
    -- would have gained access at greatest(bucketing, membership start).
    select
        usr.retailer_id
      , greatest(xp2.xp2_bucketed_at, im.insider_membership_start_at) as control_entered_at
      , 'xp2_control_insider' as control_entry_type
    from us_retailers usr
    join insider_memberships im
        on im.retailer_id = usr.retailer_id
    join xp2_assignments xp2
        on xp2.retailer_id = usr.retailer_id
    cross join faire_source_launch_constants fsl
    where usr.eligibility_group = 'xp2_states'
      and xp2.xp2_bucket = 'Faire Source Cart Redesign Rollout-control'
      and greatest(xp2.xp2_bucketed_at, im.insider_membership_start_at)
          < coalesce(im.insider_membership_end_at, '2999-12-31'::timestamp)
      and greatest(xp2.xp2_bucketed_at, im.insider_membership_start_at)
          < fsl.non_insider_ga_timestamp
)

, xp2_control_default_entry as (
    -- Mirror of the non-Insider paths: non-Insiders enter the measurable
    -- population on 2026-05-19 (ramp launch) or at bucketing if later.
    -- Controls bucketed after the GA cutover enter at bucketing.
    select
        usr.retailer_id
      , greatest(fsl.non_insider_ramp_start_timestamp, xp2.xp2_bucketed_at) as control_entered_at
      , case
            when greatest(fsl.non_insider_ramp_start_timestamp, xp2.xp2_bucketed_at)
                 >= fsl.non_insider_ga_timestamp
                then 'xp2_control_post_non_insider'
            else 'xp2_control_non_insider_ramp_era'
        end as control_entry_type
    from us_retailers usr
    join xp2_assignments xp2
        on xp2.retailer_id = usr.retailer_id
    cross join faire_source_launch_constants fsl
    where usr.eligibility_group = 'xp2_states'
      and xp2.xp2_bucket = 'Faire Source Cart Redesign Rollout-control'
)

, all_control_candidates as (
    select retailer_id, control_entered_at, control_entry_type from xp2_control_insider_entry
    union all
    select retailer_id, control_entered_at, control_entry_type from xp2_control_default_entry
)

, first_control as (
    select
        ac.retailer_id
      , ac.control_entered_at as first_control_at
      , ac.control_entry_type as first_control_type
      , case
            when ac.control_entered_at < fsl.non_insider_ramp_start_timestamp then 'phase1_insider'
            when ac.control_entered_at < fsl.non_insider_ga_timestamp then 'phase2_non_insider_ramp'
            else 'phase3_default'
        end as first_control_phase
    from all_control_candidates ac
    cross join faire_source_launch_constants fsl
    where ac.control_entered_at <= current_timestamp
    qualify row_number() over (partition by ac.retailer_id order by ac.control_entered_at asc, ac.control_entry_type asc) = 1
)

select
    usr.retailer_id
  , usr.retailer_token
  , usr.retailer_state
  , usr.eligibility_group
  , usr.retailer_signup_at
  , xp1.xp1_bucket
  , xp1.xp1_bucketed_at
  , xp2.xp2_bucket
  , xp2.xp2_bucketed_at
  , case
        when usr.eligibility_group = 'xp1_states' then xp1.xp1_experiment_bucket
        when usr.eligibility_group = 'xp2_states' then xp2.xp2_experiment_bucket
    end as core_experiment_bucket
  , ramp.non_insider_ramp_bucket
  , ramp.ramp_assigned_at
    -- Current access: XP1 states are fully launched (Insider no longer
    -- required); XP2 states require core treatment (active 20% holdout).
  , case
        when usr.eligibility_group = 'xp1_states' then true
        when usr.eligibility_group = 'xp2_states'
         and xp2.xp2_experiment_bucket = 'treatment' then true
        else false
    end as has_access
  , fa.first_access_at
  , fa.first_access_type
  , fa.first_access_phase
  , case
        when fa.retailer_id is null then null
        when exists (
            select 1
            from insider_memberships im
            where im.retailer_id = fa.retailer_id
              and fa.first_access_at >= im.insider_membership_start_at
              and fa.first_access_at < coalesce(im.insider_membership_end_at, '2999-12-31'::timestamp)
        ) then true
        else false
    end as insider_at_first_access
  , fc.first_control_at
  , fc.first_control_type
  , fc.first_control_phase
    -- T vs C convenience columns. Access takes precedence (XP2 controls
    -- have no access path by construction, so no real overlap).
  , case
        when fa.retailer_id is not null then 'access'
        when fc.retailer_id is not null then 'control'
    end as measurement_cohort
  , coalesce(fa.first_access_at, fc.first_control_at) as cohort_entered_at
from us_retailers usr
left join xp1_assignments xp1
    on xp1.retailer_id = usr.retailer_id
left join xp2_assignments xp2
    on xp2.retailer_id = usr.retailer_id
left join non_insider_ramp_assignments ramp
    on ramp.retailer_id = usr.retailer_id
left join first_access fa
    on fa.retailer_id = usr.retailer_id
left join first_control fc
    on fc.retailer_id = usr.retailer_id
