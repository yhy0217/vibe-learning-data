-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment
--
-- One row per ShipBob fulfillment center *location*, not per building.
--
-- ShipBob issues the same physical building more than one location id depending on
-- context -- one for receiving, another for outbound, another for cross-docking -- and
-- an invoice line names whichever id billed it. Keying on the building would leave
-- every non-receiving id unresolvable, so the grain is the location and
-- `fulfillment_center_token` is the rollup: locations sharing a token are one building.
--
-- `name` is the label ShipBob itself uses, because that is all a billing transaction
-- carries -- it has no fc_id -- so consumers resolve a center by matching on it.
--
-- Geography lives on production.addresses rather than on the fulfillment center, so it
-- is joined in on address_token. That join is deliberately a left join: a fulfillment
-- center whose address is missing should surface as null rather than vanish from the
-- dimension the way an inner join would drop it.
with backend as (
    -- Every center the backend models. New ones appear here without touching this file.
    select
          fc.external_fulfillment_center_id as location_id
        , fc.token                          as fulfillment_center_token
        , iff(
              fc.fulfillment_vendor = 'SHIPBOB'
            , fc.external_fulfillment_center_id
            , null
          )                                 as shipbob_fc_id
        , fc.display_name                   as name
        , a.city
        , a.state
        , a.state_or_province
        , a.postal_code
        , a.country
        , a.time_zone
    from shipping.fulfillment_centers fc
        left join production.addresses a
            on a.token = fc.address_token
)

, billing_only as (
    -- Locations ShipBob bills Faire for that the backend does not model. Hand-maintained
    -- because there is no feed to derive them from: they appear in billing and, for two
    -- of them, nowhere else at all.
    --
    --   178  Elwood (IL)        -- outbound id for the same building as 289, Elwood 2 (IL)
    --   169  North Aurora (IL)  -- outbound id for the same building as 107, Midwest Hub 1
    --   248  St. Charles (IL)   -- its own building; Faire has never received a WRO there
    --   67   Cicero (IL)        -- a cross-dock. ShipBob's locations API calls it
    --                              'Cicero - IBXD'; the billing label is what is used
    --                              here, since that is what has to match.
    --
    -- 178 and 169 carry the token of the building they belong to, so a rollup on
    -- fulfillment_center_token reunites them with 289 and 107. 248 and 67 have no Faire
    -- building record, so their token is null until the backend gains one -- at which
    -- point they should move into `backend` above and drop out of this block.
    --
    -- Addresses are null: these are not in production.addresses, and a guessed address
    -- in a dimension is worse than an absent one.
    select
          column1 as location_id
        , column2 as fulfillment_center_token
        , column1 as shipbob_fc_id
        , column3 as name
        , null    as city
        , null    as state
        , null    as state_or_province
        , null    as postal_code
        , null    as country
        , null    as time_zone
    from values
          ('178', 'ffc_up7cms7tbb', 'Elwood (IL)')
        , ('169', 'ffc_tbd3avwzb7', 'North Aurora (IL)')
        , ('248', null,             'St. Charles (IL)')
        , ('67',  null,             'Cicero (IL)')
)

, wro_locations as (
    select distinct fc_id
    from raw_shipbob.shipbob_warehouse_receiving_orders
    where fc_id is not null
)

select
      md5(c.location_id)                 as fulfillment_center_key
    , c.fulfillment_center_token
    , c.shipbob_fc_id
    , c.name
    -- Derived rather than hardcoded so a location changing role is picked up on the next
    -- run. Receiving and outbound do not overlap much: 107 and 319 only ever receive,
    -- 178 and 248 only ever ship.
    , w.fc_id is not null                as receives_wros
    , c.city
    , c.state
    , c.state_or_province
    , c.postal_code
    , c.country
    , c.time_zone
    , current_timestamp()::timestamp_ntz as _inserted_at
from (
    select * from backend
    union all
    select * from billing_only
) c
    left join wro_locations w
        on w.fc_id = c.shipbob_fc_id

union all

-- Null record; see docs/explanation/key-id-token-conventions.md.
select
      '-1'                               as fulfillment_center_key
    , null                               as fulfillment_center_token
    , null                               as shipbob_fc_id
    , null                               as name
    , null                               as receives_wros
    , null                               as city
    , null                               as state
    , null                               as state_or_province
    , null                               as postal_code
    , null                               as country
    , null                               as time_zone
    , current_timestamp()::timestamp_ntz as _inserted_at
