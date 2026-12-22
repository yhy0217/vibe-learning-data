    /*
        Generic fill SQL for every table that has no `fill_sql` override in
        tables_config.yaml. Shared pattern: ../FILL_SQL.md

        Per table, from tables_config.yaml: join key, window column, whether
        `VERSION` labels `stale_db`, whether CRDB-behind rows are ignored.
        Compared columns and excludes: tables_config.yaml (resolved at run time).
    */
    SELECT
        '__TABLE_NAME__' AS table_name,
        src.__JOIN_KEY__::varchar AS identifier,
        __SOURCE_ROW_EXPR__ AS source_row,
        __TARGET_ROW_EXPR__ AS service_row,
        CASE
            WHEN tgt.__JOIN_KEY__ IS NULL THEN 'target'
            WHEN src.__JOIN_KEY__ IS NULL THEN 'source'
            __VERSION_BRANCHES__
        END AS stale_db,
        '__DS_EXPR__'::timestamp_ntz AS ds
    FROM
        production.__TABLE_NAME__ src
    LEFT JOIN
        shipping.__TABLE_NAME__ tgt
    ON tgt.__JOIN_KEY__ = src.__JOIN_KEY__
    WHERE
        source_row IS DISTINCT FROM service_row
        __STALE_TARGET_FILTER__
        AND (
            (__INCLUDE_NULL_TIME__ AND src.__TIME_COLUMN__ IS NULL)
            OR (
                src.__TIME_COLUMN__ < '{{ params.end_override | sql_ts or data_interval_end }}'::timestamp - interval '__DELAY_HOURS__ hours'
                AND src.__TIME_COLUMN__ >= '__WINDOW_START_EXPR__'::timestamp - interval '__DELAY_HOURS__ hours' - interval '__OVERLAP_HOURS__ hours'
            )
        )
        AND (
            tgt.__JOIN_KEY__ IS NULL
            OR tgt.__TIME_COLUMN__ IS NULL
            OR tgt.__TIME_COLUMN__ < '{{ params.end_override | sql_ts or data_interval_end }}'::timestamp - interval '__DELAY_HOURS__ hours'
        )

    UNION

    /*
        Part 2 — reverse join. See ../FILL_SQL.md
    */
    SELECT
        '__TABLE_NAME__' AS table_name,
        tgt.__JOIN_KEY__::varchar AS identifier,
        __SOURCE_ROW_EXPR__ AS source_row,
        __TARGET_ROW_EXPR__ AS service_row,
        CASE
            WHEN tgt.__JOIN_KEY__ IS NULL THEN 'target'
            WHEN src.__JOIN_KEY__ IS NULL THEN 'source'
            __VERSION_BRANCHES__
        END AS stale_db,
        '__DS_EXPR__'::timestamp_ntz AS ds
    FROM
        shipping.__TABLE_NAME__ tgt
    LEFT JOIN
        production.__TABLE_NAME__ src
    ON src.__JOIN_KEY__ = tgt.__JOIN_KEY__
    WHERE
        source_row IS DISTINCT FROM service_row
        __STALE_TARGET_FILTER__
        AND (
            (__INCLUDE_NULL_TIME__ AND tgt.__TIME_COLUMN__ IS NULL)
            OR (
                tgt.__TIME_COLUMN__ < '{{ params.end_override | sql_ts or data_interval_end }}'::timestamp - interval '__DELAY_HOURS__ hours'
                AND tgt.__TIME_COLUMN__ >= '__WINDOW_START_EXPR__'::timestamp - interval '__DELAY_HOURS__ hours' - interval '__OVERLAP_HOURS__ hours'
            )
        )
        AND (
            src.__JOIN_KEY__ IS NULL
            OR src.__TIME_COLUMN__ IS NULL
            OR src.__TIME_COLUMN__ < '{{ params.end_override | sql_ts or data_interval_end }}'::timestamp - interval '__DELAY_HOURS__ hours'
        )
;
