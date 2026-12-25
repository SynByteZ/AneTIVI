package app.anipek;
import android.content.*;
import android.os.*;
import android.credentials.*;
import android.security.keystore.*;
import android.util.Base64;
import java.net.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.json.*;

final class Firebase {
 static final String API="AIzaSyDQHBItGu9VlDXPO_Q6abtfJt9YJhbJ69M";
 static final String WEB="425755892129-h29ma24e9ghv2mgq1mnrjq68ib0h5he1.apps.googleusercontent.com";
 static final String AUTH="https://identitytoolkit.googleapis.com/v1/accounts:";
 static final String DOC="projects/hsbc-88bae/databases/default/documents";
 static final String FS="https://firestore.googleapis.com/v1/"+DOC;
 static final String RT="https://hsbc-88bae-default-rtdb.asia-southeast1.firebasedatabase.app/anetivi/";
 static final ExecutorService serial=Executors.newSingleThreadExecutor();
 static SharedPreferences session(Context c){return c.getSharedPreferences("firebaseSession",0);}
 static String uid(Context c){return session(c).getString("uid","");}
 static String scope(Context c,String prefix){String u=uid(c);return u.isEmpty()?prefix:prefix+"_"+u;}
 final MainActivity host;
 Firebase(MainActivity h){host=h;}
 static class Problem extends Exception {Problem(String message){super(message);}}
 static String request(String url,String method,String body,String bearer)throws Exception{
  HttpURLConnection h=(HttpURLConnection)new URL(url).openConnection();
  h.setInstanceFollowRedirects(false);h.setRequestMethod(method);
  h.setConnectTimeout(9500);h.setReadTimeout(14000);
  h.setRequestProperty("Content-Type",url.startsWith("https://securetoken.")?"application/x-www-form-urlencoded":"application/json");
  h.setRequestProperty("X-Android-Package","app.anipek");
  h.setRequestProperty("X-Android-Cert","05B79BE602C98B4A2742F9BAD85DB4B94A62A23B");
  if(bearer!=null)h.setRequestProperty("Authorization","Bearer "+bearer);
  try{
   if(body!=null){h.setDoOutput(true);try(OutputStream o=h.getOutputStream()){o.write(body.getBytes("UTF-8"));}}
   int code=h.getResponseCode();
   InputStream in=code<300?h.getInputStream():h.getErrorStream();
   StringBuilder s=new StringBuilder();
   if(in!=null)try(BufferedReader r=new BufferedReader(new InputStreamReader(in,"UTF-8"))){
    String l;while((l=r.readLine())!=null){s.append(l);if(s.length()>2300000)throw new IOException();}
   }
   String v=s.toString();
   if(code>=200&&code<300)return v;
   if(code==404&&url.startsWith(FS+"/")&&v.contains("NOT_FOUND"))return "{}";
   if(v.contains("EMAIL_EXISTS"))throw new Problem("Email already registered. Try signing in.");
   if(v.contains("WEAK_PASSWORD"))throw new Problem("Choose a stronger password.");
   if(v.contains("INVALID_LOGIN_CREDENTIALS")||v.contains("EMAIL_NOT_FOUND")||v.contains("INVALID_PASSWORD"))throw new Problem("Check your email and password.");
   if(code==429||v.contains("TOO_MANY"))throw new Problem("Too many attempts. Try again later.");
   if(url.startsWith(RT)||url.startsWith(FS))throw new Problem("Cloud sync failed. Your local data is saved.");
   throw new Problem("Authentication failed. Try signing in again.");
  }finally{h.disconnect();}
 }
 static String vault(String input,boolean seal)throws Exception{
  KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
  String alias="anetivi.session.v1";
  if(!store.containsAlias(alias)){
   KeyGenerator gen=KeyGenerator.getInstance("AES","AndroidKeyStore");
   gen.init(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
    .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build());gen.generateKey();
  }
  Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
  SecretKey key=(SecretKey)store.getKey(alias,null);
  if(seal){
   cipher.init(Cipher.ENCRYPT_MODE,key);
   return Base64.encodeToString(cipher.getIV(),2)+"."+Base64.encodeToString(cipher.doFinal(input.getBytes("UTF-8")),2);
  }
  String[] parts=input.split("\\.");
  cipher.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,Base64.decode(parts[0],2)));
  return new String(cipher.doFinal(Base64.decode(parts[1],2)),"UTF-8");
 }
 String token="";long until;
 String active="";
 String access(String id)throws Exception{
  if(id.isEmpty()||!id.equals(uid(host)))throw new Problem("Sign in again.");
  if(!active.equals(id)||System.currentTimeMillis()>=until){
   String refresh=vault(session(host).getString("refresh",""),false);
   JSONObject res=new JSONObject(request("https://securetoken.googleapis.com/v1/token?key="+API,"POST",
    "grant_type=refresh_token&refresh_token="+URLEncoder.encode(refresh,"UTF-8"),null));
   if(!id.equals(res.getString("user_id")))throw new IOException();
   token=res.getString("id_token");active=id;until=System.currentTimeMillis()+3200000;
   session(host).edit().putString("refresh",vault(res.getString("refresh_token"),true)).apply();
  }
  return token;
 }
 void auth(String op,String email,String pw){
  serial.execute(()->{
   try{
    if(op.equals("logout")){session(host).edit().clear().commit();token=active="";host.call("authenticated","");return;}
    JSONObject body=new JSONObject().put("returnSecureToken",true);
    if(op.equals("signInWithIdp")){
     body.put("requestUri","https://hsbc-88bae.firebaseapp.com").put("postBody","id_token="+URLEncoder.encode(pw,"UTF-8")+"&providerId=google.com");
    }else if(op.equals("sendOobCode"))body.put("requestType","PASSWORD_RESET").put("email",email);
    else if(op.equals("signInWithPassword")||op.equals("signUp"))body.put("email",email).put("password",pw);
    else return;
    JSONObject res=new JSONObject(request(AUTH+op+"?key="+API,"POST",body.toString(),null));
    if(op.equals("sendOobCode")){host.call("authMessage","Check your inbox for a password reset link.");return;}
    if(res.optBoolean("needConfirmation"))throw new Problem("Sign in with the original account provider.");
    String id=res.getString("localId");
    if(!id.matches("[A-Za-z0-9_-]{1,128}"))throw new IOException();
    token=res.getString("idToken");active=id;until=System.currentTimeMillis()+3200000;
    session(host).edit().putString("refresh",vault(res.getString("refreshToken"),true)).putString("uid",id).putString("email",res.optString("email",email)).commit();
    host.call("authenticated",id);
   }catch(Exception e){host.call("authMessage",e instanceof Problem?e.getMessage():"Could not sign in. Check your connection and retry.");}
  });
 }
 void google(){
  if(Build.VERSION.SDK_INT<34){host.call("authMessage","Google sign-in requires Android 14 or later. Use email on this device.");return;}
  try{Google.start(this);}catch(Exception e){host.call("authMessage","Google sign-in unavailable. Try email.");}
 }
 static class Google {
  static void start(Firebase f){
   String prefix="com.google.android.libraries.identity.googleid.";
   Bundle b=new Bundle();
   b.putString(prefix+"BUNDLE_KEY_SERVER_CLIENT_ID",WEB);
   b.putBoolean(prefix+"BUNDLE_KEY_FILTER_BY_AUTHORIZED_ACCOUNTS",false);
   b.putBoolean(prefix+"BUNDLE_KEY_AUTO_SELECT_ENABLED",false);
   b.putBoolean(prefix+"BUNDLE_KEY_REQUEST_VERIFIED_PHONE_NUMBER",false);
   CredentialOption option=new CredentialOption.Builder(prefix+"TYPE_GOOGLE_ID_TOKEN_CREDENTIAL",b,new Bundle(b)).build();
   GetCredentialRequest r=new GetCredentialRequest.Builder(new Bundle()).addCredentialOption(option).build();
   f.host.getSystemService(CredentialManager.class).getCredential(f.host,r,null,f.host.getMainExecutor(),new OutcomeReceiver<GetCredentialResponse,GetCredentialException>(){
    public void onResult(GetCredentialResponse response){
     String id=response.getCredential().getData().getString(prefix+"BUNDLE_KEY_ID_TOKEN");
     if(id==null)f.host.call("authMessage","No Google credential returned.");else f.auth("signInWithIdp","",id);
    }
    public void onError(GetCredentialException e){f.host.call("authMessage","Google sign-in was cancelled or unavailable. Check your Google account and Play services.");}
   });
  }
 }
 void sync(String id,String local){
  serial.execute(()->{
   try{
    String bearer=access(id);
    String path="/anetivi/"+id;
    JSONObject doc=new JSONObject(request(FS+path,"GET",null,bearer));
    JSONObject library=new JSONObject(local);
    if(doc.has("fields")){
     JSONObject existing=new JSONObject(doc.getJSONObject("fields").getJSONObject("library").getString("stringValue"));
     if(existing.optLong("at")>=library.optLong("at"))library=existing;
    }
    if(library.toString().equals(local)){
     JSONObject fields=new JSONObject().put("library",new JSONObject().put("stringValue",local));
     JSONObject pre=doc.has("updateTime")?new JSONObject().put("updateTime",doc.getString("updateTime")):new JSONObject().put("exists",false);
     JSONObject write=new JSONObject().put("currentDocument",pre).put("update",new JSONObject().put("name",DOC+path).put("fields",fields));
     request(FS+":commit","POST",new JSONObject().put("writes",new JSONArray().put(write)).toString(),bearer);
    }
    host.call("cloudProfile",id,library.toString());
    String url=RT+id+".json?auth="+URLEncoder.encode(bearer,"UTF-8");
    String raw=request(url,"GET",null,null);
    JSONObject remote=raw.equals("null")?new JSONObject():new JSONObject((String)new JSONTokener(raw).nextValue());
    SharedPreferences progress=host.getSharedPreferences("playback_"+id,0);
    SharedPreferences.Editor edits=progress.edit();
    JSONObject merged=new JSONObject();
    for(Map.Entry<String,?> item:progress.getAll().entrySet())merged.put(item.getKey(),new JSONObject(item.getValue().toString()));
    for(Iterator<String> it=remote.keys();it.hasNext();){
     String k=it.next();JSONObject p=remote.optJSONObject(k);
     if(p==null||!k.matches("[A-Za-z0-9_-]{1,180}:[0-9]{1,7}"))continue;
     if(!merged.has(k)||p.optLong("at")>merged.getJSONObject(k).optLong("at")){
      merged.put(k,p);edits.putString(k,p.toString());
     }
    }
    edits.apply();
    if(!merged.toString().equals(remote.toString()))request(url,"PUT",JSONObject.quote(merged.toString()),null);
    host.call("cloudDone",id,"");
   }catch(Exception e){host.call("cloudDone",id,e instanceof Problem?e.getMessage():"Sync unavailable. Retry when online.");}
  });
 }
}
