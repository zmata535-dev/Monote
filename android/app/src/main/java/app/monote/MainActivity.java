package app.monote;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import org.json.*;
import java.net.*;
import java.util.*;

public class MainActivity extends Activity {
    private LinearLayout list, actionDock;
    private Switch share;
    private TextView status, title, caption;
    private View sharePanel;
    private Button add;
    private SwipeRefreshLayout swipe;
    private ScrollView pageScroll;
    private JSONArray notes;
    private int nextColor;
    private String openNoteId;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Runnable addressRefresh=new Runnable(){public void run(){if(share!=null&&share.isChecked()){showShareAddress();ui.postDelayed(this,2500);}}};

    public void onCreate(Bundle b){
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.rgb(247,244,250));
        getWindow().setNavigationBarColor(Color.rgb(247,244,250));
        notes=NoteData.load(this);
        build();
        render();
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},1);
    }

    private int dp(float value){return (int)(value*getResources().getDisplayMetrics().density+0.5f);}
    private TextView label(String text,int size){TextView t=new TextView(this);t.setText(text);t.setTextSize(size);t.setTextColor(Color.rgb(40,36,46));return t;}
    private GradientDrawable rounded(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}

    private void build(){
        FrameLayout frame=new FrameLayout(this);
        swipe=new SwipeRefreshLayout(this);
        swipe.setColorSchemeColors(Color.rgb(103,80,164));
        pageScroll=new ScrollView(this);
        ScrollView scroll=pageScroll;
        scroll.setFillViewport(true);
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22),dp(28),dp(22),dp(100));
        root.setBackgroundColor(Color.rgb(247,244,250));
        scroll.addView(root);
        swipe.addView(scroll);
        frame.addView(swipe,new FrameLayout.LayoutParams(-1,-1));
        swipe.setOnRefreshListener(()->{notes=NoteData.load(this);render();swipe.setRefreshing(false);});
        setContentView(frame);

        title=label("Monote Server",30);title.setTypeface(null,Typeface.BOLD);root.addView(title);
        caption=label("Your notes, shared on your Wi-Fi.",15);caption.setPadding(0,dp(2),0,dp(18));root.addView(caption);
        LinearLayout shareRow=new LinearLayout(this);shareRow.setGravity(Gravity.CENTER_VERTICAL);shareRow.setPadding(dp(15),dp(10),dp(15),dp(10));shareRow.setBackground(rounded(Color.WHITE,20));sharePanel=shareRow;
        LinearLayout copy=new LinearLayout(this);copy.setOrientation(LinearLayout.VERTICAL);
        TextView heading=label("Share from this phone",16);heading.setTypeface(null,Typeface.BOLD);copy.addView(heading);
        status=label("Clients can push and pull notes while sharing is on.",12);copy.addView(status);
        shareRow.addView(copy,new LinearLayout.LayoutParams(0,-2,1));share=new Switch(this);shareRow.addView(share);root.addView(shareRow);
        boolean active=getPreferences(0).getBoolean("share",false);share.setChecked(active);if(active)startShare();
        share.setOnCheckedChangeListener((v,on)->{getPreferences(0).edit().putBoolean("share",on).apply();if(on)startShare();else stopShare();});

        add=new Button(this);add.setText("+  New note");add.setAllCaps(false);add.setOnClickListener(v->edit(null));
        LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(-1,-2);ap.setMargins(0,dp(16),0,dp(12));root.addView(add,ap);
        list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);root.addView(list);

        actionDock=new LinearLayout(this);actionDock.setOrientation(LinearLayout.HORIZONTAL);actionDock.setGravity(Gravity.CENTER);actionDock.setVisibility(View.GONE);
        actionDock.setPadding(dp(8),dp(6),dp(8),dp(6));
        FrameLayout.LayoutParams dockParams=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.END);dockParams.setMargins(0,0,dp(22),dp(24));
        frame.addView(actionDock,dockParams);
    }

    private void startShare(){Intent i=new Intent(this,ShareService.class);if(Build.VERSION.SDK_INT>=26)startForegroundService(i);else startService(i);ui.removeCallbacks(addressRefresh);showShareAddress();ui.postDelayed(addressRefresh,2500);}
    private void showShareAddress(){if(status==null)return;String ip=localIp();status.setText(ip==null?"Sharing · Waiting for a local network address…":"Sharing at "+ip+":45455\nClients can discover this phone automatically.");}
    private String localIp(){String fallback=null;try{Enumeration<NetworkInterface> interfaces=NetworkInterface.getNetworkInterfaces();while(interfaces.hasMoreElements()){NetworkInterface ni=interfaces.nextElement();if(!ni.isUp()||ni.isLoopback()||ni.isVirtual())continue;String name=ni.getName().toLowerCase(Locale.ROOT);boolean preferred=name.startsWith("wlan")||name.startsWith("wifi")||name.startsWith("eth");Enumeration<InetAddress> addresses=ni.getInetAddresses();while(addresses.hasMoreElements()){InetAddress address=addresses.nextElement();if(address instanceof Inet4Address&&!address.isLoopbackAddress()&&address.isSiteLocalAddress()){if(preferred)return address.getHostAddress();if(fallback==null)fallback=address.getHostAddress();}}}}catch(Exception ignored){}return fallback;}
    private void stopShare(){ui.removeCallbacks(addressRefresh);stopService(new Intent(this,ShareService.class));if(status!=null)status.setText("Sharing is off. Notes stay on this phone.");}
    private void persist(){notes=NoteData.mergeSaved(this,notes);}

    private void render(){
        list.removeAllViews();notes=NoteData.load(this);
        JSONObject opened=openNoteId==null?null:find(openNoteId);
        if(opened!=null&&opened.optBoolean("deleted",false)){openNoteId=null;opened=null;}
        boolean detail=opened!=null;
        caption.setVisibility(detail?View.GONE:View.VISIBLE);sharePanel.setVisibility(detail?View.GONE:View.VISIBLE);add.setVisibility(detail?View.GONE:View.VISIBLE);
        actionDock.setVisibility(detail?View.VISIBLE:View.GONE);
        if(detail){renderDetail(opened);return;}
        JSONArray visible=NoteData.visible(notes);
        if(visible.length()==0){TextView empty=label("No notes yet. Add a note to get started.",15);empty.setGravity(Gravity.CENTER);empty.setPadding(0,dp(36),0,dp(36));list.addView(empty);return;}
        for(int i=0;i<visible.length();i++){
            JSONObject note=visible.optJSONObject(i);if(note==null)continue;
            String id=note.optString("id"),color=note.optString("color",NoteData.COLORS[0]);
            LinearLayout card=new LinearLayout(this);card.setGravity(Gravity.CENTER_VERTICAL);card.setPadding(dp(16),dp(15),dp(16),dp(15));
            try{card.setBackground(rounded(Color.parseColor(color),18));}catch(Exception ex){card.setBackground(rounded(Color.LTGRAY,18));}
            LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.setMargins(0,0,0,dp(10));list.addView(card,cp);
            String body=note.optString("text");String preview=body.split("\n",2)[0];if(body.contains("\n"))preview+=" …";
            TextView content=label(preview,16);content.setOnClickListener(v->{openNoteId=id;render();pageScroll.post(()->pageScroll.scrollTo(0,0));});card.addView(content,new LinearLayout.LayoutParams(0,-2,1));
            if(note.optBoolean("marked",false)){TextView marker=label("★",21);marker.setTextColor(Color.rgb(103,80,164));marker.setContentDescription("Marked note");card.addView(marker);}
        }
    }

    private void renderDetail(JSONObject note){
        Button back=new Button(this);back.setText("‹  All notes");back.setAllCaps(false);back.setOnClickListener(v->{openNoteId=null;render();});list.addView(back);
        LinearLayout paper=new LinearLayout(this);paper.setOrientation(LinearLayout.VERTICAL);paper.setPadding(dp(20),dp(22),dp(20),dp(22));
        try{paper.setBackground(rounded(Color.parseColor(note.optString("color",NoteData.COLORS[0])),22));}catch(Exception ex){paper.setBackground(rounded(Color.LTGRAY,22));}
        LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(-1,-2);pp.setMargins(0,dp(14),0,dp(14));list.addView(paper,pp);
        TextView body=label(note.optString("text"),21);body.setTextIsSelectable(true);body.setGravity(Gravity.TOP|Gravity.START);paper.addView(body);
        Button editButton=new Button(this);editButton.setText("Edit note");editButton.setAllCaps(false);String id=note.optString("id");editButton.setOnClickListener(v->edit(id));list.addView(editButton);
        actionDock.removeAllViews();actionDock.addView(floatingButton(note.optBoolean("marked",false)?"★":"☆",note.optBoolean("marked",false)?"Remove marker":"Add marker",()->toggleMarker(id)));
        actionDock.addView(floatingButton("●","Choose note color",()->chooseColor(id)));
        actionDock.addView(floatingButton("×","Delete note",()->remove(id)));
    }

    private TextView floatingButton(String glyph,String description,Runnable action){
        TextView button=new TextView(this);button.setText(glyph);button.setTextSize(23);button.setTextColor(Color.WHITE);button.setGravity(Gravity.CENTER);button.setContentDescription(description);
        button.setBackground(rounded(Color.rgb(103,80,164),56));button.setElevation(dp(8));button.setOnClickListener(v->action.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(54),dp(54));lp.setMargins(dp(5),0,dp(5),0);button.setLayoutParams(lp);return button;
    }

    private JSONObject find(String id){for(int i=0;i<notes.length();i++){JSONObject n=notes.optJSONObject(i);if(n!=null&&id.equals(n.optString("id")))return n;}return null;}
    private void edit(String id){
        JSONObject old=id==null?null:find(id);EditText input=new EditText(this);input.setHint("Write a note…");input.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);input.setMinLines(4);input.setGravity(Gravity.TOP|Gravity.START);
        if(old!=null)input.setText(old.optString("text"));String color=old==null?NoteData.COLORS[(nextColor++)%NoteData.COLORS.length]:old.optString("color",NoteData.COLORS[0]);
        new AlertDialog.Builder(this).setTitle(old==null?"New note":"Edit note").setView(input).setNegativeButton("Cancel",null).setPositiveButton("Save",(d,w)->{String value=input.getText().toString();if(value.trim().isEmpty())return;JSONObject changed=NoteData.changed(this,id,value,color,false);notes=NoteData.merge(notes,new JSONArray().put(changed));persist();render();}).show();
    }
    private void chooseColor(String id){new AlertDialog.Builder(this).setTitle("Note background").setItems(NoteData.COLOR_NAMES,(d,index)->applyColor(id,index)).show();}
    private void applyColor(String id,int index){JSONObject n=find(id);if(n==null)return;JSONObject changed=NoteData.changed(this,id,n.optString("text"),NoteData.COLORS[index],false);notes=NoteData.merge(notes,new JSONArray().put(changed));persist();render();}
    private void toggleMarker(String id){JSONObject n=find(id);if(n==null)return;JSONObject changed=NoteData.changed(this,id,n.optString("text"),n.optString("color",NoteData.COLORS[0]),false);try{changed.put("marked",!n.optBoolean("marked",false));}catch(JSONException ignored){}notes=NoteData.merge(notes,new JSONArray().put(changed));persist();render();}
    private void remove(String id){JSONObject n=find(id);if(n==null)return;new AlertDialog.Builder(this).setTitle("Delete note?").setMessage("This note will be deleted from Monote Server.").setNegativeButton("Keep note",null).setPositiveButton("Delete",(d,w)->removeConfirmed(id)).show();}
    private void removeConfirmed(String id){JSONObject n=find(id);if(n==null)return;notes=NoteData.merge(notes,new JSONArray().put(NoteData.changed(this,id,n.optString("text"),n.optString("color"),true)));persist();openNoteId=null;render();}

    protected void onDestroy(){ui.removeCallbacks(addressRefresh);super.onDestroy();}
}
