package com.example.sqlagent;
import java.util.List;
public final class AgentWindowTest {
  public static void main(String[] args) {
    var row = new String[]{"e41423f9-6616-40ce-8da0-a13d97e36769","Nightly","1","1","0","20261229","70503","20261230","0"};
    var grid = new AgentWindow.Grid(List.of("job_id","name","enabled","current_execution_status","last_run_outcome","last_run_date","last_run_time","next_run_date","next_run_time"),List.<String[]>of(row),false);
    var j = AgentWindow.Job.from(grid,row);
    assert j.name().equals("Nightly");
    assert j.activity().equals("Executing");
    assert j.outcome().equals("Failed");
    assert j.last().equals("2026-12-29 07:05:03");
    assert j.next().equals("2026-12-30 00:00:00");
    assert AgentWindow.date("0","0").equals("Not recorded");
    assert AgentWindow.outcomeName("1").equals("Succeeded");
    assert AgentWindow.activityName("4").equals("Idle");
    var detailRow = new String[]{"20261229","225200","0","1","251230","0","0","20261230","0"};
    var detailGrid = new AgentWindow.Grid(List.of("last_run_date","last_run_time","run_status","enabled","run_duration","next_run_date","next_run_time","active_start_date","active_start_time"),List.<String[]>of(detailRow),false);
    assert AgentWindow.formatDetailValue(detailGrid,detailRow,0).equals("2026-12-29");
    assert AgentWindow.formatDetailValue(detailGrid,detailRow,1).equals("22:52:00");
    assert AgentWindow.formatDetailValue(detailGrid,detailRow,2).equals("Failed");
    assert AgentWindow.formatDetailValue(detailGrid,detailRow,3).equals("Yes");
    assert AgentWindow.formatDetailValue(detailGrid,detailRow,4).equals("25:12:30");
    assert AgentWindow.formatDetailValue(detailGrid,detailRow,5).equals("Not recorded");
    assert AgentWindow.formatDetailValue(detailGrid,detailRow,6).equals("Not recorded");
    assert AgentWindow.formatDetailValue(detailGrid,detailRow,8).equals("00:00:00");
    assert AgentWindow.humanHeader("last_run_date").equals("Last Run Date");
    assert AgentWindow.humanHeader("job_id").equals("Job ID");
    assert AgentWindow.datePart("20260229").equals("20260229");
    assert AgentWindow.timePart("70503").equals("07:05:03");
    System.out.println("Job parsing and detail formatting tests passed.");
  }
}
