package app.monote;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class MonoteServer implements AutoCloseable {
    static final int DISCOVERY_PORT=45454, HTTP_PORT=45455;
    private final Context context; private volatile boolean running=true; private ServerSocket http;
    private final ExecutorService workers=Executors.newCachedThreadPool();
    MonoteServer(Context c){context=c.getApplicationContext();}
    void start(){workers.execute(this::serve);workers.execute(this::advertise);}
    private void serve(){try(ServerSocket s=new ServerSocket()){http=s;s.setReuseAddress(true);s.bind(new InetSocketAddress(HTTP_PORT));while(running){Socket client=s.accept();workers.execute(()->handle(client));}}catch(Exception ignored){} }
    private void handle(Socket client){try(Socket c=client){c.setSoTimeout(5000);InputStream in=new BufferedInputStream(c.getInputStream());String request=line(in);if(request==null)return;String[] parts=request.split(" ");String method=parts.length>0?parts[0]:"";String path=parts.length>1?parts[1]:"/";int length=0;String header;while((header=line(in))!=null&&!header.isEmpty()){int p=header.indexOf(':');if(p>0&&header.substring(0,p).equalsIgnoreCase("Content-Length"))length=Math.min(1_000_000,Integer.parseInt(header.substring(p+1).trim()));}
        JSONObject result=new JSONObject();int code=200;
        if("GET".equals(method)&&"/v1/notes".equals(path)){result.put("app","monote");result.put("version",1);result.put("notes",NoteData.load(context));}
        else if("GET".equals(method)&&"/health".equals(path)){result.put("app","monote");result.put("status","ready");}
        else if("POST".equals(method)&&"/v1/sync".equals(path)){byte[] body=read(in,length);JSONObject requestJson=new JSONObject(new String(body,StandardCharsets.UTF_8));JSONArray incoming=requestJson.optJSONArray("notes");if(incoming==null)incoming=new JSONArray();JSONArray authoritative=NoteData.queueClientPushes(context,incoming);result.put("app","monote");result.put("version",1);result.put("notes",authoritative);}
        else{code=404;result.put("error","not found");}
        byte[] data=result.toString().getBytes(StandardCharsets.UTF_8);OutputStream out=c.getOutputStream();String status=code==200?"OK":"Not Found";out.write(("HTTP/1.1 "+code+" "+status+"\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: "+data.length+"\r\nConnection: close\r\nAccess-Control-Allow-Origin: *\r\n\r\n").getBytes(StandardCharsets.US_ASCII));out.write(data);out.flush();
    }catch(Exception ignored){}}
    private String line(InputStream in)throws Exception{ByteArrayOutputStream b=new ByteArrayOutputStream();int ch;while((ch=in.read())!=-1){if(ch=='\n')break;if(ch!='\r')b.write(ch);if(b.size()>8192)throw new Exception("header too long");}if(ch==-1&&b.size()==0)return null;return b.toString("US-ASCII");}
    private byte[] read(InputStream in,int size)throws Exception{byte[] b=new byte[size];int p=0;while(p<size){int n=in.read(b,p,size-p);if(n<0)throw new Exception("short body");p+=n;}return b;}
    private void advertise(){while(running){try(DatagramSocket socket=new DatagramSocket()){socket.setBroadcast(true);JSONObject beacon=new JSONObject();beacon.put("app","monote");beacon.put("version",1);beacon.put("kind","host");beacon.put("device",android.os.Build.MODEL);beacon.put("port",HTTP_PORT);byte[] b=beacon.toString().getBytes(StandardCharsets.UTF_8);socket.send(new DatagramPacket(b,b.length,InetAddress.getByName("255.255.255.255"),DISCOVERY_PORT));Thread.sleep(1800);}catch(Exception ignored){try{Thread.sleep(1800);}catch(Exception e){return;}}}}
    public void close(){running=false;try{if(http!=null)http.close();}catch(Exception ignored){}workers.shutdownNow();}
}
