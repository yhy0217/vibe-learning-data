    /*
        Shared fill-SQL pattern: ../FILL_SQL.md

        Join key: `id` (TOKEN is compared but not the join key).
    */
    SELECT
        '__TABLE_NAME__' AS table_name,
        src.id::varchar AS identifier,
        __SOURCE_ROW_EXPR__ AS source_row,
        __TARGET_ROW_EXPR__ AS service_row,
        CASE
            WHEN tgt.id IS NULL THEN 'target'
            WHEN src.id IS NULL THEN 'source'
            -- Equal-VERSION write race: CRDB reached terminal DELIVERED (with
            -- DELIVERED_AT) while MySQL kept an earlier state, so MySQL is stale.
            WHEN src.VERSION = tgt.VERSION
                AND tgt.STATE = 'DELIVERED' AND tgt.DELIVERED_AT IS NOT NULL
                AND src.STATE IS DISTINCT FROM 'DELIVERED' AND src.DELIVERED_AT IS NULL
                THEN 'source'
            WHEN src.VERSION IS NOT NULL AND tgt.VERSION IS NOT NULL
                AND tgt.VERSION < src.VERSION THEN 'target'
            WHEN src.VERSION IS NOT NULL AND tgt.VERSION IS NOT NULL
                AND src.VERSION < tgt.VERSION THEN 'source'
        END AS stale_db,
        '__DS_EXPR__'::timestamp_ntz AS ds
    FROM
        production.shipments src
    LEFT JOIN
        shipping.shipments tgt
    ON tgt.id = src.id
    WHERE
        source_row IS DISTINCT FROM service_row
        AND (
            (__INCLUDE_NULL_TIME__ AND src.updated_at IS NULL)
            OR (
                src.updated_at < '{{ params.end_override | sql_ts or data_interval_end }}'::timestamp - interval '__DELAY_HOURS__ hours'
                AND src.updated_at >= '__WINDOW_START_EXPR__'::timestamp - interval '__DELAY_HOURS__ hours' - interval '__OVERLAP_HOURS__ hours'
            )
        )
        AND (
            tgt.id IS NULL
            OR tgt.updated_at IS NULL
            OR tgt.updated_at < '{{ params.end_override | sql_ts or data_interval_end }}'::timestamp - interval '__DELAY_HOURS__ hours'
        )

    UNION

    /*
        Part 2 — reverse join. See ../FILL_SQL.md
    */
    SELECT
        '__TABLE_NAME__' AS table_name,
        tgt.id::varchar AS identifier,
        __SOURCE_ROW_EXPR__ AS source_row,
        __TARGET_ROW_EXPR__ AS service_row,
        CASE
            WHEN tgt.id IS NULL THEN 'target'
            WHEN src.id IS NULL THEN 'source'
            -- Equal-VERSION write race: CRDB reached terminal DELIVERED (with
            -- DELIVERED_AT) while MySQL kept an earlier state, so MySQL is stale.
            WHEN src.VERSION = tgt.VERSION
                AND tgt.STATE = 'DELIVERED' AND tgt.DELIVERED_AT IS NOT NULL
                AND src.STATE IS DISTINCT FROM 'DELIVERED' AND src.DELIVERED_AT IS NULL
                THEN 'source'
            WHEN src.VERSION IS NOT NULL AND tgt.VERSION IS NOT NULL
                AND tgt.VERSION < src.VERSION THEN 'target'
            WHEN src.VERSION IS NOT NULL AND tgt.VERSION IS NOT NULL
                AND src.VERSION < tgt.VERSION THEN 'source'
        END AS stale_db,
        '__DS_EXPR__'::timestamp_ntz AS ds
    FROM
        shipping.shipments tgt
    LEFT JOIN
        production.shipments src
    ON src.id = tgt.id
    WHERE
        source_row IS DISTINCT FROM service_row
        AND (
            (__INCLUDE_NULL_TIME__ AND tgt.updated_at IS NULL)
            OR (
                tgt.updated_at < '{{ params.end_override | sql_ts or data_interval_end }}'::timestamp - interval '__DELAY_HOURS__ hours'
                AND tgt.updated_at >= '__WINDOW_START_EXPR__'::timestamp - interval '__DELAY_HOURS__ hours' - interval '__OVERLAP_HOURS__ hours'
            )
        )
        AND (
            src.id IS NULL
            OR src.updated_at IS NULL
            OR src.updated_at < '{{ params.end_override | sql_ts or data_interval_end }}'::timestamp - interval '__DELAY_HOURS__ hours'
        )
;
