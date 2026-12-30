SELECT
    d.name AS database_name,
    CASE
        WHEN adc.database_name IS NOT NULL THEN 'YES'
        ELSE 'NO'
    END AS in_availability_group,
    ag.name AS availability_group
FROM sys.databases d
LEFT JOIN sys.availability_databases_cluster adc
    ON d.name = adc.database_name
LEFT JOIN sys.availability_groups ag
    ON adc.group_id = ag.group_id
ORDER BY d.name;
