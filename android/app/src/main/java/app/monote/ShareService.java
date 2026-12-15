package app.monote;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

public class ShareService extends Service {
    private MonoteServer server;
    public void onCreate(){super.onCreate();String channel="monote_share";if(Build.VERSION.SDK_INT>=26){NotificationManager nm=getSystemService(NotificationManager.class);nm.createNotificationChannel(new NotificationChannel(channel,"Monote sharing",NotificationManager.IMPORTANCE_LOW));}
        Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,channel):new Notification.Builder(this);
        startForeground(45455,b.setSmallIcon(android.R.drawable.ic_menu_share).setContentTitle("Monote is sharing").setContentText("Notes are available on this local network").build());
        server=new MonoteServer(this);server.start();
    }
    public int onStartCommand(Intent intent,int flags,int startId){return START_STICKY;}
    public void onDestroy(){if(server!=null)server.close();super.onDestroy();}
    public IBinder onBind(Intent intent){return null;}
}
