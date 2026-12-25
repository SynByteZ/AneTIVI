package app.anipek;
import android.app.*;
import android.content.*;
import org.json.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;

final class Offline {
 static final long MAX=20000000000L;
 static final ExecutorService worker=Executors.newSingleThreadExecutor();
 static volatile String current="",message="";
 static volatile boolean stop;
 static volatile long bytes;
 static File dir(Context c){File d=new File(c.getFilesDir(),"offline");d.mkdirs();return d;}
 static File file(Context c,String id){
   if(!id.matches("[a-f0-9-]{36}\\.(mp4|ts)"))throw new IllegalArgumentException();
   return new File(dir(c),id);
 }
 static SharedPreferences pref(Context c){return c.getSharedPreferences("offline",0);}
 static synchronized long used(Context c){
   long n=0; File[] list=dir(c).listFiles();
   if(list!=null)for(File f:list)if(f.getName().endsWith(".part")){if(current.isEmpty())f.delete();}else n+=f.length();
   return n;
 }
 static synchronized String state(Context c){
  try{
   JSONArray a=new JSONArray();
   for(String id:pref(c).getAll().keySet())if(id.contains(".")&&file(c,id).exists())
     a.put(new JSONObject(pref(c).getString(id,"{}")).put("id",id).put("size",file(c,id).length()));
   return new JSONObject().put("items",a).put("used",used(c)).put("bytes",bytes).put("title",current).put("message",message).toString();
  }catch(Exception e){return "{\"items\":[]}";}
 }
 static HttpURLConnection open(URL u, Map<String,String> headers)throws Exception{
  if(!"https".equals(u.getProtocol()))throw new IOException();
  HttpURLConnection h=(HttpURLConnection)u.openConnection();
  h.setConnectTimeout(9000);h.setReadTimeout(16000);
  for(String k:headers.keySet())if(Arrays.asList("Origin","User-Agent","Referer").contains(k))h.setRequestProperty(k,headers.get(k));
  if(h.getResponseCode()!=200){h.disconnect();throw new IOException();}
  return h;
 }
 static List<String> playlist(URL u,Map<String,String> headers)throws Exception{
  HttpURLConnection h=open(u,headers);
  try(BufferedReader in=new BufferedReader(new InputStreamReader(h.getInputStream(),"UTF-8"))){
   List<String> lines=new ArrayList<>();String s;int len=0;
   while((s=in.readLine())!=null){if((len+=s.length())>2000000)throw new IOException();if(!s.trim().isEmpty())lines.add(s.trim());}
   if(lines.isEmpty()||!lines.get(0).startsWith("#EXTM3U"))throw new IOException();
   return lines;
  }finally{h.disconnect();}
 }
 static List<URL> parts(URL u,Map<String,String> headers,int q)throws Exception{
  List<String> lines=playlist(u,headers);
  int best=Integer.MAX_VALUE;URL chosen=null;
  for(int i=0;i+1<lines.size();i++)if(lines.get(i).startsWith("#EXT-X-STREAM-INF:")){
   String s=lines.get(i); if(s.contains("AUDIO="))continue;
   Matcher m=Pattern.compile("RESOLUTION=[0-9]+x([0-9]+)").matcher(s);
   int height=m.find()?Integer.parseInt(m.group(1)):0;
   int rank=height>q?10000+height:q-height;
   if(rank<best){chosen=new URL(u,lines.get(i+1));best=rank;}
  }
  if(chosen!=null){u=chosen;lines=playlist(u,headers);}
  if(!lines.contains("#EXT-X-ENDLIST"))throw new IOException();
  List<URL> urls=new ArrayList<>();
  for(String s:lines){
   if(s.startsWith("#EXT-X-KEY")||s.startsWith("#EXT-X-MAP")||s.startsWith("#EXT-X-BYTERANGE")||s.startsWith("#EXT-X-STREAM-INF"))throw new IOException();
   if(!s.startsWith("#"))urls.add(new URL(u,s));
  }
  if(urls.isEmpty())throw new IOException();return urls;
 }
 static synchronized String start(Context ctx,String link,Map<String,String> headers,String title,String key){
  if(!current.isEmpty())return "A download is already running";
  Context c=ctx.getApplicationContext();
  long left=MAX-used(c);current=title;stop=false;bytes=0;message="";
  worker.execute(()->{
   File tmp=new File(dir(c),"video.part");
   try{
    URL u=new URL(link);boolean ts=u.getPath().toLowerCase(Locale.ROOT).endsWith(".m3u8");
    int q=pref(c).getInt("quality",720);
    List<URL> urls=ts?parts(u,headers,q):Collections.singletonList(u);
    try(OutputStream out=new BufferedOutputStream(new FileOutputStream(tmp))){
     byte[] buffer=new byte[65536];
     for(URL url:urls){
      if(stop)throw new IOException();
      HttpURLConnection h=open(url,headers);
      try(InputStream in=new BufferedInputStream(h.getInputStream())){
       long before=bytes,expected=h.getContentLengthLong();
       in.mark(16);byte[] magic=new byte[8];new DataInputStream(in).readFully(magic);in.reset();
       if(ts?magic[0]!=71:!"ftyp".equals(new String(magic,4,4,"US-ASCII")))throw new IOException();
       int n;while((n=in.read(buffer))!=-1){
        if(stop)throw new IOException();
        if(bytes+n>left){message="20 GB download limit reached";throw new IOException();}
        out.write(buffer,0,n);bytes+=n;
       }
       if(expected>=0&&bytes-before!=expected)throw new IOException();
      }finally{h.disconnect();}
     }
    }
    String id=UUID.randomUUID().toString()+(ts?".ts":".mp4");
    if(stop||!tmp.renameTo(file(c,id)))throw new IOException();
    if(!pref(c).edit().putString(id,new JSONObject().put("title",title).put("key",key).put("at",System.currentTimeMillis()).toString()).commit()){file(c,id).delete();throw new IOException();}
    message="Download complete";
   }catch(Exception e){tmp.delete();if(message.isEmpty())message=stop?"Download cancelled":"Could not save this video. Check storage and connection. Only direct MP4 and clear TS playlists are supported.";}
   finally{
    synchronized(Offline.class){bytes=0;current="";}
    if(pref(c).getBoolean("alerts",false)&&!stop)try{
      NotificationManager m=c.getSystemService(NotificationManager.class);
      m.createNotificationChannel(new NotificationChannel("downloads","Downloads",3));
      m.notify(17,new Notification.Builder(c,"downloads").setSmallIcon(android.R.drawable.stat_sys_download_done).setContentTitle(title).setContentText(message).build());
    }catch(Exception ignored){}
   }
  });
  return "Download started • Keep Anetivi open";
 }
}
