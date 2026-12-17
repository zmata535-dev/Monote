package app.monote.client;

import android.content.Context;
import android.net.wifi.WifiManager;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

final class LanSync {
    interface Discovery { void done(String ip, int port); }

    static void discover(Context c, Discovery done) {
        new Thread(() -> {
            String ip = null;
            int port = 45455;
            WifiManager.MulticastLock lock = null;
            try {
                WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                lock = wm.createMulticastLock("monote-discovery");
                lock.setReferenceCounted(false);
                lock.acquire();
                try (DatagramSocket s = new DatagramSocket(null)) {
                    s.setReuseAddress(true);
                    s.bind(new InetSocketAddress(45454));
                    s.setSoTimeout(350);
                    byte[] b = new byte[4096];
                    long until = System.currentTimeMillis() + 2200;
                    while (System.currentTimeMillis() < until) {
                        try {
                            DatagramPacket p = new DatagramPacket(b, b.length);
                            s.receive(p);
                            JSONObject j = new JSONObject(new String(p.getData(), p.getOffset(), p.getLength(), StandardCharsets.UTF_8));
                            if ("monote".equals(j.optString("app")) && "host".equals(j.optString("kind"))) {
                                ip = p.getAddress().getHostAddress();
                                int parsed = j.optInt("port", 45455);
                                port = (parsed >= 1 && parsed <= 65535) ? parsed : 45455;
                                break;
                            }
                        } catch (SocketTimeoutException ignored) {}
                    }
                }
            } catch (Exception ignored) {} finally {
                if (lock != null && lock.isHeld()) lock.release();
            }
            if (ip == null) {
                ip = probeLan(c);
                port = 45455;
            }
            final String found = ip;
            final int foundPort = port;
            done.done(found, foundPort);
        }, "monote-discovery").start();
    }

    private static String probeLan(Context c) {
        String saved = c.getSharedPreferences("ClientActivity", 0).getString("host_ip", "").trim();
        if (!saved.isEmpty() && checkHealth(saved, 45455)) return saved;

        Set<String> own = new HashSet<>();
        List<String> prefixes = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (!(addr instanceof Inet4Address) || addr.isLoopbackAddress()) continue;
                    String text = addr.getHostAddress();
                    own.add(text);
                    int dot = text.lastIndexOf('.');
                    if (dot > 0) {
                        String prefix = text.substring(0, dot + 1);
                        if (!prefixes.contains(prefix)) prefixes.add(prefix);
                    }
                }
            }
        } catch (Exception ignored) {}

        List<String> candidates = new ArrayList<>();
        for (int p = 0; p < Math.min(2, prefixes.size()); p++) {
            String prefix = prefixes.get(p);
            for (int i = 1; i <= 254; i++) {
                String candidate = prefix + i;
                if (!own.contains(candidate) && !candidate.equals(saved)) candidates.add(candidate);
            }
        }
        if (candidates.isEmpty()) return null;

        ExecutorService pool = Executors.newFixedThreadPool(32);
        AtomicReference<String> hit = new AtomicReference<>(null);
        List<Future<?>> futures = new ArrayList<>(candidates.size());
        for (String candidate : candidates) {
            futures.add(pool.submit(() -> {
                if (hit.get() != null) return;
                if (checkHealth(candidate, 45455)) hit.compareAndSet(null, candidate);
            }));
        }
        long deadline = System.currentTimeMillis() + 3500;
        for (Future<?> f : futures) {
            if (hit.get() != null) break;
            long left = deadline - System.currentTimeMillis();
            if (left <= 0) break;
            try { f.get(left, TimeUnit.MILLISECONDS); } catch (Exception ignored) {}
        }
        pool.shutdownNow();
        return hit.get();
    }

    private static boolean checkHealth(String ip, int port) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(ip, port), 350);
            HttpURLConnection c = (HttpURLConnection) new URL("http://" + ip + ":" + port + "/health").openConnection();
            c.setConnectTimeout(500);
            c.setReadTimeout(900);
            try (InputStream in = c.getInputStream(); ByteArrayOutputStream b = new ByteArrayOutputStream()) {
                byte[] buf = new byte[1024];
                int n;
                while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
                JSONObject j = new JSONObject(new String(b.toByteArray(), StandardCharsets.UTF_8));
                return "monote".equals(j.optString("app"));
            } finally {
                c.disconnect();
            }
        } catch (Exception ignored) {
            return false;
        }
    }

    static JSONArray request(String ip, int port, boolean push, JSONArray local) throws Exception {
        URL url = new URL("http://" + ip + ":" + port + (push ? "/v1/sync" : "/v1/notes"));
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setConnectTimeout(4000);
        c.setReadTimeout(6000);
        if (push) {
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            byte[] body = new JSONObject().put("notes", local).toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream out = c.getOutputStream()) { out.write(body); }
        }
        try (InputStream in = c.getInputStream(); ByteArrayOutputStream b = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            JSONArray notes = new JSONObject(new String(b.toByteArray(), StandardCharsets.UTF_8)).optJSONArray("notes");
            return notes == null ? new JSONArray() : notes;
        } finally {
            c.disconnect();
        }
    }

    private LanSync() {}
}
