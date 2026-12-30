# DataGrip Plugins

A small collection of local DataGrip plugins for Microsoft SQL Server.

| Plugin | Folder | Description |
| --- | --- | --- |
| SQL Server Availability Group Badge | [`datagrip-sqlserver-ag-badge-1.0.1`](datagrip-sqlserver-ag-badge-1.0.1/) | Shows an `AG` indicator beside SQL Server databases that are members of an Always On Availability Group. Built with Gradle against the IntelliJ Platform. |
| SQL Server Agent Manager | [`sql-agent-manager-source-1.0.2`](sql-agent-manager-source-1.0.2/) | Tool window to inspect and manage SQL Server Agent jobs (history, steps, schedules, activity, properties, start/stop/enable/disable) using existing DataGrip connections. Built with a standalone `build.sh`. |

Each plugin folder has its own `README.md` with requirements, build steps and install instructions, and its own `.gitignore` for build output.

## Requirements

- DataGrip 2026.2.x / 2026.3.x (see each plugin's README for the supported build range)
- macOS for building as documented (paths default to `/Applications/DataGrip.app` and can be overridden)
- Java 25 toolchain for the Gradle-based badge plugin; the Agent Manager uses DataGrip's bundled JBR

## Install

Build the plugin ZIP as described in the plugin's README, then in DataGrip open **Settings > Plugins > gear icon > Install Plugin from Disk...**, select the ZIP and restart DataGrip.

## Notes

These plugins use JetBrains database internals and are tied to the DataGrip build range declared in each plugin descriptor. They connect only through DataGrip's existing data source configuration; no credentials are stored or read directly by the plugins.
