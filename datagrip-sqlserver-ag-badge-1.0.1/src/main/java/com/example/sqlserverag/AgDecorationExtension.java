package com.example.sqlserverag;

import com.intellij.database.dataSource.LocalDataSource;
import com.intellij.database.dialects.mssql.model.MsDatabase;
import com.intellij.database.explorer.structure.DbTreeNodeDecoration;
import com.intellij.database.explorer.structure.DvDecorationExtension;
import com.intellij.database.model.basic.BasicModel;
import com.intellij.database.model.basic.BasicNode;
import com.intellij.database.psi.DbPsiFacade;
import com.intellij.database.util.DbImplUtil;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.wm.WindowManager;
import org.jetbrains.annotations.NotNull;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Adds an AG indicator to Microsoft SQL Server databases that participate in an
 * Always On Availability Group.
 *
 * The tree decoration itself never performs network I/O. The first time a SQL
 * Server model is seen, AG membership is loaded on a pooled/background thread
 * and cached. The Database Explorer only performs an in-memory map lookup.
 */
public final class AgDecorationExtension implements DvDecorationExtension {
    private static final Logger LOG = Logger.getInstance(AgDecorationExtension.class);

    private static final String AG_QUERY = """
            SELECT
                adc.database_name,
                ag.name AS availability_group
            FROM sys.availability_databases_cluster adc
            JOIN sys.availability_groups ag
                ON adc.group_id = ag.group_id
            """;

    // AG membership rarely changes. Refresh occasionally while keeping tree rendering cheap.
    private static final long CACHE_TTL_MS = 15 * 60 * 1000L;

    // If a connection/query fails, do not retry on every tree repaint.
    private static final long FAILURE_BACKOFF_MS = 60 * 1000L;

    private static final Map<BasicModel, CacheEntry> CACHE = new ConcurrentHashMap<>();
    private static final Set<BasicModel> LOADING = ConcurrentHashMap.newKeySet();
    private static final Map<BasicModel, Long> RETRY_AFTER = new ConcurrentHashMap<>();

    @Override
    public @NotNull DbTreeNodeDecoration decorate(
            @NotNull BasicNode node,
            @NotNull DbTreeNodeDecoration decoration) {

        if (!(node instanceof MsDatabase database)) {
            return decoration;
        }

        BasicModel model = node.getModel();
        CacheEntry entry = CACHE.get(model);
        long now = System.currentTimeMillis();

        // Never block the Database Explorer renderer. A missing/stale cache is
        // refreshed asynchronously and the existing value, if any, is used now.
        if (entry == null || now - entry.loadedAtMillis() >= CACHE_TTL_MS) {
            scheduleRefresh(model, now, false);
        }

        if (entry != null && entry.availabilityGroups().containsKey(database.getName())) {
            return decoration.withSimpleParticle("  AG   ");
        }

        return decoration;
    }

    private static void scheduleRefresh(BasicModel model, long now, boolean force) {
        if (!force) {
            Long retryAfter = RETRY_AFTER.get(model);
            if (retryAfter != null && now < retryAfter) {
                return;
            }
        }

        if (!LOADING.add(model)) {
            return;
        }

        ApplicationManager.getApplication().executeOnPooledThread(() -> refresh(model));
    }


    /**
     * Called when DataGrip performs a user-requested refresh/synchronize action
     * for a specific data source. Only that data source is refreshed.
     *
     * If DataGrip does not expose the selected data source in the action context,
     * nothing is forced here. The normal 15-minute lazy TTL remains the fallback.
     */
    public static void forceRefresh(@NotNull LocalDataSource dataSource) {
        var dasModel = dataSource.getModel();
        if (!(dasModel instanceof BasicModel model)) {
            return;
        }

        scheduleRefresh(model, System.currentTimeMillis(), true);
    }

    private static void refresh(BasicModel model) {
        Project projectToRepaint = null;

        try {
            DataSourceTarget target = ReadAction.compute(() -> findDataSource(model));
            if (target == null) {
                RETRY_AFTER.put(model, System.currentTimeMillis() + FAILURE_BACKOFF_MS);
                return;
            }

            projectToRepaint = target.project();
            Map<String, String> availabilityGroups = queryAvailabilityGroups(target);

            CACHE.put(
                    model,
                    new CacheEntry(Collections.unmodifiableMap(availabilityGroups), System.currentTimeMillis())
            );
            RETRY_AFTER.remove(model);
        }
        catch (Throwable t) {
            // Fail closed: if AG detection cannot run, DataGrip behaves normally
            // and simply displays no AG marker. Do not let plugin failures affect
            // Database Explorer functionality.
            RETRY_AFTER.put(model, System.currentTimeMillis() + FAILURE_BACKOFF_MS);
            LOG.debug("Unable to load SQL Server Availability Group membership", t);
        }
        finally {
            LOADING.remove(model);
            if (projectToRepaint != null) {
                repaint(projectToRepaint);
            }
        }
    }

    private static DataSourceTarget findDataSource(BasicModel model) {
        for (Project project : ProjectManager.getInstance().getOpenProjects()) {
            if (project.isDisposed()) {
                continue;
            }

            for (var dataSource : DbPsiFacade.getInstance(project).getDataSources()) {
                LocalDataSource localDataSource = DbImplUtil.getMaybeLocalDataSource(dataSource);
                if (localDataSource != null && localDataSource.getModel() == model) {
                    return new DataSourceTarget(project, localDataSource);
                }
            }
        }

        return null;
    }

    private static Map<String, String> queryAvailabilityGroups(DataSourceTarget target) throws Exception {
        // DataGrip 2026.2/2026.3 exposes Builder.create() as a Kotlin suspend function.
        // Keep the decorator Java-only and cross that coroutine boundary in one
        // tiny Kotlin helper, while still running this whole refresh off the UI thread.
        return AgConnectionQuery.query(
                target.project(),
                target.dataSource(),
                AG_QUERY
        );
    }

    private static void repaint(Project project) {
        ApplicationManager.getApplication().invokeLater(() -> {
            if (project.isDisposed()) {
                return;
            }

            var frame = WindowManager.getInstance().getFrame(project);
            if (frame != null) {
                frame.repaint();
            }
        });
    }

    private record CacheEntry(Map<String, String> availabilityGroups, long loadedAtMillis) {}

    private record DataSourceTarget(Project project, LocalDataSource dataSource) {}
}
