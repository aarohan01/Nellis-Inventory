package inventory.nellis.editor;
import org.json.*;
import java.time.*;
import java.util.*;
import java.net.URLEncoder;

final class Sheet {
    static final String ID=BuildConfig.NELLIS_SHEET_ID;
    static final String SCOPE="https://www.googleapis.com/auth/drive.file";
    static final int TAB=BuildConfig.NELLIS_PURCHASES_GID;
    static final int[] EDIT={3,4,9,14};
    static final String[] FIELDS={"purpose","status","price","notes"};
    interface Api { JSONObject call(String path, JSONObject body) throws Exception; }
    final Api api;
    Sheet(Api api){this.api=api;}
    static String enc(String x)throws Exception{return URLEncoder.encode(x,"UTF-8");}
    static String str(Object x){return x==null||x==JSONObject.NULL?"":String.valueOf(x);}
    static Object value(JSONObject c,String field){
        JSONObject d=c==null?null:c.optJSONObject(field);
        if(d==null)return null;
        return d.has("numberValue")?d.opt("numberValue"):d.opt("stringValue");
    }
    static long cents(Object o)throws Exception{
        if(!(o instanceof Number))throw new Exception("A calculated amount is missing in Sheets.");
        return Math.round(((Number)o).doubleValue()*100);
    }
    static JSONObject get(JSONArray a,int i){return a==null?null:a.optJSONObject(i);}
    static final class Row {
        int n; JSONObject[] c=new JSONObject[19];
        Object at(int i){return value(c[i],"effectiveValue");}
        String key(){return str(at(11))+":"+str(at(12));}
        JSONObject item()throws Exception{
            String purpose=str(at(3)),status=str(at(4));
            return new JSONObject().put("key",key()).put("name",str(at(2)))
              .put("date",LocalDate.of(1899,12,30).plusDays(((Number)at(1)).longValue()).toString())
              .put("purpose",purpose.isEmpty()?"Unclassified":purpose).put("status",status.isEmpty()?"Unknown":status)
              .put("paid",cents(at(8))).put("sold",at(9) instanceof Number?cents(at(9)):JSONObject.NULL)
              .put("profit",at(10) instanceof Number?cents(at(10)):JSONObject.NULL)
              .put("refund",cents(at(16))).put("cost",cents(at(17))).put("image",str(at(15)));
        }
        JSONArray options(int col)throws Exception{
            JSONObject d=c[col]==null?null:c[col].optJSONObject("dataValidation");
            JSONObject rule=d==null?null:d.optJSONObject("condition");
            if(rule==null||!"ONE_OF_LIST".equals(rule.optString("type")))throw new Exception("The Sheet dropdown is missing.");
            JSONArray set=new JSONArray(),values=rule.getJSONArray("values");
            for(int i=0;i<values.length();i++)set.put(values.getJSONObject(i).getString("userEnteredValue"));
            return set;
        }
    }
    List<Row> read()throws Exception{
        String fields="sheets(properties(sheetId,title),data(startRow,startColumn,rowData(values(effectiveValue,userEnteredValue,dataValidation)))";
        fields+=")";
        String path="?fields="+enc(fields);
        for(String range:new String[]{"B7:E","I7:M","O7:R"})path+="&ranges="+enc("'Purchases'!"+range);
        JSONArray sheets=api.call(path,null).getJSONArray("sheets");
        TreeMap<Integer,Row> found=new TreeMap<>();
        boolean valid=false;
        for(int i=0;i<sheets.length();i++){
            JSONObject sheet=sheets.getJSONObject(i),p=sheet.getJSONObject("properties");
            if(p.optInt("sheetId")!=TAB||!"Purchases".equals(p.optString("title")))continue;
            valid=true;
            JSONArray grids=sheet.getJSONArray("data");
            for(int g=0;g<grids.length();g++){
                JSONObject d=grids.getJSONObject(g);JSONArray rr=d.optJSONArray("rowData");
                if(rr==null)continue;
                int c=d.optInt("startColumn");
                for(int j=0;j<rr.length();j++){
                    int n=d.optInt("startRow")+j+1;
                    Row row=found.get(n);
                    if(row==null){row=new Row();row.n=n;found.put(n,row);}
                    JSONArray vs=rr.getJSONObject(j).optJSONArray("values");
                    if(vs!=null)for(int k=0;k<vs.length()&&c+k<19;k++)row.c[c+k]=get(vs,k);
                }
            }
        }
        Row head=found.get(7);
        if(!valid||head==null||!"Date paid".equals(head.at(1))||!"Purpose".equals(head.at(3))||!"Sale status".equals(head.at(4))||!"Sold price".equals(head.at(9))||!"Receipt #".equals(head.at(11))||!"Nellis lot #".equals(head.at(12))||!"Notes".equals(head.at(14)))throw new Exception("Purchases headers changed. Check the Sheet.");
        ArrayList<Row> rows=new ArrayList<>();Set<String> keys=new HashSet<>();
        for(Row row:found.values())if(row.n>=8&&row.at(1) instanceof Number){
            if(!row.key().matches("[0-9]{1,20}:[0-9]{1,20}")||!keys.add(row.key()))throw new Exception("A purchase identifier is missing or duplicated.");
            rows.add(row);
        }
        return rows;
    }
    static Row row(List<Row> rows,String key)throws Exception{
        for(Row row:rows)if(row.key().equals(key))return row;
        throw new Exception("That receipt and lot could not be found. Refresh the Sheet.");
    }
    static boolean contains(JSONArray a,String x){for(int i=0;i<a.length();i++)if(x.equals(a.optString(i)))return true;return false;}
    static String comparable(Row r,int i)throws Exception{
        return i==9&&r.at(i) instanceof Number?Long.toString(cents(r.at(i))):str(r.at(i));
    }
    static boolean matches(Row r,int i,Object x)throws Exception{
        return i==9&&x instanceof Long?r.at(i) instanceof Number&&cents(r.at(i))==(Long)x:str(r.at(i)).equals(str(x));
    }
    List<Row> save(Row baseline,JSONObject form)throws Exception{
        Row live=row(read(),baseline.key());
        for(int i:EDIT)if(!comparable(live,i).equals(comparable(baseline,i)))throw new Exception("This lot changed in Sheets. Reopen it before editing.");
        String purpose=form.getString("purpose"),status=form.getString("status"),price=form.getString("price").trim(),notes=form.getString("notes");
        if(!contains(live.options(3),purpose)||!contains(live.options(4),status))throw new Exception("Choose an option from the Sheet dropdown.");
        if(!price.isEmpty()&&!price.matches("[0-9]{1,8}(\\.[0-9]{1,2})?"))throw new Exception("Enter a nonnegative USD price with up to two decimals.");
        if("Sold".equals(status)&&price.isEmpty())throw new Exception("Enter a sale price for the sold item.");
        if(notes.length()>4000&&!notes.equals(str(live.at(14))))throw new Exception("Keep notes within 4,000 characters.");
        Object[] changes={purpose,status,price.isEmpty()?null:Math.round(Double.parseDouble(price)*100),notes.isEmpty()?null:notes};
        if(str(live.at(3)).isEmpty()&&purpose.equals("Unclassified"))changes[0]=null;
        if(str(live.at(4)).isEmpty()&&status.equals("Unknown"))changes[1]=null;
        JSONArray requests=new JSONArray();
        for(int j=0;j<EDIT.length;j++){
            int i=EDIT[j];Object x=changes[j];
            if(matches(live,i,x))continue;
            JSONObject existing=live.c[i]==null?null:live.c[i].optJSONObject("userEnteredValue");
            if(existing!=null&&existing.has("formulaValue"))throw new Exception("A Sheet formula occupies an editable cell.");
            JSONObject cell=new JSONObject();
            if(x!=null)cell.put("userEnteredValue",i==9?new JSONObject().put("numberValue",(Long)x/100d):new JSONObject().put("stringValue",x));
            JSONObject update=new JSONObject().put("start",new JSONObject().put("sheetId",TAB).put("rowIndex",live.n-1).put("columnIndex",i))
              .put("rows",new JSONArray().put(new JSONObject().put("values",new JSONArray().put(cell)))).put("fields","userEnteredValue");
            requests.put(new JSONObject().put("updateCells",update));
        }
        if(requests.length()==0)return read();
        try{
            JSONObject ack=api.call(":batchUpdate",new JSONObject().put("requests",requests));
            if(ack.getJSONArray("replies").length()!=requests.length())throw new Exception();
            List<Row> rows=read();
            Row verified=row(rows,baseline.key());
            for(int i=0;i<EDIT.length;i++)if(!matches(verified,EDIT[i],changes[i]))throw new Exception();
            return rows;
        }catch(Exception problem){
            throw new Exception("Save could not be verified. Refresh the Sheet before trying again.");
        }
    }
}
