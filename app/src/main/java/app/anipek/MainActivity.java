package app.anipek;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.*;
import android.view.View;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
    private WebView web;
    private final ExecutorService pool=Executors.newFixedThreadPool(3);
    private String pendingPick="",progressKey="";
    private static final String ORIGIN="app.anipek.local";
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        if(state!=null){pendingPick=state.getString("pick",""); progressKey=state.getString("progress","");}
        web=new WebView(this);
        web.setBackgroundColor(0xff08090d);setContentView(web);
        WebSettings w=web.getSettings();w.setJavaScriptEnabled(true);w.setDomStorageEnabled(true);
        w.setAllowFileAccess(false);w.setAllowContentAccess(false);w.setJavaScriptCanOpenWindowsAutomatically(false);
        w.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        WebView.setWebContentsDebuggingEnabled(false);
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest req){return true;}
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req){
                Uri u=req.getUrl();
                if(ORIGIN.equals(u.getHost()) && "https".equals(u.getScheme())){
                    String p=u.getPath(); if(p==null||p.contains(".."))return blocked();
                    if(p.equals("/"))p="/index.html";
                    String suffix=p.substring(p.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
                    String mime=suffix.equals("js")?"application/javascript":suffix.equals("html")?"text/html":suffix.equals("css")?"text/css":suffix.equals("json")?"application/json":suffix.equals("ttf")?"font/ttf":"image/"+suffix;
                    try{return new WebResourceResponse(mime,Arrays.asList("js","html","css","json").contains(suffix)?"UTF-8":null,getAssets().open(p.substring(1)));}catch(IOException ex){return blocked();}
                }
                String host=u.getHost();if(!req.isForMainFrame() && "https".equals(u.getScheme())&&("cdn.anipixcdn.co".equals(host)||"s4.anilist.co".equals(host)||"image.tmdb.org".equals(host))) return null;
                return blocked();
            }
        });
        web.addJavascriptInterface(new Bridge(),"AnipekNative"); if(Offline.pref(this).getBoolean("account",false))login();else enter();
    }
    private void enter(){web.loadUrl("https://"+ORIGIN+"/index.html");}
    private void login(){
        Intent i=getSystemService(KeyguardManager.class).createConfirmDeviceCredentialIntent("Anetivi","Sign in to this phone’s profile");
        if(i==null){android.widget.Toast.makeText(this,"Set up a screen lock first",1).show();if(web.getUrl()==null)finish();return;}
        startActivityForResult(i,9);
    }
    private WebResourceResponse blocked(){return new WebResourceResponse("text/plain","UTF-8",404,"Not found",Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));}
    void call(String func,Object...args){
        StringBuilder js=new StringBuilder("window.AnipekUI&&window.AnipekUI.").append(func).append("(");
        for(int i=0;i<args.length;i++){if(i>0)js.append(",");js.append(JSONObject.quote(String.valueOf(args[i])));}
        js.append(")");runOnUiThread(()->{if(!isDestroyed())web.evaluateJavascript(js.toString(),null);});
    }
    private final Firebase cloud=new Firebase(this);
    final class Bridge {
        @JavascriptInterface public String uid(){return Firebase.uid(MainActivity.this);}
        @JavascriptInterface public String email(){return Firebase.session(MainActivity.this).getString("email","");}
        @JavascriptInterface public void authenticate(String method,String email,String password){
            if("google".equals(method))runOnUiThread(()->cloud.google());
            else if(!"signInWithIdp".equals(method))cloud.auth(method,email,password);
        }
        @JavascriptInterface public void sync(String uid,String profile){cloud.sync(uid,profile);}
        @JavascriptInterface public String favourites(String initial){
            SharedPreferences f=getSharedPreferences(Firebase.scope(MainActivity.this,"library"),MODE_PRIVATE);
            if(!f.contains("ids"))f.edit().putString("ids",initial).apply();
            return f.getString("ids","[]");
        }
        @JavascriptInterface public void setFavourites(String json){
            getSharedPreferences(Firebase.scope(MainActivity.this,"library"),MODE_PRIVATE).edit().putString("ids",json).apply();
        }
        @JavascriptInterface public boolean signedIn(){return Offline.pref(MainActivity.this).getBoolean("account",false);}
        @JavascriptInterface public void signIn(){runOnUiThread(()->login());}
        @JavascriptInterface public void lock(){runOnUiThread(()->{web.loadUrl("about:blank");finishAndRemoveTask();});}
        @JavascriptInterface public boolean alerts(){return Offline.pref(MainActivity.this).getBoolean("alerts",false)&&getSystemService(NotificationManager.class).areNotificationsEnabled();}
        @JavascriptInterface public void configure(int quality,boolean alerts){
            Offline.pref(MainActivity.this).edit().putInt("quality",quality).putBoolean("alerts",alerts).apply();
            if(alerts&&android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0)
                runOnUiThread(()->requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},33));
        }
        @JavascriptInterface public String downloads(){return Offline.state(MainActivity.this);}
        @JavascriptInterface public void cancelDownload(){Offline.stop=true;}
        @JavascriptInterface public void deleteDownload(String id){
            if(Offline.file(MainActivity.this,id).delete())Offline.pref(MainActivity.this).edit().remove(id).apply();
        }
        @JavascriptInterface public void catalogue(final String token,final String kind,final String payload){
            if(token.length()>80||payload.length()>10000)return;
            pool.execute(()->{try{call("response",token,Catalogue.query(kind,new JSONObject(payload)).toString(),"");}
                catch(Exception e){call("response",token,"{}","Couldn’t reach the catalogue. Check your connection and try again.");}});
        }
        @JavascriptInterface public void chooseVideo(final String token){
            runOnUiThread(()->{pendingPick=token;
                Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/*");
                try{startActivityForResult(i,7);}catch(ActivityNotFoundException e){call("picked",token,"","File picker unavailable");}});
        }
        @JavascriptInterface public void preload(String id,int episode){
            runOnUiThread(()->{if(!isDestroyed()&&!isFinishing())EpisodeResolver.preload(MainActivity.this,id,episode);});
        }
        @JavascriptInterface public void play(final String key,final String payload){
            if(payload.length()>220000||key.length()>400)return;
            runOnUiThread(()->{progressKey=key;Intent i=new Intent(MainActivity.this,PlayerActivity.class);
                i.putExtra("spec",payload);i.putExtra("key",key);startActivityForResult(i,8);});
        }
        @JavascriptInterface public String drainProgress(){
            android.content.SharedPreferences prefs=getSharedPreferences(Firebase.scope(MainActivity.this,"playback"),MODE_PRIVATE);
            JSONObject entries=new JSONObject();for(Map.Entry<String,?> v:prefs.getAll().entrySet()){
                try{entries.put(v.getKey(),new JSONObject(v.getValue().toString()));}catch(Exception ignored){}}
            return entries.toString();
        }
        @JavascriptInterface public void close(){runOnUiThread(()->finish());}
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(code==9){
            if(result==RESULT_OK){Offline.pref(this).edit().putBoolean("account",true).apply();if(web.getUrl()==null)enter();else call("played","");}
            else if(web.getUrl()==null)finish();
        }
        if(code==7){Uri u=data==null?null:data.getData();if(result==RESULT_OK&&u!=null){
            try{getContentResolver().takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION);call("picked",pendingPick,u.toString(),"");}
            catch(SecurityException e){call("picked",pendingPick,"","Couldn’t retain access to this file.");}
        }else call("picked",pendingPick,"",""); pendingPick="";}
        if(code==8)call("played",progressKey);
    }
    @Override public void onBackPressed(){web.evaluateJavascript("window.AnipekUI ? window.AnipekUI.back() : false",r->{if(!"true".equals(r))finish();});}
    @Override public void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);out.putString("pick",pendingPick);out.putString("progress",progressKey);}
    @Override protected void onDestroy(){EpisodeResolver.discard();pool.shutdownNow();super.onDestroy();}
}
