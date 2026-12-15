package app.monote.client;

import android.content.Context;import android.provider.Settings;import org.json.*;import java.util.*;

final class ClientData {
    static final String[] COLORS={"#FFF2A8","#FFD6E7","#D7F5D0","#D9E9FF","#E9DCFF","#FFE0BD","#CFFAFE","#FCE7F3","#E2F0CB","#FFE4E1","#E0F2FE","#F3E8FF","#FEF3C7","#DCFCE7","#F1F5F9","#FECACA"};
    static final String[] COLOR_NAMES={"Butter","Pink","Green","Blue","Lavender","Peach","Aqua","Rose","Lime","Blush","Sky","Lilac","Amber","Mint","Cloud","Coral"};
    static JSONArray load(Context c){try{return new JSONArray(c.getSharedPreferences("monote_client",0).getString("notes","[]"));}catch(Exception e){return new JSONArray();}}
    static void save(Context c,JSONArray n){c.getSharedPreferences("monote_client",0).edit().putString("notes",n.toString()).apply();}
    static synchronized JSONArray mergeSaved(Context c,JSONArray incoming){JSONArray merged=merge(load(c),incoming);save(c,merged);return merged;}
    static synchronized JSONArray replaceSaved(Context c,JSONArray incoming){JSONArray authoritative=merge(new JSONArray(),incoming);save(c,authoritative);return authoritative;}
    static JSONArray merge(JSONArray a,JSONArray b){Map<String,JSONObject> m=new HashMap<>();add(m,a);add(m,b);List<JSONObject> all=new ArrayList<>(m.values());all.sort((x,y)->Long.compare(y.optLong("updated_at"),x.optLong("updated_at")));JSONArray out=new JSONArray();for(JSONObject n:all)out.put(n);return out;}
    private static void add(Map<String,JSONObject> m,JSONArray a){for(int i=0;i<a.length();i++){JSONObject n=a.optJSONObject(i);if(n==null)continue;String id=n.optString("id");JSONObject old=m.get(id);long t=n.optLong("updated_at"),o=old==null?-1:old.optLong("updated_at");if(old==null||t>o||(t==o&&n.optString("updated_by").compareTo(old.optString("updated_by"))>0))m.put(id,n);}}
    static JSONObject changed(Context c,String id,String body,String color,boolean deleted){String noteId=id==null?UUID.randomUUID().toString():id;long stamp=System.currentTimeMillis();boolean marked=false;Object markerLine=null;JSONArray current=load(c);for(int i=0;i<current.length();i++){JSONObject old=current.optJSONObject(i);if(old!=null&&noteId.equals(old.optString("id"))){stamp=Math.max(stamp,old.optLong("updated_at",0)+1);marked=old.optBoolean("marked",false);markerLine=old.opt("marker_line");}}String androidId=Settings.Secure.getString(c.getContentResolver(),Settings.Secure.ANDROID_ID);JSONObject n=new JSONObject();try{n.put("id",noteId);n.put("text",body);n.put("color",color);n.put("deleted",deleted);n.put("marked",marked);if(markerLine!=null)n.put("marker_line",markerLine);n.put("updated_at",stamp);n.put("updated_by","android-client:"+androidId);}catch(Exception ignored){}return n;}
    static JSONArray visible(JSONArray all){JSONArray out=new JSONArray();for(int i=0;i<all.length();i++){JSONObject n=all.optJSONObject(i);if(n!=null&&!n.optBoolean("deleted",false))out.put(n);}return out;}
}
