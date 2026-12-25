package app.anipek;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.media3.common.*;
import androidx.media3.common.text.Cue;
import androidx.media3.common.text.CueGroup;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.exoplayer.source.MediaSource;
import org.json.*;
import java.util.*;

public final class PlayerActivity extends Activity implements Player.Listener, EpisodeResolver.Listener {
    private static final int ACCENT=0xffac80ff, WHITE=0xfff7f6f3, MUTED=0xffb9b9be;
    private final Handler main=new Handler(Looper.getMainLooper());
    private JSONObject spec;
    private JSONArray attached, choices=new JSONArray();
    private String key, customCC="";
    private int index=-1, local=-1;
    private long position, duration, savedAt;
    private boolean dragging, ended, failed, playing=true, active, prepared;
    private boolean embeddedMode;
    private boolean choosingQualityAutomatically=true;
    private EpisodeResolver lookup;
    private ExoPlayer player;
    private FrameLayout root, stage;
    private ScrollView panel;
    private LinearLayout column, rows;
    private int offset=-1;
    private boolean notesOpen=false;
    private android.content.SharedPreferences journal(){return getSharedPreferences(Firebase.scope(this,"journal"),MODE_PRIVATE);}
    private void compose(){
        EditText field=new EditText(this);
        field.setHint("Your thoughts on this episode");
        field.setMinLines(2);field.setMaxLines(6);
        field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(600)});
        field.setPadding(dp(22),dp(14),dp(22),dp(14));
        final long at=prepared?player.getCurrentPosition():-1;
        new AlertDialog.Builder(this).setTitle("Private note").setView(field).setNegativeButton("Cancel",null)
            .setPositiveButton("Save",(d,i)->{
                String text=field.getText().toString().trim();if(text.isEmpty())return;
                try{
                    JSONArray old=new JSONArray(journal().getString(key,"[]"));
                    JSONArray next=new JSONArray().put(new JSONObject().put("text",text).put("at",at));
                    for(int j=0;j<old.length();j++)next.put(old.get(j));
                    journal().edit().putString(key,next.toString()).apply();renderRows();
                }catch(JSONException ignored){}
            }).show();
    }
    private void noteList(){
        LinearLayout r=row();
        int score=journal().getInt("stars:"+key,0);
        for(int n=1;n<=5;n++){
            int value=n;
            Button star=button(n<=score?"★":"☆",v->{journal().edit().putInt("stars:"+key,value==score?0:value).apply();renderRows();});
            star.setContentDescription(n+" stars");star.setTextSize(22);star.setTextColor(n<=score?0xffffbb55:MUTED);
            add(r,star,0);
        }
        add(r,button("+ Note",v->compose()),76);rows.addView(r);
        TextView hint=label("Private to this device",12,MUTED);hint.setPadding(dp(6),0,0,dp(12));rows.addView(hint);
        try{
            JSONArray list=new JSONArray(journal().getString(key,"[]"));
            for(int j=0;j<list.length();j++){
                int ix=j;JSONObject note=list.getJSONObject(j);long stamp=note.optLong("at",-1);
                LinearLayout block=new LinearLayout(this);block.setOrientation(LinearLayout.VERTICAL);
                GradientDrawable bg=new GradientDrawable();bg.setCornerRadius(dp(16));bg.setColor(0xff141417);block.setBackground(bg);
                LinearLayout line=row();add(line,label("You",14,0xff8be1c6),0);
                if(stamp>=0)add(line,button(timestamp(stamp),v->{if(prepared&&player.isCurrentMediaItemSeekable())player.seekTo(stamp);}),68);
                add(line,button("Delete",v->new AlertDialog.Builder(this).setMessage("Delete this note?").setNegativeButton("Cancel",null).setPositiveButton("Delete",(d,k)->{list.remove(ix);journal().edit().putString(key,list.toString()).apply();renderRows();}).show()),64);
                block.addView(line);block.addView(label(note.optString("text"),15,WHITE));block.setPadding(dp(15),0,dp(10),dp(14));
                LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);params.bottomMargin=dp(10);rows.addView(block,params);
            }
        }catch(JSONException ignored){}
    }
    private SurfaceView picture;
    private LinearLayout top, bottom, transport, options;
    private TextView title; private ImageView logo; private Button heart;
    private Button settings;
    private TextView status, time, subtitles, sourceLabel;
    private SeekBar seek;
    private Button toggle, version, server, quality, cc, rotate;
    private VideoSize size=VideoSize.UNKNOWN;

    private final Runnable deadline=()->{
        if(prepared||embeddedMode||failed||local>=0)return;
        if(lookup!=null&&lookup.showFrame())return;
        player.stop();
        unavailable("Connection timed out. Select another server or retry.");
    };
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private TextView label(String text,int font,int color){
        TextView t=new TextView(this);
        t.setTextSize(font); t.setTextColor(color); t.setText(text);
        t.setGravity(Gravity.CENTER_VERTICAL);
        return t;
    }
    private Button button(String text, View.OnClickListener click){
        Button b=new Button(this);
        b.setAllCaps(false); b.setTextSize(13); b.setTextColor(WHITE);
        b.setText(text); b.setMinWidth(0); b.setMinimumWidth(0);
        b.setPadding(dp(5),0,dp(5),0);
        b.setSingleLine(true);
        b.setBackgroundColor(0);
        b.setOnClickListener(v->{showControls(); click.onClick(v);});
        return b;
    }
    private LinearLayout row(){
        LinearLayout r=new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }
    private void add(LinearLayout r, View v, int width){
        r.addView(v,new LinearLayout.LayoutParams(dp(width),dp(46),width==0?1:0));
    }
    private FrameLayout.LayoutParams layout(int w,int h,int gravity){
        return new FrameLayout.LayoutParams(w,h,gravity);
    }
    private void controls(){
        root=new FrameLayout(this);
        root.setBackgroundColor(0xff0d0c12);
        setContentView(root);
        stage=new FrameLayout(this);
        stage.setBackgroundColor(0xff000000);
        root.addView(stage);
        picture=new SurfaceView(this);
        stage.addView(picture,layout(-1,-1,Gravity.CENTER));
        stage.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->fit());
        stage.setOnClickListener(v->{
            if(top.isShown()&&prepared&&!failed)hideControls();else showControls();
        });
        subtitles=label("",18,WHITE);
        subtitles.setGravity(Gravity.CENTER);subtitles.setTypeface(Typeface.DEFAULT_BOLD);
        subtitles.setShadowLayer(5,1,2,0xff000000);
        subtitles.setPadding(dp(10),0,dp(10),dp(16));
        stage.addView(subtitles,layout(-1,-2,Gravity.BOTTOM));
        status=label("Loading…",15,WHITE);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(20),dp(10),dp(20),dp(10));
        stage.addView(status,layout(-1,-2,Gravity.CENTER));
        top=row();top.setBackgroundColor(0xff06070b);
        add(top,button("‹ Back",v->finish()),68);
        title=label(spec.optString("title"),16,WHITE);
        title.setMaxLines(2);title.setTypeface(Typeface.DEFAULT);add(top,title,0);
        logo=new ImageView(this);
        logo.setImageResource(getResources().getIdentifier("brand","drawable",getPackageName()));
        logo.setContentDescription("AneTIVI");
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setPadding(dp(4),0,dp(12),0);
        add(top,logo,80);
        heart=button("♡",v->favourite(true));
        heart.setTextSize(25);add(top,heart,48);favourite(false);
        settings=button("Settings",v->playbackSettings());
        settings.setTextColor(ACCENT);
        add(top,settings,84);
        root.addView(top,layout(-1,dp(54),Gravity.TOP));

        bottom=new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setBackgroundColor(0xff0d0c12);
        bottom.setPadding(dp(10),dp(5),dp(10),dp(5));
        transport=row();
        toggle=button("Play",v->togglePlayback());
        toggle.setTextColor(WHITE);
        add(transport,toggle,60);
        add(transport,button("−10s",v->jump(-10000)),48);
        add(transport,button("+10s",v->jump(10000)),48);
        time=label("0:00 / –:––",12,MUTED);time.setGravity(Gravity.CENTER);add(transport,time,0);
        rotate=button("Full",v->setRequestedOrientation(landscape()?ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT:ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE));
        add(transport,rotate,48);
        seek=new SeekBar(this);
        seek.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        seek.setThumbTintList(android.content.res.ColorStateList.valueOf(WHITE));
        seek.setContentDescription("Playback position");
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar bar){dragging=true;main.removeCallbacks(hide);}
            public void onProgressChanged(SeekBar bar,int value,boolean user){
                if(user)time.setText(timestamp(value)+" / "+timestamp(duration));
            }
            public void onStopTrackingTouch(SeekBar bar){
                dragging=false;
                if(prepared){player.seekTo(bar.getProgress());ended=false;}
                showControls();
            }
        });
        bottom.addView(seek,new LinearLayout.LayoutParams(-1,dp(30)));
        bottom.addView(transport);
        sourceLabel=label("Finding servers…",13,MUTED);
        sourceLabel.setPadding(dp(9),0,0,0);
        bottom.addView(sourceLabel,new LinearLayout.LayoutParams(-1,dp(32)));
        options=row();
        version=button("Sub / Dub",v->versions());
        server=button("Server",v->servers(null));
        quality=button("Quality",v->tracks(C.TRACK_TYPE_VIDEO));
        cc=button("Subtitles",v->tracks(C.TRACK_TYPE_TEXT));
        for(Button b:new Button[]{version,server,quality,cc}){
            GradientDrawable shape=new GradientDrawable();
            shape.setCornerRadius(dp(10));shape.setColor(0xff131316);shape.setStroke(dp(1),0xff252529);
            b.setBackground(shape);
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(42),1);
            p.setMargins(dp(2),0,dp(2),0);
            options.addView(b,p);
        }
        bottom.addView(options);
        panel=new ScrollView(this);
        column=new LinearLayout(this);column.setOrientation(LinearLayout.VERTICAL);
        rows=new LinearLayout(this);rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(dp(14),0,dp(14),dp(28));
        column.addView(rows);
        panel.addView(column);
        root.addView(panel);
        root.addView(bottom,layout(-1,-2,Gravity.BOTTOM));
        arrange();
    }
    private boolean landscape(){return getResources().getConfiguration().orientation==Configuration.ORIENTATION_LANDSCAPE;}
    private void favourite(boolean toggle){
        String id=key.split(":")[0];
        android.content.SharedPreferences f=getSharedPreferences(Firebase.scope(this,"library"),MODE_PRIVATE);
        try{
            JSONArray ids=new JSONArray(f.getString("ids","[]"));
            boolean saved=false;
            for(int i=0;i<ids.length();i++)if(id.equals(ids.optString(i))){saved=true;break;}
            if(toggle){
                JSONArray next=new JSONArray();
                if(!saved)next.put(id);
                for(int i=0;i<ids.length();i++)if(!id.equals(ids.optString(i)))next.put(ids.optString(i));
                f.edit().putString("ids",next.toString()).apply();saved=!saved;
                Toast.makeText(this,saved?"Added to favourites":"Removed from favourites",Toast.LENGTH_SHORT).show();
            }
            heart.setText(saved?"♥":"♡");heart.setTextColor(saved?0xffff5083:WHITE);
            heart.setContentDescription(saved?"Remove from favourites":"Add to favourites");
        }catch(JSONException ignored){}
    }
    private void playbackSettings(){
        Menu m=new Menu();
        m.add("Sub / Dub & audio",false,()->versions());
        m.add("Server",false,()->servers(null));
        m.add("Quality",false,()->tracks(C.TRACK_TYPE_VIDEO));
        m.add("Subtitles",false,()->tracks(C.TRACK_TYPE_TEXT));
        m.show("Playback settings");
    }
    private GradientDrawable shade(boolean upper){
        return new GradientDrawable(upper?GradientDrawable.Orientation.TOP_BOTTOM:GradientDrawable.Orientation.BOTTOM_TOP,
            new int[]{0xd9000000,0x88000000,0x00000000});
    }
    private void compact(boolean wide){
        ((ViewGroup)seek.getParent()).removeView(seek);
        ((ViewGroup)sourceLabel.getParent()).removeView(sourceLabel);
        settings.setVisibility(wide?View.VISIBLE:View.GONE);
        logo.setVisibility(wide?View.GONE:View.VISIBLE);
        options.setVisibility(wide?View.GONE:View.VISIBLE);
        title.setMaxLines(wide?1:2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setTextSize(wide?14:15);
        sourceLabel.setSingleLine(true);
        sourceLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        sourceLabel.setTextSize(wide?12:13);
        time.setTextColor(wide?WHITE:MUTED);
        if(wide){
            top.setBackground(shade(true));bottom.setBackground(shade(false));
            top.setLayoutParams(layout(-1,dp(68),Gravity.TOP));
            top.setPadding(dp(6),0,dp(6),dp(18));
            bottom.setPadding(dp(10),dp(18),dp(10),dp(4));
            int width=getResources().getConfiguration().screenWidthDp;
            if(width<620)sourceLabel.setVisibility(View.GONE);
            else sourceLabel.setVisibility(View.VISIBLE);
            top.addView(sourceLabel,2,new LinearLayout.LayoutParams(dp(195),dp(46)));
            transport.addView(seek,3,new LinearLayout.LayoutParams(0,dp(46),1));
            time.setLayoutParams(new LinearLayout.LayoutParams(dp(106),dp(46)));
        }else{
            top.setBackground(shade(true));
            GradientDrawable glass=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xee26262b,0xef101014});
            glass.setCornerRadius(dp(20));glass.setStroke(dp(1),0x33ffffff);bottom.setBackground(glass);
            top.setLayoutParams(layout(-1,dp(54),Gravity.TOP));
            top.setPadding(0,0,0,0);
            bottom.setPadding(dp(10),dp(5),dp(10),dp(5));
            bottom.addView(seek,0,new LinearLayout.LayoutParams(-1,dp(30)));
            sourceLabel.setVisibility(View.VISIBLE);
            bottom.addView(sourceLabel,2,new LinearLayout.LayoutParams(-1,dp(32)));
            time.setLayoutParams(new LinearLayout.LayoutParams(0,dp(46),1));
        }
    }
    private void arrange(){
        boolean wide=landscape();
        compact(wide);
        root.setSystemUiVisibility(wide?5894:0);
        rotate.setText(wide?"Exit":"Full");
        FrameLayout.LayoutParams frame=layout(-1,-1,Gravity.CENTER);
        ((ViewGroup)bottom.getParent()).removeView(bottom);
        panel.setVisibility(wide?View.GONE:View.VISIBLE);
        if(wide){
            GradientDrawable glass=new GradientDrawable();glass.setColor(0x99232328);glass.setCornerRadius(dp(18));
            glass.setStroke(dp(1),0x44ffffff);bottom.setBackground(glass);
            bottom.setPadding(dp(9),dp(2),dp(9),dp(2));
            FrameLayout.LayoutParams bar=layout(-1,-2,Gravity.BOTTOM);
            bar.setMargins(dp(20),0,dp(20),dp(14));root.addView(bottom,bar);
        }else{
            LinearLayout.LayoutParams transportBox=new LinearLayout.LayoutParams(-1,-2);
            transportBox.setMargins(dp(9),dp(4),dp(9),0);column.addView(bottom,0,transportBox);
            Configuration cfg=getResources().getConfiguration();
            int height=Math.min(cfg.screenWidthDp*9/16,Math.max(128,cfg.screenHeightDp/2-54));
            frame=layout(-1,dp(height),Gravity.TOP);
            frame.topMargin=embeddedMode?dp(54):0;
            if(!embeddedMode)frame.height+=dp(54);
            FrameLayout.LayoutParams below=layout(-1,-1,Gravity.TOP);
            below.topMargin=dp(54+height);
            panel.setLayoutParams(below);
            renderRows();
        }
        if(embeddedMode){
            top.setVisibility(wide?View.GONE:View.VISIBLE);
            bottom.setVisibility(wide?View.GONE:View.VISIBLE);
        }
        stage.setLayoutParams(frame);
        stage.setOutlineProvider(new ViewOutlineProvider(){public void getOutline(View v, android.graphics.Outline o){
            o.setRoundRect(0,0,v.getWidth(),v.getHeight(),landscape()?0:dp(20));
        }});stage.setClipToOutline(true);
        if(!embeddedMode)showControls();
    }
    private Button choice(String name,boolean on,View.OnClickListener action){
        Button b=button(name,action);
        GradientDrawable bg=new GradientDrawable();
        bg.setCornerRadius(dp(9));
        bg.setColor(on?ACCENT:0xff121215);
        bg.setStroke(dp(1),on?ACCENT:0xff27272b);
        b.setBackground(bg);b.setTextColor(on?0xffffffff:WHITE);
        b.setPadding(dp(12),0,dp(12),0);
        return b;
    }
    private void renderRows(){
        rows.removeAllViews();
        LinearLayout tabs=row();
        Button list=button("Episodes",v->{notesOpen=false;renderRows();}),notes=button("My notes",v->{notesOpen=true;renderRows();});
        list.setTextColor(notesOpen?MUTED:WHITE);notes.setTextColor(notesOpen?WHITE:MUTED);
        list.setTextSize(16);notes.setTextSize(16);
        add(tabs,list,0);add(tabs,notes,0);add(tabs,button("Download",v->download()),96);rows.addView(tabs);
        if(notesOpen){noteList();return;}
        for(String language:new String[]{"SUB","DUB"}){
            LinearLayout line=row();
            add(line,label(language,12,ACCENT),42);
            for(int i=0;i<choices.length();i++){
                JSONObject source=choices.optJSONObject(i);
                if(!language.equals(source.optString("version")))continue;
                final int ix=i;
                Button select=choice(source.optString("server"),local<0&&index==i,v->{
                    if(index==ix&&local<0&&!failed)return;
                    local=-1;index=ix;playing=true;panel.scrollTo(0,0);load();
                });
                LinearLayout.LayoutParams item=new LinearLayout.LayoutParams(-2,dp(38));
                item.rightMargin=dp(6);line.addView(select,item);
            }
            if(line.getChildCount()>1){
                HorizontalScrollView scroll=new HorizontalScrollView(this);
                scroll.setHorizontalScrollBarEnabled(false);
                scroll.addView(line);rows.addView(scroll);
            }
        }
        int ep=spec.optInt("episode",1),count=Math.min(10000,spec.optInt("count",0));
        if(count<=0||attached.length()>0)return;
        if(offset<0)offset=(ep-1)/25*25;
        LinearLayout heading=row();
        TextView h=label("Episodes",18,WHITE);h.setTypeface(Typeface.DEFAULT_BOLD);add(heading,h,0);
        if(offset>0)add(heading,button("‹ Prev",v->{offset-=25;renderRows();}),64);
        if(offset+25<count)add(heading,button("Next ›",v->{offset+=25;renderRows();}),64);
        rows.addView(heading);
        for(int i=offset+1;i<=Math.min(count,offset+25);i++){
            final int target=i;
            Button item=choice("Episode "+i+(ep==i?"     •   Selected":""),ep==i,v->{
                if(target==spec.optInt("episode"))return;
                remember();prepared=false;
                String next=spec.optString("id")+":"+target;
                try{
                    String stored=getSharedPreferences(Firebase.scope(this,"playback"),MODE_PRIVATE).getString(next,"{}");
                    JSONObject resume=new JSONObject(stored);
                    position=resume.optBoolean("done")?0:resume.optLong("pos");
                    spec.put("episode",target).put("title",spec.optString("series")+" · Ep "+target);
                    key=next;title.setText(spec.optString("title"));
                    getIntent().putExtra("key",key).putExtra("spec",spec.toString());
                    String lang=selected()==null?"":selected().optString("version");
                    choices=new JSONArray();index=-1;local=-1;
                    if(!lang.isEmpty()){
                        choices.put(new JSONObject().put("server","Vidstream-1").put("version",lang));index=0;
                    }
                    savedAt=0;duration=0;playing=true;panel.scrollTo(0,0);load();
                }catch(JSONException ignored){Toast.makeText(this,"Could not open episode",Toast.LENGTH_SHORT).show();}
            });
            item.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(46));lp.bottomMargin=dp(7);
            rows.addView(item,lp);
        }
    }
    private void fit(){
        if(size.width<=0||size.height<=0||stage.getWidth()==0)return;
        double width=size.width*size.pixelWidthHeightRatio;
        double scale=Math.min(stage.getWidth()/width,stage.getHeight()/(double)size.height);
        int w=(int)(width*scale),h=(int)(size.height*scale);
        if(w!=picture.getWidth()||h!=picture.getHeight())picture.setLayoutParams(layout(w,h,Gravity.CENTER));
    }
    private final Runnable hide=()->{if(prepared&&player.isPlaying()&&!dragging&&landscape())hideControls();};
    private void showControls(){
        top.setVisibility(View.VISIBLE);bottom.setVisibility(View.VISIBLE);
        subtitles.setPadding(dp(10),0,dp(10),dp(landscape()?64:16));
        main.removeCallbacks(hide);main.postDelayed(hide,2200);
    }
    private void hideControls(){
        if(!landscape())return;
        subtitles.setPadding(dp(10),0,dp(10),dp(16));
        top.setVisibility(View.GONE);bottom.setVisibility(View.GONE);
    }
    @Override public void onConfigurationChanged(Configuration config){super.onConfigurationChanged(config);arrange();}
    @Override public void onBackPressed(){
        if(landscape())setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
        else finish();
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        try{
            spec=new JSONObject(getIntent().getStringExtra("spec"));
            key=getIntent().getStringExtra("key");
            attached=spec.getJSONArray("sources");
            position=spec.optLong("resume");
            local=attached.length()>0?spec.optInt("initial",0):-1;
            if(state!=null){
                position=state.getLong("ms",position);
                playing=state.getBoolean("playing",true);
                local=state.getInt("local",local);
            }
        }catch(Exception bad){finish();return;}
        controls();
        androidx.media3.exoplayer.DefaultLoadControl buffer=new androidx.media3.exoplayer.DefaultLoadControl.Builder()
            .setBufferDurationsMs(30000,50000,850,3000).build();
        player=new ExoPlayer.Builder(this).setLoadControl(buffer).build();
        player.setVideoSurfaceView(picture);
        player.setAudioAttributes(AudioAttributes.DEFAULT,true);
        player.addListener(this);
        load();
    }
    private JSONObject selected(){
        return local>=0?attached.optJSONObject(local):choices.optJSONObject(index);
    }
    private String downloadUrl;
    private Map<String,String> requestHeaders;
    private void download(){
        if(downloadUrl==null||!downloadUrl.startsWith("https://")){
            Toast.makeText(this,"Downloads require a direct video stream.",Toast.LENGTH_SHORT).show();return;
        }
        Toast.makeText(this,Offline.start(this,downloadUrl,requestHeaders,spec.optString("title"),key),Toast.LENGTH_LONG).show();
    }
    private void load(){
        downloadUrl=null;
        if(lookup!=null){lookup.close();lookup=null;}
        embeddedMode=false;
        main.removeCallbacks(deadline);
        if(local<0){
            main.postDelayed(deadline,30000);
        }
        picture.setVisibility(View.VISIBLE);
        seek.setVisibility(View.VISIBLE);
        transport.setVisibility(View.VISIBLE);
        quality.setText("Quality");quality.setOnClickListener(v->tracks(C.TRACK_TYPE_VIDEO));
        cc.setText("Subtitles");cc.setOnClickListener(v->tracks(C.TRACK_TYPE_TEXT));
        arrange();
        choosingQualityAutomatically=true;
        remember();prepared=false;failed=false;ended=false;
        main.removeCallbacks(timeout);
        showControls();player.stop();player.clearMediaItems();
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon().clearOverrides().build());
        status.setVisibility(View.VISIBLE);
        status.setText("Connecting…");
        sourceLabel.setTextColor(MUTED);
        subtitles.setText("");customCC="";
        seek.setEnabled(false);seek.setProgress(0);time.setText("0:00 / –:––");toggle.setText("…");
        describe();
        if(local>=0){
            String uri=attached.optJSONObject(local).optString("uri");
            if(uri.startsWith("offline:")){
                java.io.File f=Offline.file(this,uri.substring(8));
                if(!f.exists()){unavailable("Download missing");return;}
                stream(Uri.fromFile(f),Collections.emptyMap());return;
            }
            if(!uri.startsWith("content://")&&!uri.startsWith("https://")){unavailable("Unsupported media source.");return;}
            stream(Uri.parse(uri),Collections.emptyMap());
        }else{
            try{
                lookup=new EpisodeResolver(this,stage,spec.optString("id"),spec.optInt("episode"),selected(),this);
            }catch(RuntimeException error){unavailable("Unable to load this episode.");}
        }
    }
    @Override public void choices(JSONArray rows,int selectedIndex){
        choices=rows;index=selectedIndex;describe();renderRows();
        if(selected()!=null)status.setText("Loading "+selected().optString("server")+"…");
    }
    private void describe(){
        JSONObject s=selected();
        if(s==null){sourceLabel.setText("Looking for available servers…");return;}
        String line=s.optString("version")+"   ·   "+s.optString("server");
        Format f=prepared?player.getVideoFormat():null;
        if(f!=null&&f.height>0)line+="   ·   "+f.height+"p";
        else if(local>=0)line+="   ·   "+s.optString("quality");
        sourceLabel.setText(line);
    }
    private final Runnable timeout=()->{
        if(player.getPlaybackState()==Player.STATE_BUFFERING||!prepared){
            remember();
            prepared=false;
            player.stop();
            unavailable("The server took too long. Retry or change server.");
        }
    };
    @Override public void embeddedPlayer(){
        main.removeCallbacks(timeout);
        main.removeCallbacks(deadline);
        main.removeCallbacks(hide);
        embeddedMode=true;
        // A server frame can play outside Media3. Preserve any previously measured position.
        try{
            android.content.SharedPreferences history=getSharedPreferences(Firebase.scope(this,"playback"),MODE_PRIVATE);
            JSONObject entry=new JSONObject(history.getString(key,"{}"));
            entry.put("at",System.currentTimeMillis()).put("embedded",true)
                 .put("series",spec.optString("series",spec.optString("title")));
            history.edit().putString(key,entry.toString()).apply();
        }catch(JSONException ignored){}
        prepared=false;
        failed=false;
        player.stop();
        player.clearMediaItems();
        picture.setVisibility(View.GONE);
        subtitles.setText("");
        status.setVisibility(View.GONE);
        seek.setVisibility(View.GONE);
        transport.setVisibility(View.GONE);
        quality.setText("Reload");
        quality.setOnClickListener(v->{load();});
        cc.setText("Full");
        cc.setOnClickListener(v->setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE));
        describe();
        sourceLabel.append("   ·   Tap video for controls");
        arrange();
        if(!active&&lookup!=null)lookup.pause();
    }
    @Override public void stream(Uri uri,Map<String,String> context){
        status.setText("Opening video…");
        downloadUrl=uri.toString();requestHeaders=new HashMap<>(context);
        MediaItem item=MediaItem.fromUri(uri);
        if(local>=0){
            player.setMediaItem(item,position);
        }else{
            // The master manifest, variants, captions and segments share the same HTTP configuration.
            DefaultHttpDataSource.Factory http=new DefaultHttpDataSource.Factory()
                .setConnectTimeoutMs(8500).setReadTimeoutMs(12000)
                .setDefaultRequestProperties(context).setUserAgent(context.get("User-Agent"));
            boolean hls=uri.getPath().toLowerCase(Locale.ROOT).endsWith(".m3u8");
            MediaSource source=hls?new HlsMediaSource.Factory(http).createMediaSource(item)
                :new ProgressiveMediaSource.Factory(http).createMediaSource(item);
            player.setMediaSource(source,position);
        }
        player.prepare();player.setPlayWhenReady(active&&playing);
        main.removeCallbacks(timeout);
        main.postDelayed(timeout,local<0&&lookup!=null?6500:22000);
    }
    @Override public void unavailable(String reason){
        main.removeCallbacks(timeout);
        if(!embeddedMode && lookup!=null && lookup.showFrame())return;
        main.removeCallbacks(deadline);
        if(lookup!=null){lookup.close();lookup=null;}
        if(embeddedMode){
            embeddedMode=false;
            picture.setVisibility(View.VISIBLE);
            transport.setVisibility(View.VISIBLE);
            arrange();
        }
        failed=true;prepared=false;
        status.setText(reason);status.setVisibility(View.VISIBLE);
        toggle.setText("Retry");seek.setEnabled(false);showControls();
        sourceLabel.setTextColor(ACCENT);
        if(selected()==null)sourceLabel.setText("No playable source found");
    }
    @Override public void onPlayerError(PlaybackException problem){
        remember();
        prepared=false;
        String info=problem.getErrorCodeName().replace("ERROR_CODE_","").replace('_',' ').toLowerCase(Locale.ROOT);
        for(Throwable cause=problem;cause!=null;cause=cause.getCause()){
            if(cause instanceof HttpDataSource.InvalidResponseCodeException){
                int code=((HttpDataSource.InvalidResponseCodeException)cause).responseCode;
                info="HTTP "+code;
                break;
            }
        }
        unavailable("Playback failed ("+info+"). Try a different server or version.");
    }
    @Override public void onPlaybackStateChanged(int state){
        if(embeddedMode)return;
        if(state==Player.STATE_READY){
            boolean initial=!prepared;
            main.removeCallbacks(deadline);
            if(lookup!=null){lookup.close();lookup=null;}
            prepared=true;failed=false;ended=false;
            main.removeCallbacks(timeout);
            status.setVisibility(View.GONE);
            duration=Math.max(0,player.getDuration());
            seek.setMax((int)Math.min(Integer.MAX_VALUE,duration));
            seek.setEnabled(duration>0&&player.isCurrentMediaItemSeekable());
            describe();update();
            if(initial||top.isShown())showControls();
        }else if(state==Player.STATE_BUFFERING){
            status.setText("Buffering…");status.setVisibility(View.VISIBLE);
            main.removeCallbacks(timeout);
            main.postDelayed(timeout,local<0&&lookup!=null?6500:22000);
        }else if(state==Player.STATE_ENDED){
            main.removeCallbacks(timeout);
            ended=true;playing=false;remember();showControls();toggle.setText("Replay");
        }
    }
    @Override public void onIsPlayingChanged(boolean now){
        if(now&&landscape()&&top.isShown()&&!dragging){
            main.removeCallbacks(hide);main.postDelayed(hide,2200);
        }
    }
    @Override public void onVideoSizeChanged(VideoSize video){size=video;fit();describe();}
    @Override public void onCues(CueGroup group){
        if(!customCC.isEmpty())return;
        StringBuilder lines=new StringBuilder();
        for(Cue cue:group.cues)if(cue.text!=null)lines.append(cue.text).append('\n');
        subtitles.setText(lines.toString().trim());
    }
    private void togglePlayback(){
        if(failed){playing=true;load();return;}
        if(!prepared)return;
        if(ended){player.seekTo(0);ended=false;playing=true;}
        else playing=!player.getPlayWhenReady();
        player.setPlayWhenReady(playing);update();
    }
    private void jump(int offset){
        if(!prepared || !player.isCurrentMediaItemSeekable())return;
        player.seekTo(Math.max(0,player.getCurrentPosition()+offset));ended=false;
    }
    private String timestamp(long ms){return String.format(Locale.US,"%d:%02d",ms/60000,ms/1000%60);}
    private void update(){
        if(!prepared)return;
        if(player.getDuration()>0 && duration!=player.getDuration()){
            duration=player.getDuration();
            seek.setMax((int)Math.min(Integer.MAX_VALUE,duration));
            seek.setEnabled(player.isCurrentMediaItemSeekable());
        }
        position=ended&&duration>0?duration:player.getCurrentPosition();
        if(!dragging){
            seek.setProgress((int)position);
            time.setText(timestamp(position)+" / "+timestamp(duration));
        }
        toggle.setText(ended?"Replay":player.getPlayWhenReady()?"Pause":"Play");
        if(!customCC.isEmpty()){
            JSONArray lines=spec.optJSONObject("captions").optJSONArray(customCC);
            String current="";
            for(int i=0;i<lines.length();i++){
                JSONArray cue=lines.optJSONArray(i);
                if(cue.optDouble(0)<=position/1000d&&position/1000d<cue.optDouble(1))current=cue.optString(2);
            }
            subtitles.setText(current);
        }
    }
    private void remember(){
        if(!prepared)return;
        update();
        if(position<250&&!ended)return;
        savedAt=System.currentTimeMillis();
        try{
            JSONObject p=new JSONObject().put("pos",position).put("duration",duration).put("done",ended).put("at",savedAt).put("series",spec.optString("series",spec.optString("title")));
            getSharedPreferences(Firebase.scope(this,"playback"),MODE_PRIVATE).edit().putString(key,p.toString()).apply();
        }catch(JSONException ignored){}
    }
    private final Runnable tick=new Runnable(){
        public void run(){
            update();
            if(prepared&&player.isPlaying()&&System.currentTimeMillis()-savedAt>4000)remember();
            if(active)main.postDelayed(this,300);
        }
    };
    @Override protected void onResume(){
        super.onResume();active=true;
        if(lookup!=null)lookup.resume();
        if(player!=null){player.setPlayWhenReady(playing&&!ended);main.post(tick);}
    }
    @Override protected void onPause(){
        active=false;main.removeCallbacks(tick);
        if(lookup!=null)lookup.pause();
        if(player!=null){remember();player.pause();}
        super.onPause();
    }
    @Override protected void onSaveInstanceState(Bundle state){
        remember();state.putLong("ms",position);state.putBoolean("playing",playing);
        state.putInt("local",local);super.onSaveInstanceState(state);
    }
    @Override protected void onDestroy(){
        if(lookup!=null)lookup.close();
        main.removeCallbacksAndMessages(null);
        if(player!=null){player.removeListener(this);player.release();}
        super.onDestroy();
    }
    private class Menu {
        final List<String> names=new ArrayList<>();
        final List<Runnable> actions=new ArrayList<>();
        int checked=-1;
        void add(String name,boolean selected,Runnable action){
            if(selected)checked=names.size();
            names.add(name);actions.add(action);
        }
        void show(String title){
            main.removeCallbacks(hide);
            if(names.isEmpty()){Toast.makeText(PlayerActivity.this,"No options available for this source",Toast.LENGTH_SHORT).show();return;}
            new AlertDialog.Builder(PlayerActivity.this).setTitle(title)
                .setSingleChoiceItems(names.toArray(new String[0]),checked,(dialog,i)->{
                    dialog.dismiss();showControls();actions.get(i).run();
                }).setOnDismissListener(dialog->{if(!embeddedMode)showControls();}).show();
        }
    }
    private void versions(){
        Menu menu=new Menu();
        Set<String> seen=new LinkedHashSet<>();
        for(JSONArray list:new JSONArray[]{choices,attached}){
            for(int i=0;i<list.length();i++){
                String label=list.optJSONObject(i).optString("version");
                if(seen.add(label))menu.add(label,selected()!=null&&label.equals(selected().optString("version")),()->selectLanguage(label));
            }
        }
        if(prepared)menu.add("Audio tracks",false,()->tracks(C.TRACK_TYPE_AUDIO));
        menu.show("Version & audio");
    }
    private void selectLanguage(String label){
        for(int i=0;i<choices.length();i++){
            JSONObject row=choices.optJSONObject(i);
            if(!label.equals(row.optString("version"))||!"Vidstream-1".equals(row.optString("server")))continue;
            if(local<0&&index==i&&(prepared||embeddedMode))return;
            local=-1;index=i;playing=true;load();return;
        }
        if(choices.length()>0)Toast.makeText(this,"Vidstream-1 unavailable for "+label+". Choose a server.",Toast.LENGTH_SHORT).show();
        servers(label);
    }
    private void servers(String filter){
        Menu menu=new Menu();
        Set<String> seen=new HashSet<>();
        for(JSONArray list:new JSONArray[]{choices,attached}){
            for(int i=0;i<list.length();i++){
                JSONObject s=list.optJSONObject(i);
                String type=s.optString("version"),name=type+" · "+s.optString("server");
                if(filter!=null&&!type.equals(filter))continue;
                if(!seen.add(name))continue;
                int id=i;
                menu.add(name,selected()!=null&&type.equals(selected().optString("version"))&&s.optString("server").equals(selected().optString("server")),()->{
                    if(list==attached)local=id;
                    else{local=-1;index=id;}
                    
                                playing=true;load();
                });
            }
        }
        if(spec.has("id")&&choices.length()==0)menu.add("Find online servers",false,()->{local=-1;load();});
        menu.show("Select server");
    }
    private void selectTrack(int type,TrackSelectionOverride override,boolean off,String caption){
        if(type==C.TRACK_TYPE_TEXT){customCC=caption;subtitles.setText("");}
        if(type==C.TRACK_TYPE_VIDEO)choosingQualityAutomatically=override==null;
        TrackSelectionParameters.Builder b=player.getTrackSelectionParameters().buildUpon()
            .clearOverridesOfType(type).setTrackTypeDisabled(type,off);
        if(override!=null)b.setOverrideForType(override);
        player.setTrackSelectionParameters(b.build());
    }
    private void tracks(int type){
        Menu menu=new Menu();
        boolean video=type==C.TRACK_TYPE_VIDEO,text=type==C.TRACK_TYPE_TEXT;
        if(video&&local>=0){
            JSONObject current=selected();
            for(int i=0;i<attached.length();i++){
                JSONObject s=attached.optJSONObject(i);
                if(!s.optString("version").equals(current.optString("version"))||!s.optString("server").equals(current.optString("server")))continue;
                int id=i;
                menu.add(s.optString("quality"),id==local,()->{if(id!=local){local=id;load();}});
            }
            if(menu.names.size()>1){menu.show("Quality");return;}
            menu=new Menu();
        }
        if(!prepared){Toast.makeText(this,"Tracks appear when the video loads",Toast.LENGTH_SHORT).show();return;}
        if(video)menu.add("Auto",choosingQualityAutomatically,()->selectTrack(type,null,false,""));
        if(text){
            menu.add("Off",customCC.isEmpty()&&!player.getCurrentTracks().isTypeSelected(C.TRACK_TYPE_TEXT),()->selectTrack(type,null,true,""));
            JSONObject captions=spec.optJSONObject("captions");
            if(captions!=null)for(Iterator<String> it=captions.keys();it.hasNext();){
                String name=it.next();
                menu.add(name,name.equals(customCC),()->selectTrack(type,null,true,name));
            }
        }
        for(Tracks.Group group:player.getCurrentTracks().getGroups()){
            if(group.getType()!=type)continue;
            for(int i=0;i<group.length;i++){
                if(!group.isTrackSupported(i))continue;
                Format format=group.getTrackFormat(i);
                String name=format.label;
                if(video&&format.height>0)name=format.height+"p";
                else if(format.language!=null&&!format.language.equals("und"))name=Locale.forLanguageTag(format.language).getDisplayLanguage();
                if(name==null||name.isEmpty())name="Track "+(i+1);
                TrackSelectionOverride choice=new TrackSelectionOverride(group.getMediaTrackGroup(),i);
                menu.add(name,group.isTrackSelected(i)&&(!video||!choosingQualityAutomatically),()->selectTrack(type,choice,false,""));
            }
        }
        menu.show(video?"Quality":text?"Subtitles":"Audio");
    }
}
