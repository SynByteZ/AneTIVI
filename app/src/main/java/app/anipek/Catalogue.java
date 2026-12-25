package app.anipek;

import android.net.Uri;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;

final class Catalogue {
    static final String ROOT = "https://anikoto.cz";
    private static final Set<String> FILTERS = new HashSet<>(Arrays.asList(
        "keyword","genre[]","season[]","year[]","term_type[]","status[]","language[]","rating[]","sort","source[]","ep_min","ep_max","page"));
    static String slug(String link) {
        Matcher m = Pattern.compile("/watch/([a-zA-Z0-9_-]+)").matcher(link);
        return m.find() ? m.group(1) : "";
    }
    private static Document get(String url) throws IOException {
        return Jsoup.connect(url).userAgent("Anipek/1.0 (Android catalogue reader)").timeout(16000).maxBodySize(2200000).get();
    }
    private static String tx(Element e,String css) {
        Element el=e.selectFirst(css); return el==null ? "" : el.text().trim();
    }
    private static int count(Element e,String css) {
        try { return Integer.parseInt(tx(e,css)); } catch(NumberFormatException ex){ return 0; }
    }
    static JSONArray cards(Document doc,String query) throws JSONException {
        JSONArray result=new JSONArray(); Set<String> seen=new HashSet<>();
        for(Element el:doc.select(query)){
            Element a=el.is("a")?el:el.selectFirst("a.name"), img=el.selectFirst("img");
            if(a==null) continue;
            String id=slug(a.attr("href"));
            if(id.isEmpty()||!seen.add(id)) continue;
            JSONObject row=new JSONObject().put("id",id).put("name",el.is("a")?tx(el,".name"):a.text()).put("origin","Anikoto")
              .put("img",img==null?"":img.absUrl("src")).put("format",tx(el,".poster .right, .meta .dot"))
              .put("sub",count(el,".ep-status.sub")).put("dub",count(el,".ep-status.dub"))
              .put("total",count(el,".ep-status.total")).put("genre",el.select(".genre a").eachText().toString().replaceAll("^\\[|\\]$","").replace(", "," · "));
            result.put(row);
        }
        return result;
    }
    static JSONObject query(String kind,JSONObject args) throws Exception {
        if(kind.equals("home")){
            Document home=get(ROOT+"/home");
            JSONArray rows=cards(home,"#recent-update .item");
            JSONArray ranked=cards(home,"#top-anime a.item");
            Map<String,JSONObject> titles=new LinkedHashMap<>();
            for(JSONArray group:new JSONArray[]{ranked,rows}){
                for(int i=0;i<group.length();i++){
                    JSONObject item=group.getJSONObject(i);
                    titles.put(item.getString("id"),item);
                }
            }
            JSONArray featured=new JSONArray();
            Set<String> seen=new HashSet<>();
            for(Element slide:home.select("#hotest .swiper-slide")){
                Element link=slide.selectFirst("a[href*=/watch/]"), art=slide.selectFirst(".cover img");
                if(link==null||art==null)continue;
                String id=slug(link.attr("href"));
                JSONObject t=titles.get(id);
                if(id.isEmpty()||!seen.add(id))continue;
                if(t==null){
                    String title=tx(slide,".ak-title");
                    t=new JSONObject().put("id",id).put("name",title.isEmpty()?art.attr("alt"):title)
                      .put("format",tx(slide,".ak-detail .it")).put("img",art.absUrl("src"))
                      .put("desc",tx(slide,".ak-desc"));
                }
                t.put("banner",art.absUrl("src"));
                featured.put(t);
            }
            if(rows.length()==0) throw new IOException("Catalogue returned no titles");
            return new JSONObject().put("items",rows).put("featured",featured).put("ranked",ranked).put("upcoming",cards(home,"#upcoming-anime .item"));
        }
        if(kind.equals("search")){
            Uri.Builder u=Uri.parse(ROOT+"/filter").buildUpon();
            for(Iterator<String> it=args.keys();it.hasNext();){String k=it.next();if(!FILTERS.contains(k))continue;
                JSONArray values=args.optJSONArray(k);
                if(values!=null){for(int i=0;i<Math.min(60,values.length());i++)u.appendQueryParameter(k,values.optString(i));}
                else if(!args.optString(k).isEmpty())u.appendQueryParameter(k,args.optString(k));}
            Document d=get(u.build().toString());
            if(d.selectFirst("form.filters")==null)throw new IOException("Unexpected search page");
            return new JSONObject().put("items",cards(d,"#list-items .item")).put("next",d.selectFirst("a[rel=next], .pagination .next:not(.disabled) a, .pagination a[aria-label=Next]")!=null);
        }
        if(kind.equals("detail")){
            String id=args.optString("id");
            if(!id.matches("[A-Za-z0-9_-]{1,180}"))throw new IOException("Invalid title");
            Document d=get(ROOT+"/watch/"+id);
            if(d.selectFirst("#w-info h1")==null)throw new IOException("Title information unavailable");
            String name=tx(d,"#w-info h1"); JSONObject result=new JSONObject().put("id",id).put("name",name)
               .put("desc",tx(d,"#w-info .synopsis .content")).put("genre",String.join(" · ",d.select("#w-info a[href*=/genre/]").eachText()))
               .put("status",tx(d,"#w-info a[href*=/status/]")).put("premiere",tx(d,"#w-info a[href*=/filter?season]"));
            Element poster=d.selectFirst("#w-info img"); if(poster!=null)result.put("img",poster.absUrl("src"));
            // Only group titles with a matching series name and explicit season suffix.
            String base=seriesName(name);JSONArray seasons=new JSONArray();
            try{ Uri search=Uri.parse(ROOT+"/filter").buildUpon().appendQueryParameter("keyword",base).build();
                JSONArray found=cards(get(search.toString()),"#list-items .item");
                for(int i=0;i<found.length();i++){JSONObject s=found.getJSONObject(i);if(seriesName(s.getString("name")).equalsIgnoreCase(base))seasons.put(s);}
            }catch(IOException ignored){}
            return result.put("seasons",seasons);
        }
        if(kind.equals("schedule")) return schedule(args.getLong("from"),args.getLong("until"));
        throw new IOException("Unknown catalogue request");
    }
    private static String seriesName(String title){return title.replaceFirst("(?i)\\s+(?:season\\s+\\d+|\\d+(?:st|nd|rd|th)\\s+season)(?:\\s*[:–-].*)?$","").trim();}
    private static JSONObject schedule(long from,long until) throws Exception {
        if(until<=from||until-from>90000)throw new IOException("Invalid date range");
        JSONArray result=new JSONArray();
        for(int page=1;page<=5;page++){
            HttpURLConnection c=(HttpURLConnection)new URL("https://graphql.anilist.co").openConnection();
            c.setConnectTimeout(12000);c.setReadTimeout(12000);c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");
            String q="query($a:Int!,$b:Int!,$p:Int!){Page(page:$p,perPage:50){pageInfo{hasNextPage} airingSchedules(airingAt_greater:$a,airingAt_lesser:$b,sort:TIME){airingAt episode media{isAdult title{english romaji} coverImage{medium}}}}}";
            String body=new JSONObject().put("query",q).put("variables",new JSONObject().put("a",from-1).put("b",until).put("p",page)).toString();
            try{
                try(OutputStream out=c.getOutputStream()){out.write(body.getBytes(StandardCharsets.UTF_8));}
                StringBuilder b=new StringBuilder(); try(BufferedReader reader=new BufferedReader(new InputStreamReader(c.getInputStream(),StandardCharsets.UTF_8))){for(String ln;(ln=reader.readLine())!=null;)b.append(ln);}
                JSONObject p=new JSONObject(b.toString()).getJSONObject("data").getJSONObject("Page"); JSONArray rows=p.getJSONArray("airingSchedules");
                for(int i=0;i<rows.length();i++){JSONObject s=rows.getJSONObject(i),m=s.getJSONObject("media"),t=m.getJSONObject("title");
                    if(m.optBoolean("isAdult"))continue;
                    result.put(new JSONObject().put("time",s.getLong("airingAt")).put("ep",s.getInt("episode")).put("name",t.isNull("english")?t.optString("romaji"):t.optString("english")).put("img",m.getJSONObject("coverImage").optString("medium")));}
                if(!p.getJSONObject("pageInfo").optBoolean("hasNextPage")) break;
            }finally{c.disconnect();}
        }
        return new JSONObject().put("items",result);
    }
}
