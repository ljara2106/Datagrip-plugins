package com.example.sqlserverag

import com.intellij.database.dataSource.DatabaseConnectionManager
import com.intellij.database.dataSource.LocalDataSource
import com.intellij.openapi.project.Project
import kotlinx.coroutines.runBlocking

/**
 * Bridges DataGrip 2026.2/2026.3's coroutine-based connection creation API to the
 * Java decorator. This function is called only from our pooled/background
 * refresh thread, never while Database Explorer is painting.
 */
object AgConnectionQuery {
    @JvmStatic
    fun query(
        project: Project,
        dataSource: LocalDataSource,
        sql: String,
    ): Map<String, String> = runBlocking {
        val groups = HashMap<String, String>()

        val connectionRef = DatabaseConnectionManager.getInstance()
            .build(project, dataSource)
            .create()
            ?: return@runBlocking groups

        connectionRef.use { ref ->
            val remoteConnection = ref.get().remoteConnection
            val statement = remoteConnection.prepareStatement(sql)

            try {
                val resultSet = statement.executeQuery()
                try {
                    while (resultSet.next()) {
                        val databaseName = resultSet.getString(1)
                        val groupName = resultSet.getString(2)
                        if (databaseName != null) {
                            groups[databaseName] = groupName
                        }
                    }
                } finally {
                    resultSet.close()
                }
            } finally {
                statement.close()
            }
        }

        groups
    }
}
