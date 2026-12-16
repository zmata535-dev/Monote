package app.monote.client;

import android.app.*;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableString;
import android.text.style.BackgroundColorSpan;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import org.json.*;

public class ClientActivity extends Activity {
    private LinearLayout list,actionDock;
    private EditText host;
    private TextView status,title,caption,detailBody,detailSyncStatus;
    private View linkPanel;
    private Button add;
    private SwipeRefreshLayout swipe;
    private ScrollView pageScroll;
    private JSONArray notes;
    private int nextColor=1;
    private String openNoteId;

    private int dp(float value){return (int)(value*getResources().getDisplayMetrics().density+0.5f);}
    private TextView label(String text,int size){TextView t=new TextView(this);t.setText(text);t.setTextSize(size);t.setTextColor(Color.rgb(40,36,46));return t;}
    private GradientDrawable rounded(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}

    public void onCreate(Bundle b){super.onCreate(b);getWindow().setStatusBarColor(Color.rgb(247,244,250));getWindow().setNavigationBarColor(Color.rgb(247,244,250));notes=ClientData.load(this);build();render();}

    private void build(){
        FrameLayout frame=new FrameLayout(this);swipe=new SwipeRefreshLayout(this);swipe.setColorSchemeColors(Color.rgb(103,80,164));
        pageScroll=new ScrollView(this);pageScroll.setFillViewport(true);ScrollView scroll=pageScroll;
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(22),dp(28),dp(22),dp(100));root.setBackgroundColor(Color.rgb(247,244,250));scroll.addView(root);swipe.addView(scroll);frame.addView(swipe,new FrameLayout.LayoutParams(-1,-1));setContentView(frame);
        swipe.setOnRefreshListener(this::refreshFromGesture);

        title=label("Monote",29);title.setTypeface(null,Typeface.BOLD);root.addView(title);
        caption=label("Your private notes, synced when you choose.",14);caption.setPadding(0,dp(2),0,dp(16));root.addView(caption);
        LinearLayout link=new LinearLayout(this);link.setOrientation(LinearLayout.VERTICAL);link.setPadding(dp(14),dp(10),dp(14),dp(12));link.setBackground(rounded(Color.WHITE,18));linkPanel=link;root.addView(link);
        host=new EditText(this);host.setSingleLine(true);host.setHint("Broadcaster IP address");host.setText(getPreferences(0).getString("host_ip",""));link.addView(host);
        LinearLayout buttons=new LinearLayout(this);
        Button discover=new Button(this);discover.setText("Discover");discover.setAllCaps(false);discover.setOnClickListener(v->discover());buttons.addView(discover,new LinearLayout.LayoutParams(-1,-2));link.addView(buttons);
        status=label("Open a note to Push or Pull it from Monote Server.",12);status.setPadding(dp(2),dp(4),dp(2),0);link.addView(status);

        add=new Button(this);add.setText("+");add.setContentDescription("Add note");add.setAllCaps(false);add.setOnClickListener(v->edit(null));LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(-1,-2);ap.setMargins(0,dp(14),0,dp(10));root.addView(add,ap);
        list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);root.addView(list);
        actionDock=new LinearLayout(this);actionDock.setGravity(Gravity.CENTER);actionDock.setVisibility(View.GONE);actionDock.setPadding(dp(8),dp(6),dp(8),dp(6));
        FrameLayout.LayoutParams dpParams=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.END);dpParams.setMargins(0,0,dp(22),dp(24));frame.addView(actionDock,dpParams);
    }

    private void discover(){status.setText("Looking for a Monote Server…");LanSync.discover(this,(ip,port)->runOnUiThread(()->{if(ip==null){status.setText("No server found. Enter its IP address and try again.");return;}host.setText(ip);getPreferences(0).edit().putString("host_ip",ip).putInt("host_port",port).apply();status.setText("Found Monote Server at "+ip+":"+port);}));}
    private void refreshFromGesture(){String ip=host.getText().toString().trim();if(ip.isEmpty()){notes=ClientData.load(this);render();swipe.setRefreshing(false);status.setText("Refreshed local notes.");}else refreshAll();}
    private void refreshAll(){String ip=host.getText().toString().trim();if(ip.isEmpty()){status.setText("Discover a server or enter its IP first.");swipe.setRefreshing(false);return;}int port=getPreferences(0).getInt("host_port",45455);getPreferences(0).edit().putString("host_ip",ip).apply();status.setText("Pulling notes…");new Thread(()->{try{JSONArray remote=LanSync.request(ip,port,false,new JSONArray());JSONArray authoritative=ClientData.replaceSaved(this,remote);runOnUiThread(()->{notes=authoritative;status.setText("Synced "+ClientData.visible(authoritative).length()+" notes");render();swipe.setRefreshing(false);});}catch(Exception e){runOnUiThread(()->{status.setText("Sync failed: "+e.getMessage());swipe.setRefreshing(false);});}},"monote-sync-all").start();}
    private JSONObject findIn(JSONArray all,String id){for(int i=0;i<all.length();i++){JSONObject n=all.optJSONObject(i);if(n!=null&&id.equals(n.optString("id")))return n;}return null;}
    private JSONArray replaceLocalNote(String id,JSONObject replacement){JSONArray current=ClientData.load(this),updated=new JSONArray();boolean found=false;for(int i=0;i<current.length();i++){JSONObject n=current.optJSONObject(i);if(n!=null&&id.equals(n.optString("id"))){updated.put(replacement);found=true;}else if(n!=null)updated.put(n);}if(!found)updated.put(replacement);ClientData.save(this,updated);return updated;}
    private void syncOpenNote(boolean push){String id=openNoteId;JSONObject selected=id==null?null:find(id);if(selected==null){detailSyncStatus.setText("Open a note first.");return;}String ip=host.getText().toString().trim();if(ip.isEmpty()){detailSyncStatus.setText("Discover a server or enter its IP first.");return;}int port=getPreferences(0).getInt("host_port",45455);getPreferences(0).edit().putString("host_ip",ip).apply();detailSyncStatus.setText(push?"Pushing this note…":"Pulling this note…");JSONObject snapshot;try{snapshot=new JSONObject(selected.toString());}catch(JSONException e){detailSyncStatus.setText("This note could not be read.");return;}new Thread(()->{try{JSONArray incoming=push?new JSONArray().put(snapshot):new JSONArray();JSONArray remote=LanSync.request(ip,port,push,incoming);JSONObject canonical=findIn(remote,id);if(canonical==null){runOnUiThread(()->detailSyncStatus.setText("No server copy of this note was found."));return;}JSONArray updated=replaceLocalNote(id,canonical);boolean deleted=canonical.optBoolean("deleted",false);runOnUiThread(()->{notes=updated;if(deleted)openNoteId=null;render();if(!deleted&&detailSyncStatus!=null)detailSyncStatus.setText(push?"Pushed this note.":"Pulled this note from Monote Server.");else status.setText("This note was deleted on Monote Server.");});}catch(Exception e){runOnUiThread(()->{if(detailSyncStatus!=null)detailSyncStatus.setText("Sync failed: "+e.getMessage());});}},"monote-sync-note").start();}

    private JSONObject find(String id){for(int i=0;i<notes.length();i++){JSONObject n=notes.optJSONObject(i);if(n!=null&&id.equals(n.optString("id")))return n;}return null;}
    private void persist(){notes=ClientData.mergeSaved(this,notes);}

    private void render(){
        list.removeAllViews();notes=ClientData.load(this);JSONObject opened=openNoteId==null?null:find(openNoteId);
        if(opened!=null&&opened.optBoolean("deleted",false)){openNoteId=null;opened=null;}
        boolean detail=opened!=null;caption.setVisibility(detail?View.GONE:View.VISIBLE);linkPanel.setVisibility(detail?View.GONE:View.VISIBLE);add.setVisibility(detail?View.GONE:View.VISIBLE);actionDock.setVisibility(detail?View.VISIBLE:View.GONE);
        if(detail){renderDetail(opened);return;}
        JSONArray visible=ClientData.visible(notes);if(visible.length()==0){TextView empty=label("No notes yet. Add one, or pull from Monote Server.",15);empty.setGravity(Gravity.CENTER);empty.setPadding(0,dp(32),0,dp(32));list.addView(empty);return;}
        for(int i=0;i<visible.length();i++){JSONObject note=visible.optJSONObject(i);if(note==null)continue;String id=note.optString("id"),color=note.optString("color",ClientData.COLORS[1]);LinearLayout card=new LinearLayout(this);card.setGravity(Gravity.CENTER_VERTICAL);card.setPadding(dp(16),dp(15),dp(16),dp(15));try{card.setBackground(rounded(Color.parseColor(color),18));}catch(Exception ex){card.setBackground(rounded(Color.LTGRAY,18));}LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.setMargins(0,0,0,dp(10));list.addView(card,cp);String body=note.optString("text"),preview=body.split("\n",2)[0];if(body.contains("\n"))preview+=" …";TextView text=label(preview,16);text.setTextColor(Color.WHITE);card.setOnClickListener(v->{openNoteId=id;render();pageScroll.post(()->pageScroll.scrollTo(0,0));});card.addView(text,new LinearLayout.LayoutParams(0,-2,1));if(note.optBoolean("marked",false)){TextView marker=label("★",21);marker.setTextColor(Color.rgb(255,220,120));marker.setContentDescription("Marked note");card.addView(marker);}}
    }

    private void renderDetail(JSONObject note){
        LinearLayout paper=new LinearLayout(this);paper.setOrientation(LinearLayout.VERTICAL);paper.setPadding(dp(20),dp(22),dp(20),dp(22));try{paper.setBackground(rounded(Color.parseColor(note.optString("color",ClientData.COLORS[1])),22));}catch(Exception ex){paper.setBackground(rounded(Color.LTGRAY,22));}LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(-1,-2);pp.setMargins(0,dp(14),0,dp(14));list.addView(paper,pp);
        detailBody=label(note.optString("text"),21);detailBody.setTextColor(Color.WHITE);detailBody.setTextIsSelectable(true);detailBody.setGravity(Gravity.TOP|Gravity.START);detailBody.setText(markedBody(note));paper.addView(detailBody);
        String id=note.optString("id");
        LinearLayout syncRow=new LinearLayout(this);syncRow.setOrientation(LinearLayout.HORIZONTAL);
        Button editButton=new Button(this);editButton.setText("✎ Edit");editButton.setContentDescription("Edit note");editButton.setAllCaps(false);editButton.setOnClickListener(v->edit(id));syncRow.addView(editButton,new LinearLayout.LayoutParams(0,-2,1));
        Button push=new Button(this);push.setText("⬆ Push");push.setContentDescription("Push note");push.setAllCaps(false);push.setOnClickListener(v->syncOpenNote(true));syncRow.addView(push,new LinearLayout.LayoutParams(0,-2,1));
        Button pull=new Button(this);pull.setText("⬇ Pull");pull.setContentDescription("Pull note");pull.setAllCaps(false);pull.setOnClickListener(v->syncOpenNote(false));syncRow.addView(pull,new LinearLayout.LayoutParams(0,-2,1));list.addView(syncRow);
        detailSyncStatus=label("Push or Pull this note from Monote Server.",12);list.addView(detailSyncStatus);
        actionDock.removeAllViews();actionDock.addView(floatingButton("‹","Back to all notes",()->{openNoteId=null;render();}));actionDock.addView(floatingButton("⚑","Replace marker at current line",()->setMarker(id)));actionDock.addView(floatingButton("↧","Go to mark",()->goToMarker(id)));actionDock.addView(floatingButton("●","Choose note color",()->chooseColor(id)));actionDock.addView(floatingButton("⌫","Delete note",()->remove(id)));
    }

    private CharSequence markedBody(JSONObject note){String text=note.optString("text");if(!note.has("marker_line"))return text;int target=note.optInt("marker_line",-1),start=0;for(int i=0;i<target&&start<text.length();i++){int newline=text.indexOf('\n',start);if(newline<0)return text;start=newline+1;}int end=text.indexOf('\n',start);if(end<0)end=text.length();else end++;if(target<0||start>=end)return text;SpannableString marked=new SpannableString(text);marked.setSpan(new BackgroundColorSpan(Color.rgb(255,232,150)),start,end,SpannableString.SPAN_EXCLUSIVE_EXCLUSIVE);return marked;}
    private int currentBodyLine(){if(detailBody==null||detailBody.getLayout()==null)return 0;int[] scrollPos=new int[2],bodyPos=new int[2];pageScroll.getLocationInWindow(scrollPos);detailBody.getLocationInWindow(bodyPos);int localY=Math.max(0,scrollPos[1]-bodyPos[1]);android.text.Layout layout=detailBody.getLayout();int offset=layout.getLineStart(layout.getLineForVertical(localY));String text=detailBody.getText().toString();int line=0;for(int i=0;i<Math.min(offset,text.length());i++)if(text.charAt(i)=='\n')line++;return line;}
    private void setMarker(String id){JSONObject n=find(id);if(n==null)return;int line=currentBodyLine();JSONObject changed=ClientData.changed(this,id,n.optString("text"),n.optString("color",ClientData.COLORS[1]),false);try{changed.put("marker_line",line);changed.put("marked",true);}catch(JSONException ignored){}notes=ClientData.merge(notes,new JSONArray().put(changed));persist();render();pageScroll.post(()->scrollToMarker(line));}
    private void goToMarker(String id){JSONObject n=find(id);if(n==null||!n.has("marker_line")){Toast.makeText(this,"No marker set for this note",Toast.LENGTH_SHORT).show();return;}scrollToMarker(n.optInt("marker_line",0));}
    private void scrollToMarker(int target){if(detailBody==null||detailBody.getLayout()==null)return;android.text.Layout layout=detailBody.getLayout();String text=detailBody.getText().toString();int logical=0,visual=0;for(;visual<layout.getLineCount();visual++){int start=layout.getLineStart(visual);if(logical>=target)break;int end=layout.getLineEnd(visual);for(int i=start;i<Math.min(end,text.length());i++)if(text.charAt(i)=='\n')logical++;}int[] scrollPos=new int[2],bodyPos=new int[2];pageScroll.getLocationInWindow(scrollPos);detailBody.getLocationInWindow(bodyPos);int bodyTop=pageScroll.getScrollY()+bodyPos[1]-scrollPos[1];pageScroll.smoothScrollTo(0,Math.max(0,bodyTop+layout.getLineTop(Math.min(visual,layout.getLineCount()-1))-dp(24)));}

    private TextView floatingButton(String glyph,String description,Runnable action){TextView button=new TextView(this);button.setText(glyph);button.setTextSize(20);button.setTextColor(Color.WHITE);button.setGravity(Gravity.CENTER);button.setContentDescription(description);button.setBackground(rounded(Color.rgb(103,80,164),56));button.setElevation(dp(8));button.setOnClickListener(v->action.run());LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(46),dp(46));lp.setMargins(dp(1),0,dp(1),0);button.setLayoutParams(lp);return button;}

    private void edit(String id){JSONObject old=id==null?null:find(id);EditText input=new EditText(this);input.setHint("Write a note…");input.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);input.setMinLines(4);input.setGravity(Gravity.TOP|Gravity.START);if(old!=null)input.setText(old.optString("text"));String color=old==null?ClientData.COLORS[(nextColor++)%ClientData.COLORS.length]:old.optString("color",ClientData.COLORS[1]);new AlertDialog.Builder(this).setTitle(old==null?"New note":"Edit note").setView(input).setNegativeButton("× Cancel",null).setPositiveButton("✓ Save",(d,w)->{String value=input.getText().toString();if(value.trim().isEmpty())return;notes=ClientData.merge(notes,new JSONArray().put(ClientData.changed(this,id,value,color,false)));persist();render();}).show();}
    private void chooseColor(String id){new AlertDialog.Builder(this).setTitle("Note background").setItems(ClientData.COLOR_NAMES,(d,index)->applyColor(id,index)).show();}
    private void applyColor(String id,int index){JSONObject n=find(id);if(n==null)return;notes=ClientData.merge(notes,new JSONArray().put(ClientData.changed(this,id,n.optString("text"),ClientData.COLORS[index],false)));persist();render();}
    private void remove(String id){JSONObject n=find(id);if(n==null)return;new AlertDialog.Builder(this).setTitle("Delete note?").setMessage("This note will be removed from this device.").setNegativeButton("Keep note",null).setPositiveButton("Delete",(d,w)->removeConfirmed(id)).show();}
    private void removeConfirmed(String id){JSONObject n=find(id);if(n==null)return;notes=ClientData.merge(notes,new JSONArray().put(ClientData.changed(this,id,n.optString("text"),n.optString("color"),true)));persist();openNoteId=null;render();}
}
