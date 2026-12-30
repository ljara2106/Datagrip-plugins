# SQL Server Agent Manager v1.0.2

Local DataGrip plugin for build 263 (2026.3). Tested compilation against DataGrip build DB-263.9005.88 using its bundled JBR 25, plus offline job result parsing. Not yet tested against a live SQL Server or loaded in a running IDE.

## Install

DataGrip > Settings > Plugins > gear icon > Install Plugin from Disk. Select the plugin ZIP without unzipping. Restart DataGrip. Open View > Tool Windows > SQL Server Agent.

Select a Microsoft SQL Server data source, then Refresh jobs. Select a job and click View details or double-click the row to open the Details tab. Choose History, Steps, Schedules, Activity or Properties, then Load details. Click a detail row to display all its values including long commands and messages. Dates, times, durations, enabled flags and run status codes in details are formatted for readability. Times remain in server time. The tool window defaults to the right; an existing bottom placement is migrated once per project, and later manual placement is respected.

Uses the IDE's existing connection manager, including the saved driver, authentication and connection configuration. No AWS API or separate credential store. SQL Server on EC2 and Amazon RDS for SQL Server both use standard msdb procedures. SQL Agent availability and roles determine visibility and allowed operations. SQLAgentReaderRole can view jobs; SQLAgentOperatorRole can generally start and stop jobs; editing jobs may require ownership or additional authorization. AWS RDS imposes additional restrictions.

Start, stop, enable and disable require confirmation with exact job and data source named. The buttons are disabled for IDE read-only sources and writes are refused when the opened connection is not in Auto-commit mode. Do not grant extra database privileges simply to use this plugin. Verify results with Refresh jobs. No automatic connections, polling or job operations on startup.

First test on a non-production EC2 and RDS server using read-only browsing. Job times represent SQL Server times and detail tables show underlying procedure data. Job list is capped at 10,000 and details at 2,000 returned rows; no history is deleted.

## Rebuild

Run ./build.sh on a Mac with DataGrip 2026.3 installed at /Applications/DataGrip.app. DATAGRIP_HOME can point to the app's Contents directory; PLUGIN_JAVA_HOME can override the bundled JBR. No Gradle or dependency download needed. The build calls the installed IDE's bundled javac and packages the plugin. Output: build/sql-agent-manager-1.0.2.zip.

This uses JetBrains database internals, so later DataGrip versions may require API adjustments and recompilation.
