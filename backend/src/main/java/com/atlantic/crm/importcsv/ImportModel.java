package com.atlantic.crm.importcsv;
import java.util.*;
public final class ImportModel {
    private ImportModel(){}
    public enum Scope {GLOBAL,TEAM,OWN}
    public enum Status {READY,DUPLICATE,INVALID,CONFLICT,POLICY_DENIED}
    public record LeadRow(String name,String phone,String email,String interest,String origin){}
    record Parsed(int row,LeadRow data,String error){}
    public record RowResult(int row,Status status,String code){}
    public record Preview(List<RowResult> rows,int ready,int duplicates,int blocked,String token){public Preview{rows=List.copyOf(rows);}}
    public record Result(UUID id,int created,int duplicates){}
}
