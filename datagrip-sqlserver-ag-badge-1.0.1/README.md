# SQL Server Availability Group Badge for DataGrip

Version **1.0.1**.

Adds a subtle, DataGrip-style `AG` indicator beside Microsoft SQL Server databases that are members of an Always On Availability Group.

## Behavior

- First time a SQL Server datasource is rendered: AG membership is queried in the background.
- Right-click a datasource and use Refresh/Synchronize: that datasource is force-refreshed when DataGrip exposes it in the action context.
- Right-click a database and use Refresh/Synchronize: its containing datasource is force-refreshed when DataGrip exposes it in the action context.
- Cached data older than 15 minutes is refreshed lazily the next time DataGrip renders a database node for that datasource.
- There is **no timer** that runs every 15 minutes. An untouched DataGrip window does not continuously query your servers.
- Query failures never block Database Explorer. On an initial failure there is simply no `AG` indicator. If a refresh fails after a successful check, the last successful cache remains until another successful refresh replaces it.
- SQL Server instances with no Availability Groups simply show no `AG` indicators.
- Non-SQL Server datasources are ignored.

The indicator represents **Availability Group membership only**. It does not claim that the replica is currently synchronized or healthy.

## Query

The plugin runs this read-only query:

```sql
SELECT
    adc.database_name,
    ag.name AS availability_group
FROM sys.availability_databases_cluster adc
JOIN sys.availability_groups ag
    ON adc.group_id = ag.group_id;
```

## Requirements

- DataGrip 2026.2.x and 2026.3.x. The plugin is intentionally capped to build `262.*` so it will not load into a future major DataGrip platform version until compatibility is checked.
- Java 25 for building the plugin
- The connected SQL Server login must be able to read `sys.availability_databases_cluster` and `sys.availability_groups` for AG detection to work.

## Build on macOS

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
export PATH="$JAVA_HOME/bin:$PATH"
gradle --stop
gradle buildPlugin
```

If DataGrip is not installed at `/Applications/DataGrip.app`, pass its location explicitly:

```bash
gradle buildPlugin -PdatagripHome=/path/to/DataGrip.app
```

The installable plugin ZIP will be created under:

```text
build/distributions/
```

Install it from DataGrip using **Settings > Plugins > gear icon > Install Plugin from Disk...** and restart DataGrip.

## Notes

This plugin uses DataGrip's experimental Database Explorer decoration extension point. A future DataGrip release may require a compatibility update. The SQL query and tree rendering are isolated so a detection failure falls back to normal DataGrip behavior.


## 1.0.1

- Adds DataGrip 2026.3 / IntelliJ Platform 263 compatibility.
- Keeps support for DataGrip 2026.2 / branch 262.
- No behavioral changes to AG detection or caching.
