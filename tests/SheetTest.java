package inventory.nellis.editor;
import org.json.*;
import java.util.*;

public class SheetTest {
 static JSONObject cell(Object x){
   if(x==null)return new JSONObject();
   JSONObject val=new JSONObject().put(x instanceof Number?"numberValue":"stringValue",x);
   return new JSONObject().put("effectiveValue",val).put("userEnteredValue",val);
 }
 static JSONObject rule(JSONObject c,String... values){
   JSONArray a=new JSONArray();for(String x:values)a.put(new JSONObject().put("userEnteredValue",x));
   return c.put("dataValidation",new JSONObject().put("condition",new JSONObject().put("type","ONE_OF_LIST").put("values",a)));
 }
 static class Fake implements Sheet.Api {
   int row=8, writes=0;
   Object purpose="Resale",status="Unknown",price=null,notes="";
   boolean fail=false;
   JSONObject grid(int col,int n,JSONArray values){return new JSONObject().put("startColumn",col).put("startRow",n-1).put("rowData",new JSONArray().put(new JSONObject().put("values",values)));}
   JSONArray cells(Object... xs){JSONArray a=new JSONArray();for(Object x:xs)a.put(cell(x));return a;}
   public JSONObject call(String path,JSONObject body)throws Exception {
     if(body!=null){
       writes++;
       JSONArray req=body.getJSONArray("requests"),a=new JSONArray();
       for(int i=0;i<req.length();i++){
          JSONObject upd=req.getJSONObject(i).getJSONObject("updateCells"),start=upd.getJSONObject("start");
          if(start.getInt("rowIndex")!=row-1||start.getInt("sheetId")!=Sheet.TAB||!upd.getString("fields").equals("userEnteredValue"))throw new AssertionError("wrong target");
          Object val=Sheet.value(upd.getJSONArray("rows").getJSONObject(0).getJSONArray("values").getJSONObject(0),"userEnteredValue");
          switch(start.getInt("columnIndex")){
            case 3:purpose=val;break;case 4:status=val;break;case 9:price=val;break;case 14:notes=val;break;
            default:throw new AssertionError("extra write");
          }
          a.put(new JSONObject());
       }
       if(fail)throw new java.io.IOException("post-write network failure");
       return new JSONObject().put("replies",a);
     }
     JSONArray b=cells(46368,"Fixture light");
     b.put(rule(cell(purpose),"Unclassified","Resale","Personal","Exclude (friend)"));
     b.put(rule(cell(status),"Unknown","Listed","Sold","Returned","Written off"));
     JSONArray d=new JSONArray();
     d.put(grid(1,7,cells("Date paid","Item","Purpose","Sale status")));
     d.put(grid(8,7,cells("Total paid","Sold price","Profit / loss","Receipt #","Nellis lot #")));
     d.put(grid(14,7,cells("Notes","Product photo URL","Linked refunds","Net cost")));
     d.put(grid(1,row,b));d.put(grid(8,row,cells(7.52,price,price instanceof Number?((Number)price).doubleValue()-7.52:null,"100","200")));
     d.put(grid(14,row,cells(notes,null,0,7.52)));
     return new JSONObject().put("sheets",new JSONArray().put(new JSONObject().put("properties",new JSONObject().put("sheetId",Sheet.TAB).put("title","Purchases")).put("data",d)));
   }
 }
 static JSONObject form(String status,String amount,String notes){return new JSONObject().put("purpose","Resale").put("status",status).put("price",amount).put("notes",notes);}
 static void check(boolean x){if(!x)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
   Fake api=new Fake();Sheet sheet=new Sheet(api);Sheet.Row before=sheet.read().get(0);
   api.row=19;
   Sheet.Row sold=sheet.save(before,form("Sold","20.00","=plain text")).get(0);
   check(sold.n==19&&sold.item().getLong("profit")==1248&&api.writes==1&&api.notes.equals("=plain text"));
   api.notes="Changed outside the app";
   try{sheet.save(sold,form("Listed","20.00","test"));throw new AssertionError();}catch(Exception ok){check(ok.getMessage().contains("changed")&&api.writes==1);}
   sold=sheet.read().get(0);
   try{sheet.save(sold,form("Sold","",""));throw new AssertionError();}catch(Exception ok){check(api.writes==1);}
   api.fail=true;
   try{sheet.save(sold,form("Sold","22.00","test"));throw new AssertionError();}catch(Exception ok){check(ok.getMessage().contains("could not be verified")&&api.writes==2);}
   System.out.println("Fixture verified: moved rows, four-cell whitelist, calculated readback, stale edits, price validation and uncertain write.");
 }
}
