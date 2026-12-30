package com.example.sqlserverag

import com.intellij.database.DatabaseDataKeysCore
import com.intellij.database.util.DbImplUtil
import com.intellij.ide.DataManager
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.actionSystem.ex.AnActionListener
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity
import java.util.Locale

/**
 * Watches normal DataGrip refresh/synchronize actions.
 *
 * When DataGrip exposes the selected data source in the action context, only that
 * SQL Server data source is force-refreshed. If no data source can be resolved,
 * this listener does nothing and the decorator's 15-minute lazy TTL remains the
 * fallback.
 */
class AgRefreshActivity : ProjectActivity {
    override suspend fun execute(project: Project) {
        val connection = ApplicationManager.getApplication()
            .messageBus
            .connect(project)

        connection.subscribe(AnActionListener.TOPIC, object : AnActionListener {
            override fun afterActionPerformed(
                action: AnAction,
                dataContext: DataContext,
                event: AnActionEvent,
            ) {
                if (event.project != project) return

                val actionId = ActionManager.getInstance().getId(action)
                val text = event.presentation.text

                if (!looksLikeDatabaseRefresh(actionId, text)) return

                val dasDataSource = DataManager.getInstance().loadFromDataContext(
                    dataContext,
                    DatabaseDataKeysCore.DATA_SOURCE_KEY,
                )
                val localDataSource = DbImplUtil.getMaybeLocalDataSource(dasDataSource)

                if (localDataSource != null) {
                    LOG.debug(
                        "Detected database refresh action for ${localDataSource.sourceName}: " +
                            "id=$actionId, text=$text"
                    )
                    AgDecorationExtension.forceRefresh(localDataSource)
                } else {
                    LOG.debug(
                        "Detected database refresh action but no selected data source was " +
                            "available in the action context: id=$actionId, text=$text"
                    )
                }
            }
        })
    }

    private fun looksLikeDatabaseRefresh(actionId: String?, text: String?): Boolean {
        val id = actionId?.lowercase(Locale.ROOT).orEmpty()
        val label = text?.lowercase(Locale.ROOT).orEmpty()

        val isRefresh =
            "refresh" in id || "synchron" in id ||
                label == "refresh" || "synchron" in label

        if (!isRefresh) return false

        val isDatabaseAction =
            "database" in id || "datasource" in id || "data.source" in id || "db" in id

        return isDatabaseAction || label == "refresh" || "synchron" in label
    }

    companion object {
        private val LOG = Logger.getInstance(AgRefreshActivity::class.java)
    }
}
