package app.anipek;

import android.app.Activity;
import android.net.Uri;
import android.os.Handler;
import android.os.Message;
import android.os.Looper;
import android.view.*;
import android.widget.FrameLayout;
import android.webkit.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Keep one playback session per episode, isolated from the app JavaScript bridge. */
final class EpisodeResolver {
    interface Listener {
        void choices(JSONArray options, int index);
        void stream(Uri uri,Map<String,String> context);
        void unavailable(String reason);
        void embeddedPlayer();
    }
    // One short-lived, detached WebView. No selection script or playback until Play.
    private static WebView warm;
    private static String warmUrl;
    private static final Handler timer=new Handler(Looper.getMainLooper());
    private static final Runnable expire=EpisodeResolver::discard;
    static void discard(){
        timer.removeCallbacks(expire);
        WebView old=warm;warm=null;warmUrl=null;
        if(old!=null){old.stopLoading();timer.post(old::destroy);}
    }
    static void preload(Activity owner,String id,int episode){
        if(id==null||!id.matches("[a-zA-Z0-9_-]{1,180}")||episode<1||episode>100000){discard();return;}
        String address=Catalogue.ROOT+"/watch/"+id+"/ep-"+episode;
        if(address.equals(warmUrl))return;
        discard();
        try{
            warmUrl=address;
            warm=new WebView(new android.content.MutableContextWrapper(owner.getApplicationContext()));
            configure(warm,true);
            warm.setWebViewClient(new WebViewClient(){
                @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest req){
                    return req.isForMainFrame()||!"https".equals(req.getUrl().getScheme());
                }
                @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest req){
                    return skip(req);
                }
                @Override public void onReceivedError(WebView v,WebResourceRequest req,WebResourceError e){
                    if(v==warm&&req.isForMainFrame())discard();
                }
                @Override public void onReceivedHttpError(WebView v,WebResourceRequest req,WebResourceResponse r){
                    if(v==warm&&req.isForMainFrame())discard();
                }
            });
            warm.loadUrl(address);
            timer.postDelayed(expire,45000);
        }catch(RuntimeException e){discard();}
    }
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Listener listener;
    private final String url;
    private WebView page;
    private String script;
    private boolean decided, finished, polling, embedded, handedOff, usingFrame;
    private final FrameLayout stage;
    private final Runnable offerFrame=()->{
        if(!finished&&!handedOff)showFrame();
    };
    private volatile boolean selecting;
    private Uri playlist;
    private String agent;
    private final Map<String,String> context=new HashMap<>();

    EpisodeResolver(Activity owner, FrameLayout stage, String id, int episode, JSONObject requested, Listener callback) {
        listener=callback;this.stage=stage;
        if (!id.matches("[a-zA-Z0-9_-]{1,180}") || episode<1 || episode>100000) throw new IllegalArgumentException();
        url=Catalogue.ROOT+"/watch/"+id+"/ep-"+episode;
        try(InputStream input=owner.getAssets().open("episode.js");
            BufferedReader reader=new BufferedReader(new InputStreamReader(input,StandardCharsets.UTF_8))){
            StringBuilder body=new StringBuilder();
            String line;
            while((line=reader.readLine())!=null)body.append(line).append('\n');
            script=body+"("+(requested==null?"null":requested.toString())+")";
        }catch(IOException e){throw new IllegalStateException(e);}
        boolean reused=url.equals(warmUrl)&&warm!=null&&(warm.getUrl()==null||url.equals(warm.getUrl()));
        if(reused){
            timer.removeCallbacks(expire);page=warm;warm=null;warmUrl=null;
            if(page.getContext() instanceof android.content.MutableContextWrapper)((android.content.MutableContextWrapper)page.getContext()).setBaseContext(owner);
        }else{discard();page=new WebView(owner);}
        page.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        page.setAlpha(0f);
        page.setEnabled(false);
        page.setBackgroundColor(0xff000000);
        stage.addView(page,0,new FrameLayout.LayoutParams(-1,-1));
        configure(page,false);
        agent=page.getSettings().getUserAgentString();
        page.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest req){
                return req.isForMainFrame() || !"https".equals(req.getUrl().getScheme());
            }
            @Override public void onPageStarted(WebView w,String link,android.graphics.Bitmap image){
                if(!url.equals(link)){fail("This episode is unavailable.");return;}
                if(!polling){polling=true;handler.postDelayed(EpisodeResolver.this::read,110);}
            }
            @Override public void onReceivedError(WebView w,WebResourceRequest req,WebResourceError error){
                if(req.isForMainFrame())fail("Couldn’t reach the episode. Check your connection.");
            }
            @Override public void onReceivedHttpError(WebView w,WebResourceRequest req,WebResourceResponse response){
                if(req.isForMainFrame())fail("Episode service returned HTTP "+response.getStatusCode()+".");
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView w,WebResourceRequest req){
                Uri uri=req.getUrl();
                WebResourceResponse ignored=skip(req);
                if(ignored!=null)return ignored;
                if(selecting && !req.isForMainFrame() && "GET".equals(req.getMethod()) && safe(uri)
                    && uri.getPath().toLowerCase(Locale.ROOT).endsWith(".m3u8")){
                    Map<String,String> mediaContext=new HashMap<>();
                    for(Map.Entry<String,String> field:req.getRequestHeaders().entrySet()){
                        String name=field.getKey();
                        if(!"Referer".equalsIgnoreCase(name)&&!"Origin".equalsIgnoreCase(name))continue;
                        Uri ref=Uri.parse(field.getValue());
                        if(safe(ref)&&ref.getQuery()==null&&ref.getFragment()==null)
                            mediaContext.put(name,field.getValue());
                    }
                    handler.post(()->{
                        if(finished||!selecting||playlist!=null)return;
                        playlist=uri;context.putAll(mediaContext);
                        if(decided&&embedded)deliver(uri);
                    });
                }
                return null;
            }
        });
        if(reused){polling=true;handler.post(this::read);}
        else page.loadUrl(url);
        handler.postDelayed(()->{
            if(!handedOff&&!showFrame())fail(decided?"This server did not load a player.":"No episode servers responded.");
        },25000);
    }
    private static WebResourceResponse skip(WebResourceRequest req){
        Uri uri=req.getUrl();
                // Avoid loading the outer site's gallery and social widgets.
                String host=uri.getHost(),path=uri.getPath();
                if(!req.isForMainFrame() && path!=null && (
                    ("cdn.anipixcdn.co".equals(host) && (path.startsWith("/thumbnail/")||path.startsWith("/background/"))) ||
                    ("anikoto.cz".equals(host) && (path.equals("/anikoto/js/comment.js")||
                        path.equals("/anikoto/js/notifications-bell.js")||path.equals("/anikoto/js/friends.min.js"))) ||
                    ("cdn.jsdelivr.net".equals(host)&&path.startsWith("/npm/emoji-picker-element@")) ||
                    "platform-api.sharethis.com".equals(host))){
                    return new WebResourceResponse("text/plain","UTF-8",204,"No Content",Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));
                }
        return null;
    }
    private static void configure(WebView page,boolean preview){
        page.setWebChromeClient(new WebChromeClient(){
            @Override public boolean onCreateWindow(WebView view,boolean dialog,boolean gesture,Message result){return false;}
        });
        WebSettings settings=page.getSettings();

        settings.setAllowContentAccess(false);
        settings.setAllowFileAccess(false);
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setSupportMultipleWindows(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setMediaPlaybackRequiresUserGesture(preview);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
    }
    private static boolean safe(Uri uri){
        return "https".equals(uri.getScheme()) && uri.getUserInfo()==null && uri.getHost()!=null
            && uri.getHost().contains(".") && !uri.getHost().matches("[0-9.]+") && uri.getPath()!=null;
    }
    private void read(){
        if(finished)return;
        page.evaluateJavascript(script,value->{
            if(finished||handedOff)return;
            try{
                if(value!=null && value.startsWith("{")){
                    JSONObject state=new JSONObject(value);
                    if(!decided){
                        decided=true;

                        listener.choices(state.getJSONArray("options"),state.optInt("selected",-1));
                        if(state.optBoolean("missing")){fail(state.optString("server")+" is unavailable for "+state.optString("version")+". Choose another server.");return;}
                    }
                    selecting=!state.optBoolean("waiting");
                    if(!selecting){playlist=null;context.clear();handler.removeCallbacks(offerFrame);}
                    boolean available=selecting&&state.optBoolean("embedded");
                    if(available&&!embedded)handler.postDelayed(offerFrame,450);
                    embedded=available;
                    Uri src=Uri.parse(state.optString("src"));
                    if(safe(src)){deliver(src);return;}
                    if(embedded&&playlist!=null){deliver(playlist);return;}
                }
            }catch(JSONException ignored){}
            if(!finished&&!handedOff)handler.postDelayed(this::read,decided?85:145);
        });
    }
    private void deliver(Uri uri){
        if(finished||handedOff)return;
        handedOff=true;
        selecting=false;
        handler.removeCallbacksAndMessages(null);
        page.onPause();
        context.put("User-Agent",agent);
        listener.stream(uri,context);
    }
    boolean showFrame(){
        if(finished||!embedded)return false;
        if(usingFrame)return true;
        usingFrame=true;
        handedOff=true;
        selecting=false;
        handler.removeCallbacksAndMessages(null);
        page.setEnabled(true);
        page.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        page.setAlpha(1f);
        page.onResume();
        listener.embeddedPlayer();
        return true;
    }
    void pause(){if(!finished)page.onPause();}
    void resume(){if(!finished&&(!handedOff||usingFrame))page.onResume();}
    private void fail(String message){
        if(finished)return;
        close();listener.unavailable(message);
    }
    void close(){
        if(finished)return;
        finished=true;selecting=false;
        handler.removeCallbacksAndMessages(null);
        WebView old=page;
        page=null;
        stage.removeView(old);
        old.stopLoading();
        handler.post(old::destroy);
    }
}
