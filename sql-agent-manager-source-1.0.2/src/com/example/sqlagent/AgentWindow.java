package com.example.sqlagent;

import com.intellij.database.Dbms;
import com.intellij.database.dataSource.*;
import com.intellij.database.remote.jdbc.*;
import com.intellij.database.util.GuardedRef;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowFactory;
import com.intellij.openapi.wm.ToolWindowAnchor;
import com.intellij.icons.AllIcons;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.ui.JBColor;
import com.intellij.ui.content.ContentFactory;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.table.JBTable;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import javax.swing.table.TableRowSorter;
import javax.swing.event.DocumentListener;
import javax.swing.event.DocumentEvent;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.Comparator;
import java.util.regex.Pattern;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

public final class AgentWindow implements ToolWindowFactory {
    @Override public Icon getIcon(){return AllIcons.General.History;}
    @Override public void createToolWindowContent(Project project, ToolWindow window) {
        window.setIcon(getIcon());
        // Migrate existing installations once; thereafter honor the user's dock placement.
        var preferences=PropertiesComponent.getInstance(project);
        String key="com.example.sqlagent.rightAnchorMigrated";
        if(!preferences.getBoolean(key,false)){
            ApplicationManager.getApplication().invokeLater(()->{
                if(project.isDisposed()||window.isDisposed())return;
                if(window.getAnchor()==ToolWindowAnchor.BOTTOM)window.setAnchor(ToolWindowAnchor.RIGHT,null);
                preferences.setValue(key,true);
            });
        }
        Panel panel = new Panel(project);
        var content = ContentFactory.getInstance().createContent(panel, "", false);
        content.setDisposer(panel);
        window.getContentManager().addContent(content);
    }

    record Grid(List<String> columns, List<String[]> rows, boolean truncated) {
        String get(String[] row, String column) {
            for (int i=0; i<columns.size(); i++) {
                if (columns.get(i).equalsIgnoreCase(column)) return row[i];
            }
            return "";
        }
    }
    record Job(String id, String name, String enabled, String activity, String outcome, String last, String next) {
        static Job from(Grid g, String[] r) {
            return new Job(g.get(r,"job_id"), g.get(r,"name"), g.get(r,"enabled"),
                activityName(g.get(r,"current_execution_status")), outcomeName(g.get(r,"last_run_outcome")),
                date(g.get(r,"last_run_date"),g.get(r,"last_run_time")),
                date(g.get(r,"next_run_date"),g.get(r,"next_run_time")));
        }
    }
    static String activityName(String v) {
        return switch(v) {
            case "1" -> "Executing"; case "2" -> "Waiting for thread"; case "3" -> "Between retries";
            case "4" -> "Idle"; case "5" -> "Suspended"; case "6" -> "Waiting for step";
            case "7" -> "Performing completion"; default -> "Unknown ("+v+")";
        };
    }
    static String outcomeName(String v) {
        return switch(v) {
            case "0" -> "Failed"; case "1" -> "Succeeded"; case "2" -> "Retry";
            case "3" -> "Canceled"; case "4" -> "In progress"; case "5" -> "Unknown";
            default -> "Unknown ("+v+")";
        };
    }
    static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("HH:mm:ss",Locale.ROOT);
    static String datePart(String value){
        if(value==null||value.isBlank())return "";
        try{
            int n=Integer.parseInt(value);
            if(n==0)return "Not recorded";
            return LocalDate.of(n/10000,(n/100)%100,n%100).toString();
        }catch(RuntimeException ex){return value;}
    }
    static String timePart(String value){
        if(value==null||value.isBlank())return "";
        try{
            int n=Integer.parseInt(value);
            return LocalTime.of(n/10000,(n/100)%100,n%100).format(CLOCK);
        }catch(RuntimeException ex){return value;}
    }
    static String duration(String value){
        if(value==null||value.isBlank())return "";
        try{
            long n=Long.parseLong(value);
            if(n<0||n%100>=60||(n/100)%100>=60)return value;
            return String.format(Locale.ROOT,"%02d:%02d:%02d",n/10000,(n/100)%100,n%100);
        }catch(RuntimeException ex){return value;}
    }
    static String date(String d,String t) {
        String day=datePart(d), time=timePart(t);
        if(day.isBlank()||day.equals("Not recorded"))return "Not recorded";
        return time.isBlank()?day:day+" "+time;
    }
    static String humanHeader(String column){
        return java.util.Arrays.stream(column.split("_"))
            .map(w->w.equalsIgnoreCase("id")?"ID":w.isEmpty()?"":Character.toUpperCase(w.charAt(0))+w.substring(1))
            .collect(java.util.stream.Collectors.joining(" "));
    }
    static String formatDetailValue(Grid grid,String[] row,int i){
        String name=grid.columns.get(i).toLowerCase(Locale.ROOT), raw=row[i];
        if(raw==null||raw.isBlank())return "";
        if(name.equals("run_duration")||name.equals("last_run_duration"))return duration(raw);
        if(name.equals("run_status")||name.equals("last_run_outcome"))return outcomeName(raw);
        if(name.equals("current_execution_status"))return activityName(raw);
        if(name.equals("enabled"))return raw.equals("1")?"Yes":raw.equals("0")?"No":raw;
        if(name.endsWith("_date") && raw.matches("[0-9]{1,8}"))return datePart(raw);
        if(name.endsWith("_time") && raw.matches("[0-9]{1,6}")){
            String day=grid.get(row,name.substring(0,name.length()-5)+"_date");
            if(day.equals("0")&&!name.startsWith("active_"))return "Not recorded";
            return timePart(raw);
        }
        return raw;
    }

    static Grid query(Project project, LocalDataSource source, String sql, String id, int limit) throws Exception {
        ProgressManager.checkCanceled();
        try (GuardedRef<DatabaseConnection> ref = DatabaseConnectionManager.getInstance().build(project, source).createBlocking()) {
            if(ref==null) throw new IllegalStateException("DataGrip could not open a connection.");
            RemoteConnection connection=ref.get().getRemoteConnection();
            if(sql.contains("DECLARE @rc int") && !connection.getAutoCommit())
                throw new IllegalStateException("Job changes require a DataGrip connection in Auto-commit mode. No change was submitted.");
            RemotePreparedStatement s=connection.prepareStatement(sql);
            try {
                s.setQueryTimeout(45);
                if(id!=null) s.setString(1, UUID.fromString(id).toString());
                ProgressManager.checkCanceled();
                boolean has=s.execute();
                while(!has && s.getUpdateCount()!=-1) has=s.getMoreResults();
                if(!has) throw new IllegalStateException("SQL Server returned no result set.");
                RemoteResultSet r=s.getResultSet();
                try {
                    RemoteResultSetMetaData md=r.getMetaData();
                    List<String> cols=new ArrayList<>();
                    for(int i=1;i<=md.getColumnCount();i++) cols.add(md.getColumnLabel(i));
                    List<String[]> rows=new ArrayList<>();
                    boolean truncated=false;
                    while(r.next()){
                        ProgressManager.checkCanceled();
                        if(rows.size()>=limit){ truncated=true; break; }
                        String[] row=new String[cols.size()];
                        for(int i=0;i<row.length;i++){
                            String val=r.getString(i+1);
                            row[i]=val==null?"":val;
                        }
                        rows.add(row);
                    }
                    return new Grid(cols,rows,truncated);
                } finally { r.close(); }
            } finally { s.close(); }
        }
    }

    static final class Panel extends JPanel implements Disposable {
        final Project project;
        final JComboBox<LocalDataSource> sources=new JComboBox<>();
        final JButton reloadSources=new JButton("Reload servers"), refresh=new JButton("Refresh jobs");
        final JTextField search=new JTextField(12);
        final JTextArea status=new JTextArea("Select a SQL Server data source, then refresh.",2,25);
        final JTabbedPane tabs=new JTabbedPane();
        final JTextArea selectedSummary=new JTextArea("Select a job to inspect.",3,25);
        final JButton openDetails=new JButton("View details");
        final DefaultTableModel jobModel=readonlyModel(new Object[]{"Job","Enabled","Activity","Last result","Last run","Next run"});
        final JBTable jobs=new JBTable(jobModel), detail=new JBTable();
        final JTextArea cell=new JTextArea(4,30);
        final JComboBox<String> section=new JComboBox<>(new String[]{"History","Steps","Schedules","Activity","Properties"});
        final JButton loadDetail=new JButton("Load details");
        final JButton start=new JButton("Start"), stop=new JButton("Stop"), enable=new JButton("Enable"), disable=new JButton("Disable");
        final List<Job> records=new ArrayList<>();
        final TableRowSorter<DefaultTableModel> sorter=new TableRowSorter<>(jobModel);
        boolean busy=false, disposed=false, reloading=false;
        LocalDataSource loadedSource;
        Panel(Project project){
            super(new BorderLayout(6,6)); this.project=project;
            setBorder(BorderFactory.createEmptyBorder(8,8,8,8));
            sources.setRenderer(new DefaultListCellRenderer(){
                @Override public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean selected,boolean focus){
                    super.getListCellRendererComponent(l,v,i,selected,focus);
                    if(v instanceof LocalDataSource ds) setText(ds.getName()+(ds.isReadOnly()?" (read only)":""));
                    return this;
                }
            });
            JPanel head=new JPanel(new BorderLayout(4,4));
            JPanel top=new JPanel(new BorderLayout(4,4));
            top.add(sources,BorderLayout.CENTER); top.add(reloadSources,BorderLayout.EAST);
            JPanel toolbar=new JPanel(new BorderLayout(4,4));
            toolbar.add(refresh,BorderLayout.WEST);
            JPanel filter=new JPanel(new BorderLayout(4,4));
            filter.add(new JLabel("Filter:"),BorderLayout.WEST);filter.add(search,BorderLayout.CENTER);
            toolbar.add(filter,BorderLayout.CENTER);
            head.add(top,BorderLayout.NORTH); head.add(toolbar,BorderLayout.CENTER);
            add(head,BorderLayout.NORTH);
            jobs.setSelectionMode(ListSelectionModel.SINGLE_SELECTION); jobs.setRowSorter(sorter);
            jobs.setAutoResizeMode(JTable.AUTO_RESIZE_OFF); jobs.setRowHeight(Math.max(jobs.getRowHeight(),26));
            int[] widths={260,68,125,110,150,150};
            for(int i=0;i<widths.length;i++) jobs.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
            jobs.setDefaultRenderer(Object.class,new StatusRenderer());
            JPanel jobPage=new JPanel(new BorderLayout(4,4));
            JBScrollPane jobScroll=new JBScrollPane(jobs);
            jobScroll.setMinimumSize(new Dimension(0,0));
            jobPage.add(jobScroll,BorderLayout.CENTER);
            JPanel jobControls=new JPanel(new BorderLayout(4,4));
            jobControls.add(openDetails,BorderLayout.NORTH);
            JPanel commands=new JPanel(new GridLayout(1,4,4,0));
            commands.add(start);commands.add(stop);commands.add(enable);commands.add(disable);
            jobControls.add(commands,BorderLayout.SOUTH);
            jobPage.add(jobControls,BorderLayout.SOUTH);

            JPanel detailPage=new JPanel(new BorderLayout(4,4));
            JPanel detailHeader=new JPanel(new BorderLayout(4,4));
            selectedSummary.setEditable(false);selectedSummary.setOpaque(false);
            selectedSummary.setLineWrap(true);selectedSummary.setWrapStyleWord(true);
            detailHeader.add(selectedSummary,BorderLayout.NORTH);
            JPanel detailToolbar=new JPanel(new BorderLayout(4,4));
            detailToolbar.add(section,BorderLayout.CENTER);detailToolbar.add(loadDetail,BorderLayout.EAST);
            detailHeader.add(detailToolbar,BorderLayout.SOUTH);
            detailPage.add(detailHeader,BorderLayout.NORTH);
            detail.setAutoResizeMode(JTable.AUTO_RESIZE_OFF); detail.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            detail.setRowHeight(Math.max(detail.getRowHeight(),26));
            detail.setDefaultRenderer(Object.class,new StatusRenderer());
            cell.setEditable(false);cell.setLineWrap(true);cell.setWrapStyleWord(true);cell.setText("Select a detail row to read its full values.");
            JBScrollPane detailScroll=new JBScrollPane(detail), cellScroll=new JBScrollPane(cell);
            detailScroll.setMinimumSize(new Dimension(0,0));cellScroll.setMinimumSize(new Dimension(0,0));
            JSplitPane detailSplit=new JSplitPane(JSplitPane.VERTICAL_SPLIT,detailScroll,cellScroll);
            detailSplit.setResizeWeight(0.65);detailSplit.setContinuousLayout(true);detailSplit.setOneTouchExpandable(true);
            detailPage.add(detailSplit,BorderLayout.CENTER);
            tabs.addTab("Jobs",jobPage);tabs.addTab("Details",detailPage);
            add(tabs,BorderLayout.CENTER);
            status.setEditable(false);status.setOpaque(false);status.setLineWrap(true);status.setWrapStyleWord(true);
            status.setFocusable(false);
            add(status,BorderLayout.SOUTH);
            openDetails.addActionListener(e->{if(selectedJob()!=null&&!busy){tabs.setSelectedIndex(1);details();}});
            jobs.addMouseListener(new java.awt.event.MouseAdapter(){
                @Override public void mouseClicked(java.awt.event.MouseEvent e){
                    if(e.getClickCount()==2&&SwingUtilities.isLeftMouseButton(e)&&jobs.rowAtPoint(e.getPoint())>=0&&!busy)openDetails.doClick();
                }
            });
            jobs.getSelectionModel().addListSelectionListener(e->{if(!e.getValueIsAdjusting()){clearDetails();updateSummary();buttons();}});
            detail.getSelectionModel().addListSelectionListener(e->{
                if(e.getValueIsAdjusting()) return;
                int r=detail.getSelectedRow();
                if(r<0)return;
                StringBuilder b=new StringBuilder();
                for(int c=0;c<detail.getColumnCount();c++) b.append(detail.getColumnName(c)).append(": ").append(detail.getValueAt(r,c)).append("\n");
                cell.setText(b.toString());cell.setCaretPosition(0);
            });
            sources.addActionListener(e->{if(!reloading){clearJobs();status.setText("Selected server. Refresh jobs to connect.");buttons();}});
            reloadSources.addActionListener(e->reload()); refresh.addActionListener(e->loadJobs());
            loadDetail.addActionListener(e->details());
            section.addActionListener(e->clearDetails());
            start.addActionListener(e->mutate("Start","sp_start_job",null));
            stop.addActionListener(e->mutate("Stop","sp_stop_job",null));
            enable.addActionListener(e->mutate("Enable","sp_update_job",1));
            disable.addActionListener(e->mutate("Disable","sp_update_job",0));
            search.getDocument().addDocumentListener(new DocumentListener(){
                void changed(){sorter.setRowFilter(RowFilter.regexFilter("(?i)"+Pattern.quote(search.getText()),0));}
                public void insertUpdate(DocumentEvent e){changed();} public void removeUpdate(DocumentEvent e){changed();} public void changedUpdate(DocumentEvent e){changed();}
            });
            reload();
        }
        static final class StatusRenderer extends DefaultTableCellRenderer {
            @Override public Component getTableCellRendererComponent(JTable table,Object value,boolean selected,boolean focus,int row,int col){
                super.getTableCellRendererComponent(table,value,selected,focus,row,col);
                String v=String.valueOf(value);
                if(!selected){
                    Color color=switch(v){
                        case "Succeeded" -> new JBColor(new Color(0x25783D),new Color(0x73C991));
                        case "Failed" -> new JBColor(new Color(0xB02B36),new Color(0xF39794));
                        case "Executing", "In progress" -> new JBColor(new Color(0x285CA8),new Color(0x8AB4F8));
                        default -> table.getForeground();
                    };
                    setForeground(color);
                }
                setToolTipText(v.isBlank()?null:v.replace("<","‹").replace(">","›"));
                return this;
            }
        }
        void updateSummary(){
            Job j=selectedJob();
            selectedSummary.setText(j==null?"Select a job to inspect.":j.name+"  |  "+j.activity+"  |  "+j.outcome+"\nLast run: "+j.last+"\nNext run: "+j.next);
            selectedSummary.setCaretPosition(0);
        }
        static DefaultTableModel readonlyModel(Object[] cols){return new DefaultTableModel(cols,0){@Override public boolean isCellEditable(int r,int c){return false;}};}
        LocalDataSource selected(){return (LocalDataSource)sources.getSelectedItem();}
        Job selectedJob(){int r=jobs.getSelectedRow(); if(r<0)return null; int i=jobs.convertRowIndexToModel(r);return i<records.size()?records.get(i):null;}
        void reload(){
            LocalDataSource old=selected();reloading=true;
            sources.removeAllItems();
            LocalDataSourceManager.getInstance(project).getDataSources().stream()
                .filter(ds->ds.getDbms()==Dbms.MSSQL || ds.getDbms()==Dbms.MSSQL_LOCALDB)
                .sorted(Comparator.comparing(LocalDataSource::getName,String.CASE_INSENSITIVE_ORDER)).forEach(sources::addItem);
            if(old!=null) for(int i=0;i<sources.getItemCount();i++) if(old==sources.getItemAt(i))sources.setSelectedIndex(i);
            reloading=false;clearJobs();
            status.setText(sources.getItemCount()==0?"No SQL Server data sources found.":"Select a server, then refresh jobs.");
            buttons();
        }
        void clearDetails(){detail.setModel(readonlyModel(new Object[]{}));cell.setText("Select a detail row to read its full values.");}
        void clearJobs(){loadedSource=null;records.clear();jobModel.setRowCount(0);clearDetails();updateSummary();tabs.setSelectedIndex(0);}
        void buttons(){
            boolean ready=!busy&&selected()!=null; boolean picked=ready&&loadedSource==selected()&&selectedJob()!=null;
            reloadSources.setEnabled(!busy); sources.setEnabled(!busy);refresh.setEnabled(ready);
            jobs.setEnabled(!busy);search.setEnabled(!busy);section.setEnabled(!busy);loadDetail.setEnabled(picked);openDetails.setEnabled(picked);tabs.setEnabledAt(1,picked||busy&&loadedSource!=null);
            boolean writable=picked&&!selected().isReadOnly();
            start.setEnabled(writable);stop.setEnabled(writable);enable.setEnabled(writable);disable.setEnabled(writable);
        }
        void showError(Throwable ex){
            Throwable root=ex.getCause()==null?ex:ex.getCause();
            status.setText("Operation did not complete. Refresh to verify server state.");
            JTextArea msg=new JTextArea(String.valueOf(root.getMessage()),8,55);
            msg.setLineWrap(true);msg.setWrapStyleWord(true);msg.setEditable(false);
            JOptionPane.showMessageDialog(this,new JBScrollPane(msg),"SQL Server Agent",JOptionPane.ERROR_MESSAGE);
        }
        <T> void task(String label, Callable<T> work, Consumer<T> done){
            if(busy)return;busy=true;buttons();status.setText(label);
            // The connection manager calls runBlockingCancellable and therefore
            // requires a JetBrains ProgressIndicator (not a plain SwingWorker).
            try {
                new Task.Backgroundable(project, label, true) {
                    private T result;
                    @Override public void run(ProgressIndicator indicator){
                        indicator.setIndeterminate(true);
                        indicator.checkCanceled();
                        try { result=work.call(); }
                        catch(ProcessCanceledException e){throw e;}
                        catch(Exception e){throw new RuntimeException(e);}
                    }
                    @Override public void onSuccess(){
                        if(disposed||project.isDisposed())return;
                        busy=false;
                        try{done.accept(result);}
                        catch(Exception ex){showError(ex);}
                        finally{buttons();}
                    }
                    @Override public void onThrowable(Throwable ex){
                        if(disposed||project.isDisposed())return;
                        busy=false;
                        try{showError(ex);}finally{buttons();}
                    }
                    @Override public void onCancel(){
                        if(disposed||project.isDisposed())return;
                        busy=false;
                        status.setText("Operation canceled. Refresh to verify server state; submitted commands may still have run.");
                        buttons();
                    }
                }.queue();
            } catch(RuntimeException ex){
                busy=false;
                try{showError(ex);}finally{buttons();}
            }
        }
        void loadJobs(){
            LocalDataSource ds=selected();if(ds==null)return;clearJobs();
            task("Loading jobs from "+ds.getName()+"...",()->query(project,ds,"SET NOCOUNT ON; EXEC msdb.dbo.sp_help_job",null,10000),g->{
                if(!g.columns.stream().anyMatch(c->c.equalsIgnoreCase("job_id"))) throw new IllegalStateException("Unexpected job list returned by SQL Server.");
                for(String[] row:g.rows){Job j=Job.from(g,row);records.add(j);jobModel.addRow(new Object[]{j.name,"1".equals(j.enabled)?"Yes":"0".equals(j.enabled)?"No":"Unknown",j.activity,j.outcome,j.last,j.next});}
                loadedSource=ds;
                status.setText(records.size()+" visible jobs on "+ds.getName()+(g.truncated?" (limited)":"")+". Times are server time; visibility depends on permissions.");
            });
        }
        void details(){
            LocalDataSource ds=loadedSource;Job j=selectedJob();if(ds==null||j==null)return;
            String kind=(String)section.getSelectedItem();clearDetails();
            String sql=switch(kind){
                case "History" -> "EXEC msdb.dbo.sp_help_jobhistory @job_id = ?, @mode = 'FULL'";
                case "Steps" -> "EXEC msdb.dbo.sp_help_jobstep @job_id = ?";
                case "Schedules" -> "EXEC msdb.dbo.sp_help_jobschedule @job_id = ?, @include_description = 1";
                case "Activity" -> "EXEC msdb.dbo.sp_help_jobactivity @job_id = ?";
                default -> "EXEC msdb.dbo.sp_help_job @job_id = ?, @job_aspect = 'JOB'";
            };
            task("Loading "+kind.toLowerCase(Locale.ROOT)+" for "+j.name+"...",()->query(project,ds,"SET NOCOUNT ON; "+sql,j.id,2000),g->{
                DefaultTableModel m=readonlyModel(g.columns.stream().map(AgentWindow::humanHeader).toArray());
                for(String[] r:g.rows){
                    Object[] display=new Object[r.length];
                    for(int i=0;i<r.length;i++)display[i]=formatDetailValue(g,r,i);
                    m.addRow(display);
                }
                detail.setModel(m); detail.setAutoCreateRowSorter(true);
                for(int i=0;i<g.columns.size();i++)detail.getColumnModel().getColumn(i).setPreferredWidth(g.columns.get(i).equalsIgnoreCase("message")||g.columns.get(i).equalsIgnoreCase("command")?420:145);
                status.setText(kind+": "+g.rows.size()+" rows"+(g.truncated?" (limited to 2,000)":"")+". Times are server time.");
                if(!g.rows.isEmpty())detail.setRowSelectionInterval(0,0);
            });
        }
        void mutate(String verb,String proc,Integer enabledValue){
            LocalDataSource ds=loadedSource;Job j=selectedJob();if(busy||ds==null||j==null||ds!=selected()||ds.isReadOnly())return;
            String msg=verb+" job '"+j.name+"' on server '"+ds.getName()+"'?\nThis changes the live SQL Server Agent. Verify the target server before proceeding.";
            Object[] options={verb+" job","Cancel"};
            if(JOptionPane.showOptionDialog(this,msg,"Confirm "+verb,JOptionPane.DEFAULT_OPTION,JOptionPane.WARNING_MESSAGE,null,options,options[1])!=0)return;
            String sql="SET NOCOUNT ON; DECLARE @rc int; EXEC @rc = msdb.dbo."+proc+" @job_id = ?"+(enabledValue==null?"":", @enabled = "+enabledValue)+"; SELECT @rc AS result_code;";
            task("Submitting "+verb.toLowerCase(Locale.ROOT)+" to "+ds.getName()+"...",()->query(project,ds,sql,j.id,1),g->{
                if(g.rows.isEmpty()||!"0".equals(g.get(g.rows.getFirst(),"result_code")))throw new IllegalStateException("SQL Server did not return success. Refresh to verify the current job state.");
                clearJobs();
                status.setText(verb+" request accepted by SQL Server. Refresh jobs to verify status.");
            });
        }
        @Override public void dispose(){disposed=true;}
    }
}
