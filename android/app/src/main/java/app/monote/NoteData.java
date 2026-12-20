package app.monote;

import android.content.Context;
import android.provider.Settings;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class NoteData {
    static final String PREFS="monote_data", KEY="notes", PENDING_KEY="pending_pushes";
    static final String[] COLORS={"#1D222A","#2A1A23","#4A1D24","#473020","#453A10","#173322","#192D4A","#322640","#40202B"};
    static final String[] COLOR_NAMES={"Charcoal","Raisin","Burgundy","Umber","Ochre","Forest","Navy","Purple","Wine"};
    static JSONArray load(Context c){try{return new JSONArray(c.getSharedPreferences(PREFS,0).getString(KEY,"[]"));}catch(Exception e){return new JSONArray();}}
    static void save(Context c,JSONArray notes){c.getSharedPreferences(PREFS,0).edit().putString(KEY,notes.toString()).apply();}
    static synchronized JSONArray loadPendingPushes(Context c){try{return new JSONArray(c.getSharedPreferences(PREFS,0).getString(PENDING_KEY,"[]"));}catch(Exception e){return new JSONArray();}}
    static synchronized void savePendingPushes(Context c,JSONArray pushes){c.getSharedPreferences(PREFS,0).edit().putString(PENDING_KEY,pushes.toString()).apply();}
    static synchronized JSONArray queueClientPushes(Context c,JSONArray incoming){
        JSONArray current=load(c), pending=loadPendingPushes(c);
        Map<String,JSONObject> byId=new HashMap<>();
        Map<String,JSONObject> currentById=new HashMap<>();
        for(int i=0;i<current.length();i++){JSONObject n=current.optJSONObject(i);if(n!=null){String id=n.optString("id","");if(!id.isEmpty())currentById.put(id,n);}}
        for(int i=0;i<pending.length();i++){JSONObject p=pending.optJSONObject(i);if(p!=null){String id=p.optString("id","");if(!id.isEmpty())byId.put(id,p);}}
        for(int i=0;i<incoming.length();i++){
            JSONObject client=incoming.optJSONObject(i);if(client==null)continue;
            String id=client.optString("id","");if(id.isEmpty())continue;
            try{
                JSONObject previous=byId.get(id);
                JSONObject canonical=currentById.get(id);
                if(canonical==null&&client.optBoolean("deleted",false)){
                    byId.remove(id);
                    continue;
                }
                JSONObject copy=previous==null||canonical==null
                        ?new JSONObject(client.toString())
                        :mergePendingPush(previous,client,canonical);
                copy.put("received_at",now());
                byId.put(id,copy);
            }catch(Exception ignored){}
        }
        ArrayList<JSONObject> sorted=new ArrayList<>(byId.values());
        Collections.sort(sorted,Comparator.comparingLong((JSONObject n)->n.optLong("received_at",0)).reversed());
        JSONArray out=new JSONArray();for(JSONObject n:sorted)out.put(n);
        savePendingPushes(c,out);
        return current;
    }
    private static JSONObject mergePendingPush(JSONObject pending,JSONObject incoming,JSONObject canonical)throws Exception{
        JSONObject merged=new JSONObject(pending.toString());
        String[] fields={"text","color","marker_line","marked","pinned"};
        for(String field:fields){
            if(incoming.has(field)&&!sameJsonField(incoming,canonical,field))merged.put(field,incoming.opt(field));
        }
        if(incoming.optBoolean("deleted",false))merged.put("deleted",true);
        merged.put("updated_at",Math.max(pending.optLong("updated_at",0),incoming.optLong("updated_at",0)));
        merged.put("updated_by",incoming.optString("updated_by",pending.optString("updated_by","")));
        return merged;
    }
    private static boolean sameJsonField(JSONObject left,JSONObject right,String field){
        if(left.has(field)!=right.has(field))return false;
        if(!left.has(field))return true;
        Object a=left.opt(field),b=right.opt(field);
        return a==JSONObject.NULL?b==JSONObject.NULL:a!=null&&a.equals(b);
    }
    static synchronized JSONArray acceptPendingPush(Context c,String id){
        JSONArray pending=loadPendingPushes(c), remaining=new JSONArray();
        JSONObject accepted=null;
        for(int i=0;i<pending.length();i++){
            JSONObject p=pending.optJSONObject(i);if(p==null)continue;
            if(accepted==null&&id.equals(p.optString("id","")))accepted=p;
            else remaining.put(p);
        }
        savePendingPushes(c,remaining);
        if(accepted!=null){accepted.remove("received_at");return syncClientSaved(c,new JSONArray().put(accepted));}
        return load(c);
    }
    static synchronized void rejectPendingPush(Context c,String id){
        JSONArray pending=loadPendingPushes(c), remaining=new JSONArray();
        for(int i=0;i<pending.length();i++){
            JSONObject p=pending.optJSONObject(i);if(p==null)continue;
            if(!id.equals(p.optString("id","")))remaining.put(p);
        }
        savePendingPushes(c,remaining);
    }
    static synchronized JSONArray mergeSaved(Context c,JSONArray incoming){JSONArray merged=merge(load(c),incoming);save(c,merged);return merged;}
    /** Accepted client pushes update content and metadata for non-deleted notes. */
    static synchronized JSONArray syncClientSaved(Context c,JSONArray incoming){
        JSONArray current=load(c), additions=new JSONArray();
        Map<String,Integer> positions=new HashMap<>();
        for(int i=0;i<current.length();i++){JSONObject n=current.optJSONObject(i);if(n!=null)positions.put(n.optString("id",""),i);}
        for(int i=0;i<incoming.length();i++){
            JSONObject client=incoming.optJSONObject(i);if(client==null)continue;
            String id=client.optString("id","");if(id.isEmpty())continue;
            Integer position=positions.get(id);
            if(position==null){if(!client.optBoolean("deleted",false)){positions.put(id,current.length()+additions.length());additions.put(client);}continue;}
            if(position>=current.length())continue;
            JSONObject old=current.optJSONObject(position);if(old==null||old.optBoolean("deleted",false))continue;
            try{
                JSONObject updated=new JSONObject(old.toString());boolean changed=false;
                if(client.optBoolean("deleted",false)){
                    updated.put("deleted",true);
                    updated.put("updated_at",Math.max(now(),old.optLong("updated_at",0)+1));
                    updated.put("updated_by","monote-server");
                    current.put(position,updated);
                    continue;
                }
                if(client.has("text")){
                    String nextText=client.optString("text","");
                    if(!nextText.equals(updated.optString("text",""))){updated.put("text",nextText);changed=true;}
                }
                if(client.has("color")){
                    String nextColor=client.optString("color","");
                    if(!nextColor.isEmpty()&&!nextColor.equals(updated.optString("color",""))){updated.put("color",nextColor);changed=true;}
                }
                if(client.has("marker_line")){
                    Object value=client.opt("marker_line");Object previous=updated.opt("marker_line");
                    if(value==JSONObject.NULL){if(updated.has("marker_line")){updated.remove("marker_line");changed=true;}}
                    else if(value instanceof Number){double number=((Number)value).doubleValue();if(number>=0&&number==Math.floor(number)&&(!updated.has("marker_line")||!String.valueOf(previous).equals(String.valueOf(value)))){updated.put("marker_line",(int)number);changed=true;}}
                }
                Object marked=client.opt("marked");
                if(client.has("marked")&&marked instanceof Boolean&&(!updated.has("marked")||updated.optBoolean("marked")!=((Boolean)marked))){updated.put("marked",marked);changed=true;}
                Object pinned=client.opt("pinned");
                if(client.has("pinned")&&pinned instanceof Boolean&&(!updated.has("pinned")||updated.optBoolean("pinned")!=((Boolean)pinned))){updated.put("pinned",pinned);changed=true;}
                if(changed){updated.put("updated_at",Math.max(now(),old.optLong("updated_at",0)+1));updated.put("updated_by","monote-server");current.put(position,updated);}
            }catch(Exception ignored){}
        }
        JSONArray authoritative=merge(current,additions);save(c,authoritative);return authoritative;
    }
    static long now(){return System.currentTimeMillis();}
    static JSONArray merge(JSONArray left,JSONArray right){
        Map<String,JSONObject> byId=new HashMap<>();putAll(byId,left);putAll(byId,right);
        ArrayList<JSONObject> sorted=new ArrayList<>(byId.values());
        Collections.sort(sorted,Comparator.comparingLong((JSONObject n)->n.optLong("updated_at",0)).reversed());
        JSONArray out=new JSONArray();for(JSONObject n:sorted)out.put(n);return out;
    }
    private static void putAll(Map<String,JSONObject> into,JSONArray from){for(int i=0;i<from.length();i++){JSONObject n=from.optJSONObject(i);if(n==null)continue;String id=n.optString("id","");if(id.isEmpty())continue;JSONObject old=into.get(id);long newer=n.optLong("updated_at",0),older=old==null?-1:old.optLong("updated_at",0);if(old==null||newer>older||(newer==older&&n.optString("updated_by").compareTo(old.optString("updated_by"))>0))into.put(id,n);}}
    static JSONObject changed(Context c,String id,String text,String color,boolean deleted){String noteId=id==null?UUID.randomUUID().toString():id;long stamp=now();boolean marked=false,pinned=false;Object markerLine=null;JSONArray current=load(c);for(int i=0;i<current.length();i++){JSONObject old=current.optJSONObject(i);if(old!=null&&noteId.equals(old.optString("id"))){stamp=Math.max(stamp,old.optLong("updated_at",0)+1);marked=old.optBoolean("marked",false);pinned=old.optBoolean("pinned",false);markerLine=old.opt("marker_line");}}String androidId=Settings.Secure.getString(c.getContentResolver(),Settings.Secure.ANDROID_ID);JSONObject n=new JSONObject();try{n.put("id",noteId);n.put("text",text);n.put("color",color);n.put("deleted",deleted);n.put("marked",marked);n.put("pinned",pinned);if(markerLine!=null)n.put("marker_line",markerLine);n.put("updated_at",stamp);n.put("updated_by","android-broadcaster:"+androidId);}catch(Exception ignored){}return n;}
    static JSONArray visible(JSONArray all){ArrayList<JSONObject> items=new ArrayList<>();for(int i=0;i<all.length();i++){JSONObject n=all.optJSONObject(i);if(n!=null&&!n.optBoolean("deleted",false))items.add(n);}items.sort((a,b)->{int pin=Boolean.compare(b.optBoolean("pinned",false),a.optBoolean("pinned",false));return pin!=0?pin:Long.compare(b.optLong("updated_at"),a.optLong("updated_at"));});JSONArray out=new JSONArray();for(JSONObject n:items)out.put(n);return out;}
    private NoteData(){}
}
