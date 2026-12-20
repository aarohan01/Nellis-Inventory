package inventory.nellis.editor;
import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.*;
import com.google.android.gms.auth.api.identity.*;
import com.google.android.gms.common.api.Scope;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
    private WebView web;
    private final ExecutorService queue=Executors.newSingleThreadExecutor();
    private volatile String token;
    private Sheet.Row edit;
    private boolean authorizing;
    private boolean active;
    private boolean pageReady;
    private boolean refreshing;
    private boolean choosingFile;
    static final int AUTH=50;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        web=new WebView(this);
        WebSettings s=web.getSettings();s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setAllowUniversalAccessFromFileURLs(false);s.setAllowFileAccessFromFileURLs(false);s.setBlockNetworkLoads(true);
        web.setWebViewClient(new WebViewClient(){
            @Override public void onPageFinished(WebView v,String url){
                pageReady=true;
                refreshOnOpen();
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return true;}
        });
        web.addJavascriptInterface(new Host(),"NellisHost");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
    }
    void send(String kind,Object payload){
        runOnUiThread(()->{
            if(isDestroyed()||isFinishing())return;
            String json=payload instanceof String?JSONObject.quote((String)payload):String.valueOf(payload);
            web.evaluateJavascript("window.editorEvent("+JSONObject.quote(kind)+","+json+")",null);
        });
    }
    @Override protected void onStart(){
        super.onStart();
        active=true;
        refreshOnOpen();
    }
    @Override protected void onStop(){
        active=false;
        super.onStop();
    }
    boolean connected(){
        return getPreferences(MODE_PRIVATE).getBoolean("nellisPicked",false);
    }
    void refreshOnOpen(){
        if(active&&pageReady&&connected())authorize(false);
    }
    void authorize(boolean interactive){
        if(authorizing||refreshing)return;
        if(Sheet.ID.isEmpty()){send("refreshError","This build has no Sheet configured.");return;}
        authorizing=true;
        choosingFile=interactive&&!connected();
        AuthorizationRequest.Builder builder=AuthorizationRequest.builder()
          .setRequestedScopes(Collections.singletonList(new Scope(Sheet.SCOPE)))
          .setOptOutIncludingGrantedScopes(true);
        if(choosingFile) builder.setPrompt(AuthorizationRequest.Prompt.CONSENT)
          .addResourceParameter(AuthorizationRequest.ResourceParameter.PICKER_OAUTH_TRIGGER,"true")
          .addResourceParameter(AuthorizationRequest.ResourceParameter.PICKER_FILE_IDS,Sheet.ID)
          .addResourceParameter(AuthorizationRequest.ResourceParameter.PICKER_MIMETYPES,"application/vnd.google-apps.spreadsheet");
        Identity.getAuthorizationClient(this).authorize(builder.build())
          .addOnSuccessListener(r->{
            if(isDestroyed()||isFinishing())return;
            try{
                if(!r.hasResolution()){accepted(r);return;}
                if(!interactive||!active){authError();return;}
                startIntentSenderForResult(r.getPendingIntent().getIntentSender(),AUTH,null,0,0,0);
            }catch(Exception e){authError();}
        }).addOnFailureListener(e->authError());
    }
    void authError(){
        authorizing=false;
        send("refreshError","Google access needs attention. Tap Refresh Sheet or Connect Sheet to retry.");
    }
    void accepted(AuthorizationResult r){
        authorizing=false;
        String access=r.getAccessToken();
        if(access==null||access.isEmpty()||!Collections.singletonList(Sheet.SCOPE).equals(r.getGrantedScopes())){authError();return;}
        if(choosingFile){
            Bundle params=r.getTokenResponseParams();
            if(params==null||!Sheet.ID.equals(params.getString("picked_file_ids"))){authError();return;}
            getPreferences(MODE_PRIVATE).edit().putBoolean("nellisPicked",true).apply();
        }
        token=access;
        refreshing=true;
        queue.execute(()->{
            try{send("rows",json(new Sheet(this::request).read()));}
            catch(Exception e){send("refreshError",e.getMessage());}
            finally{runOnUiThread(()->refreshing=false);}
        });
    }
    @Override protected void onActivityResult(int req,int result,Intent data){
        super.onActivityResult(req,result,data);
        if(req!=AUTH)return;
        if(result!=RESULT_OK||data==null){authError();return;}
        try{accepted(Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(data));}
        catch(Exception e){authError();}
    }
    static JSONArray json(List<Sheet.Row> rows)throws Exception{
        JSONArray out=new JSONArray();for(Sheet.Row row:rows)out.put(row.item());return out;
    }
    JSONObject request(String path,JSONObject body)throws Exception{
        String access=token;
        if(access==null)throw new Exception("Connect the authorized Google account.");
        HttpURLConnection c=(HttpURLConnection)new URL("https://sheets.googleapis.com/v4/spreadsheets/"+Sheet.ID+path).openConnection();
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(12000);c.setReadTimeout(16000);
        c.setRequestProperty("Authorization","Bearer "+access);
        try{
            if(body!=null){
                byte[] bytes=body.toString().getBytes(StandardCharsets.UTF_8);
                c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");c.setFixedLengthStreamingMode(bytes.length);
                try(OutputStream out=c.getOutputStream()){out.write(bytes);}
            }
            int code=c.getResponseCode();
            if(code==401){token=null;throw new Exception("Google authorization expired. Tap Connect again.");}
            if(code==403||code==404)throw new Exception("Check the Sheet account and Google Cloud setup.");
            if(code<200||code>=300)throw new Exception("Google Sheets returned an error. Refresh and try again.");
            try(InputStream in=c.getInputStream();ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
                byte[] b=new byte[8192];int n;
                while((n=in.read(b))!=-1){if(bytes.size()+n>6000000)throw new IOException();bytes.write(b,0,n);}
                return new JSONObject(new String(bytes.toByteArray(),StandardCharsets.UTF_8));
            }
        }catch(IOException e){throw new Exception("Could not reach Google Sheets.");}
        finally{c.disconnect();}
    }
    public final class Host {
        @JavascriptInterface public void connect(){runOnUiThread(()->authorize(true));}
        @JavascriptInterface public void sheet(){runOnUiThread(()->{
            if(Sheet.ID.isEmpty()){send("error","This build has no Sheet configured.");return;}
            try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://docs.google.com/spreadsheets/d/"+Sheet.ID+"/edit#gid="+Sheet.TAB)));}
            catch(ActivityNotFoundException e){send("error","No browser is available.");}
        });}
        @JavascriptInterface public void open(String key){queue.execute(()->{
            try{
                edit=Sheet.row(new Sheet(MainActivity.this::request).read(),key);
                send("edit",edit.item().put("notes",Sheet.str(edit.at(14))).put("purposes",edit.options(3)).put("statuses",edit.options(4)));
            }catch(Exception e){edit=null;send("error",e.getMessage());}
        });}
        @JavascriptInterface public void save(String key,String body){queue.execute(()->{
            try{
                if(edit==null||!edit.key().equals(key)||body.length()>25000)throw new Exception("Reopen this lot to edit it.");
                List<Sheet.Row> rows=new Sheet(MainActivity.this::request).save(edit,new JSONObject(body));
                edit=null;send("saved",json(rows));
            }catch(Exception e){edit=null;send("error",e.getMessage());}
        });}
    }
}
