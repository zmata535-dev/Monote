package app.monote.client;

import android.app.*;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import org.json.*;
import java.text.DateFormat;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.*;

public class ClientActivity extends Activity {
    private static final int BG_COLOR = Color.rgb(25, 27, 34);
    private static final int SURFACE_COLOR = Color.rgb(36, 39, 49);
    private static final int BUTTON_BG = Color.rgb(22, 29, 42);
    private static final int BUTTON_BG_DISABLED = Color.rgb(17, 22, 32);
    private static final int BUTTON_BORDER = Color.rgb(86, 104, 138);
    private static final int BUTTON_BORDER_DISABLED = Color.rgb(43, 53, 71);
    private static final int BORDER_COLOR = Color.rgb(72, 75, 87);
    private static final int TEXT_PRIMARY = Color.rgb(241, 243, 247);
    private static final int TEXT_MUTED = Color.rgb(165, 168, 178);
    private static final int ACCENT_COLOR = Color.rgb(169, 151, 242);

    private LinearLayout list, actionDock, colorPickerCard;
    private EditText host, detailEditor;
    private TextView status, title, caption, detailBody, detailSyncStatus;
    private View linkPanel;
    private Button add, connectBtn;
    private SwipeRefreshLayout swipe;
    private ScrollView pageScroll;
    private JSONArray notes;
    private String openNoteId;
    private String connectedHost = "";
    private boolean connecting;
    private boolean editingNote;
    private boolean colorPickerOpen;

    private int dp(float value) { return (int) (value * getResources().getDisplayMetrics().density + 0.5f); }
    private int invertedColor(int color) { return Color.rgb(255 - Color.red(color), 255 - Color.green(color), 255 - Color.blue(color)); }
    private TextView label(String text, int size) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(size);
        t.setTextColor(TEXT_PRIMARY);
        return t;
    }
    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }
    private GradientDrawable bordered(int color, int radius, int strokeColor, int strokeDp) {
        GradientDrawable d = rounded(color, radius);
        d.setStroke(dp(strokeDp), strokeColor);
        return d;
    }
    private Drawable materialSurface(int color, int radius, int strokeColor, int strokeDp) {
        GradientDrawable content = bordered(color, radius, strokeColor, strokeDp);
        return new RippleDrawable(ColorStateList.valueOf(Color.argb(70, 171, 199, 255)), content, null);
    }
    private void styleHeaderButton(Button button) {
        button.setTextColor(TEXT_PRIMARY);
        button.setPadding(dp(14), dp(4), dp(14), dp(4));
        button.setBackground(materialSurface(BUTTON_BG, 18, BUTTON_BORDER, 1));
        button.setElevation(dp(2));
    }

    public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(BG_COLOR);
        getWindow().setNavigationBarColor(BG_COLOR);
        notes = ClientData.load(this);
        build();
        render();
    }

    private void build() {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(BG_COLOR);
        swipe = new SwipeRefreshLayout(this);
        swipe.setColorSchemeColors(ACCENT_COLOR);
        pageScroll = new ScrollView(this);
        pageScroll.setFillViewport(true);
        pageScroll.setVerticalFadingEdgeEnabled(true);
        pageScroll.setFadingEdgeLength(dp(28));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(10), dp(18), dp(96));
        root.setBackgroundColor(BG_COLOR);
        pageScroll.addView(root);
        swipe.addView(pageScroll);
        frame.addView(swipe, new FrameLayout.LayoutParams(-1, -1));
        setContentView(frame);
        swipe.setOnRefreshListener(this::refreshFromGesture);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        title = label("Monote", 26);
        title.setTypeface(null, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        Button about = new Button(this);
        about.setText("About"); about.setAllCaps(false); styleHeaderButton(about); about.setOnClickListener(v -> showAbout());
        header.addView(about);
        root.addView(header);
        caption = label("Your private notes, synced when you choose.", 14);
        caption.setTextColor(TEXT_MUTED);
        caption.setPadding(0, 0, 0, dp(14));
        root.addView(caption);

        LinearLayout link = new LinearLayout(this);
        link.setOrientation(LinearLayout.VERTICAL);
        link.setPadding(dp(14), dp(10), dp(14), dp(10));
        link.setBackground(bordered(SURFACE_COLOR, 12, BORDER_COLOR, 1));
        linkPanel = link;
        root.addView(link);

        LinearLayout serverRow = new LinearLayout(this);
        serverRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView serverLabel = label("Server :", 14);
        serverLabel.setTypeface(null, Typeface.BOLD);
        serverRow.addView(serverLabel, new LinearLayout.LayoutParams(-2, -2));
        host = new EditText(this);
        host.setSingleLine(true);
        host.setHint("Server IP");
        host.setHintTextColor(TEXT_MUTED);
        host.setTextColor(TEXT_PRIMARY);
        String savedIp = getPreferences(0).getString("host_ip", "");
        connectedHost = savedIp.trim();
        host.setText(savedIp);
        host.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable s) { updateConnectButton(); }
        });
        LinearLayout.LayoutParams hostParams = new LinearLayout.LayoutParams(0, -2, 1);
        hostParams.setMargins(dp(8), 0, dp(6), 0);
        serverRow.addView(host, hostParams);

        connectBtn = new Button(this);
        connectBtn.setText("⇌");
        connectBtn.setTextSize(17);
        connectBtn.setContentDescription("Connect");
        connectBtn.setAllCaps(false);
        connectBtn.setPadding(0, 0, 0, 0);
        connectBtn.setElevation(dp(2));
        connectBtn.setOnClickListener(v -> connectServer());
        LinearLayout.LayoutParams connParams = new LinearLayout.LayoutParams(dp(42), dp(40));
        connParams.setMargins(0, 0, dp(4), 0);
        serverRow.addView(connectBtn, connParams);
        updateConnectButton();

        Button discover = new Button(this);
        discover.setText("⌕");
        discover.setTextSize(20);
        discover.setContentDescription("Discover");
        discover.setTextColor(TEXT_PRIMARY);
        discover.setBackground(materialSurface(BUTTON_BG, 10, BUTTON_BORDER, 1));
        discover.setElevation(dp(2));
        discover.setAllCaps(false);
        discover.setPadding(0, 0, 0, 0);
        discover.setOnClickListener(v -> discover());
        serverRow.addView(discover, new LinearLayout.LayoutParams(dp(42), dp(40)));
        link.addView(serverRow);

        status = label("Open a note to Push or Pull it from Monote Server.", 12);
        status.setTextColor(TEXT_MUTED);
        status.setPadding(dp(2), dp(6), dp(2), 0);
        link.addView(status);

        add = new Button(this);
        add.setText("+");
        add.setTextSize(20);
        add.setTextColor(TEXT_PRIMARY);
        add.setBackground(materialSurface(BUTTON_BG, 12, BUTTON_BORDER, 1));
        add.setElevation(dp(2));
        add.setContentDescription("Add note");
        add.setAllCaps(false);
        add.setOnClickListener(v -> addNewNote());
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-1, -2);
        ap.setMargins(0, dp(12), 0, dp(12));
        root.addView(add, ap);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list);

        actionDock = new LinearLayout(this);
        actionDock.setGravity(Gravity.CENTER);
        actionDock.setVisibility(View.GONE);
        actionDock.setPadding(dp(8), dp(6), dp(8), dp(6));
        actionDock.setBackground(bordered(Color.argb(235, 36, 39, 49), 28, BORDER_COLOR, 1));
        HorizontalScrollView dockScroll = new HorizontalScrollView(this);
        dockScroll.setHorizontalScrollBarEnabled(false);
        dockScroll.setFillViewport(true);
        dockScroll.addView(actionDock);
        FrameLayout.LayoutParams dpParams = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        dpParams.setMargins(dp(12), dp(2), dp(12), dp(14));
        frame.addView(dockScroll, dpParams);
    }

    private void showAbout() {
        String version = "1.1.1";
        try { version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) {}
        final String currentVersion = version;
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("About Monote")
                .setMessage("Version " + currentVersion).setPositiveButton("Check for updates", null)
                .setNegativeButton("Close", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> checkForUpdate(currentVersion)));
        dialog.show();
    }

    private void checkForUpdate(String currentVersion) {
        Toast.makeText(this, "Checking for updates…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String latest = null;
            try {
                HttpURLConnection connection = (HttpURLConnection) new URL("https://api.github.com/repos/zmata535-dev/Monote/releases/latest").openConnection();
                connection.setConnectTimeout(5000); connection.setReadTimeout(5000);
                connection.setRequestProperty("Accept", "application/vnd.github+json");
                connection.setRequestProperty("User-Agent", "Monote-Android-Client");
                java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
                byte[] buffer = new byte[4096]; int count;
                while ((count = connection.getInputStream().read(buffer)) != -1 && output.size() < 65536) output.write(buffer, 0, count);
                JSONObject release = new JSONObject(output.toString("UTF-8"));
                latest = release.optString("tag_name", "").replaceFirst("^v", "");
                connection.disconnect();
            } catch (Exception ignored) {}
            String found = latest;
            runOnUiThread(() -> {
                if (found == null || found.isEmpty()) { Toast.makeText(this, "Could not check for updates.", Toast.LENGTH_LONG).show(); return; }
                boolean newer = compareVersions(found, currentVersion) > 0;
                new AlertDialog.Builder(this).setTitle("Monote update")
                        .setMessage(newer ? "Version " + found + " is available." : "You have the latest version (" + currentVersion + ").")
                        .setPositiveButton(newer ? "Open release" : "Close", (d, w) -> { if (newer) startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/zmata535-dev/Monote/releases/latest"))); })
                        .setNegativeButton("Close", null).show();
            });
        }, "monote-update-check").start();
    }

    private int compareVersions(String a, String b) {
        String[] left = a.split("\\."), right = b.split("\\.");
        for (int i = 0; i < Math.max(left.length, right.length); i++) {
            int x = i < left.length ? parseVersionPart(left[i]) : 0, y = i < right.length ? parseVersionPart(right[i]) : 0;
            if (x != y) return Integer.compare(x, y);
        }
        return 0;
    }
    private int parseVersionPart(String part) { try { return Integer.parseInt(part.replaceAll("[^0-9].*$", "")); } catch (Exception ignored) { return 0; } }

    private void updateConnectButton() {
        if (connectBtn == null || host == null) return;
        String current = host.getText().toString().trim();
        boolean canConnect = !connecting && !current.isEmpty() && !current.equalsIgnoreCase(connectedHost);
        connectBtn.setEnabled(canConnect);
        connectBtn.setTextColor(canConnect ? TEXT_PRIMARY : TEXT_MUTED);
        connectBtn.setBackground(materialSurface(canConnect ? BUTTON_BG : BUTTON_BG_DISABLED, 10,
                canConnect ? BUTTON_BORDER : BUTTON_BORDER_DISABLED, 1));
    }

    private void connectServer() {
        String ip = host.getText().toString().trim();
        if (connecting || ip.isEmpty()) return;
        connecting = true;
        updateConnectButton();
        status.setText("Connecting to Monote Server…");
        int port = getPreferences(0).getInt("host_port", 45455);
        new Thread(() -> {
            try {
                LanSync.request(ip, port, false, new JSONArray());
                runOnUiThread(() -> {
                    connecting = false;
                    connectedHost = ip;
                    getPreferences(0).edit().putString("host_ip", ip).apply();
                    updateConnectButton();
                    status.setText("Connected to " + ip + ":" + port + ".");
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    connecting = false;
                    updateConnectButton();
                    status.setText("Connect failed: " + e.getMessage());
                });
            }
        }, "monote-connect").start();
    }

    private void discover() {
        status.setText("Searching for Monote Server…");
        LanSync.discover(this, (ip, port) -> runOnUiThread(() -> {
            if (ip == null) {
                status.setText("No server found. Enter its IP address and try again.");
                return;
            }
            connectedHost = ip.trim();
            host.setText(ip);
            getPreferences(0).edit().putString("host_ip", ip).putInt("host_port", port).apply();
            updateConnectButton();
            status.setText("Found Monote Server at " + ip + ":" + port);
        }));
    }

    private void refreshFromGesture() {
        String ip = host.getText().toString().trim();
        if (ip.isEmpty()) {
            notes = ClientData.load(this);
            render();
            swipe.setRefreshing(false);
            status.setText("Refreshed local notes.");
        } else refreshAll();
    }

    private void refreshAll() {
        String ip = host.getText().toString().trim();
        if (ip.isEmpty()) {
            status.setText("Enter a server IP first.");
            swipe.setRefreshing(false);
            return;
        }
        int port = getPreferences(0).getInt("host_port", 45455);
        getPreferences(0).edit().putString("host_ip", ip).apply();
        status.setText("Refreshing notes from Monote Server…");
        new Thread(() -> {
            try {
                JSONArray remoteNotes = LanSync.request(ip, port, false, new JSONArray());
                runOnUiThread(() -> {
                    swipe.setRefreshing(false);
                    applyRefreshWithConflicts(remoteNotes);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    status.setText("Sync failed: " + e.getMessage());
                    swipe.setRefreshing(false);
                });
            }
        }, "monote-sync-all").start();
    }

    private void applyRefreshWithConflicts(JSONArray remoteNotes) {
        JSONArray current = ClientData.load(this);
        Map<String, JSONObject> byId = new HashMap<>();
        for (int i = 0; i < current.length(); i++) {
            JSONObject n = current.optJSONObject(i);
            if (n != null) byId.put(n.optString("id"), n);
        }
        int added = 0;
        JSONArray additions = new JSONArray();
        Set<String> acceptedDeletes = new HashSet<>();
        Set<String> serverIds = new HashSet<>();
        List<JSONObject[]> conflicts = new ArrayList<>();
        for (int i = 0; i < remoteNotes.length(); i++) {
            JSONObject remote = remoteNotes.optJSONObject(i);
            if (remote == null) continue;
            String id = remote.optString("id");
            serverIds.add(id);
            JSONObject local = byId.get(id);
            if (local == null) {
                if (!remote.optBoolean("deleted", false)) {
                    additions.put(remote);
                    added++;
                }
            } else if (local.optBoolean("delete_requested", false) && remote.optBoolean("deleted", false)) {
                acceptedDeletes.add(id);
                byId.remove(id);
            } else if (local.optLong("updated_at", 0) != remote.optLong("updated_at", 0)) {
                conflicts.add(new JSONObject[] { local, remote });
            }
        }
        for (int i = 0; i < current.length(); i++) {
            JSONObject local = current.optJSONObject(i);
            if (local != null && local.optBoolean("delete_requested", false)
                    && !serverIds.contains(local.optString("id"))) acceptedDeletes.add(local.optString("id"));
        }
        if (!acceptedDeletes.isEmpty()) {
            JSONArray kept = new JSONArray();
            for (int i = 0; i < current.length(); i++) {
                JSONObject local = current.optJSONObject(i);
                if (local != null && !acceptedDeletes.contains(local.optString("id"))) kept.put(local);
            }
            current = kept;
            ClientData.save(this, current);
            if (acceptedDeletes.contains(openNoteId)) {
                openNoteId = null;
                editingNote = false;
                colorPickerOpen = false;
                status.setText("Unapproved deletion requests with no server copy were discarded.");
            }
        }
        if (additions.length() > 0) {
            notes = ClientData.mergeSaved(this, additions);
        } else {
            notes = current;
        }
        if (conflicts.isEmpty()) {
            status.setText(added > 0 ? ("Refreshed: " + added + " added.") : "Refreshed notes from Monote Server.");
            render();
            return;
        }
        promptConflict(conflicts, 0, added, 0, 0);
    }

    private String formatTimestamp(long ms) {
        if (ms <= 0) return "unknown";
        return DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date(ms));
    }

    private void promptConflict(List<JSONObject[]> conflicts, int index, int added, int replaced, int kept) {
        if (index >= conflicts.size()) {
            status.setText("Refreshed: " + added + " added, " + replaced + " replaced, " + kept + " kept.");
            render();
            return;
        }
        JSONObject local = conflicts.get(index)[0];
        JSONObject remote = conflicts.get(index)[1];
        String text = local.optString("text");
        String firstLine = text.split("\n", 2)[0];
        String titleText = firstLine.isEmpty() ? "New note" : firstLine;
        String serverInfo = remote.optBoolean("deleted", false)
                ? "Deleted on server"
                : ("Server: " + formatTimestamp(remote.optLong("updated_at", 0)));
        String message = "Replace \"" + titleText + "\" with the server version?\n\nLocal: "
                + formatTimestamp(local.optLong("updated_at", 0)) + "\n" + serverInfo;
        new AlertDialog.Builder(this)
                .setTitle("Note Timestamp Conflict (" + (index + 1) + "/" + conflicts.size() + ")")
                .setMessage(message)
                .setCancelable(false)
                .setNegativeButton("Keep local", (d, w) -> promptConflict(conflicts, index + 1, added, replaced, kept + 1))
                .setPositiveButton("Replace", (d, w) -> {
                    notes = replaceLocalNote(remote.optString("id"), remote);
                    promptConflict(conflicts, index + 1, added, replaced + 1, kept);
                })
                .show();
    }

    private JSONObject findIn(JSONArray all, String id) {
        for (int i = 0; i < all.length(); i++) {
            JSONObject n = all.optJSONObject(i);
            if (n != null && id.equals(n.optString("id"))) return n;
        }
        return null;
    }

    private JSONArray replaceLocalNote(String id, JSONObject replacement) {
        JSONArray current = ClientData.load(this), updated = new JSONArray();
        boolean found = false;
        for (int i = 0; i < current.length(); i++) {
            JSONObject n = current.optJSONObject(i);
            if (n != null && id.equals(n.optString("id"))) {
                updated.put(replacement);
                found = true;
            } else if (n != null) updated.put(n);
        }
        if (!found) updated.put(replacement);
        ClientData.save(this, updated);
        return updated;
    }

    private void syncOpenNote(boolean push) {
        String id = openNoteId;
        if (editingNote) saveCurrentEdit(id);
        JSONObject selected = id == null ? null : find(id);
        if (selected == null) { detailSyncStatus.setText("Open a note first."); return; }
        String ip = host.getText().toString().trim();
        if (ip.isEmpty()) { detailSyncStatus.setText("Enter a server IP first."); return; }
        int port = getPreferences(0).getInt("host_port", 45455);
        getPreferences(0).edit().putString("host_ip", ip).apply();
        detailSyncStatus.setText(push ? "Pushing this note…" : "Pulling this note…");
        JSONObject snapshot;
        try { snapshot = new JSONObject(selected.toString()); snapshot.remove("sync_status"); }
        catch (JSONException e) { detailSyncStatus.setText("This note could not be read."); return; }
        new Thread(() -> {
            try {
                JSONArray incoming = push ? new JSONArray().put(snapshot) : new JSONArray();
                JSONArray remote = LanSync.request(ip, port, push, incoming);
                JSONObject canonical = findIn(remote, id);
                if (push) {
                    if (canonical != null && canonical.optBoolean("deleted", false)) {
                        JSONArray updated = replaceLocalNote(id, canonical);
                        runOnUiThread(() -> {
                            notes = updated;
                            openNoteId = null;
                            editingNote = false;
                            colorPickerOpen = false;
                            render();
                            status.setText("This note was deleted on Monote Server.");
                        });
                    } else if (canonical == null && snapshot.optBoolean("delete_requested", false)) {
                        JSONArray current = ClientData.load(this), updated = new JSONArray();
                        for (int i = 0; i < current.length(); i++) {
                            JSONObject local = current.optJSONObject(i);
                            if (local != null && !id.equals(local.optString("id"))) updated.put(local);
                        }
                        ClientData.save(this, updated);
                        runOnUiThread(() -> {
                            notes = updated;
                            openNoteId = null;
                            editingNote = false;
                            colorPickerOpen = false;
                            render();
                            status.setText("Unapproved note was discarded.");
                        });
                    } else {
                        runOnUiThread(() -> {
                            try { selected.put("sync_status", "Waiting for accept"); ClientData.save(this, notes); }
                            catch (JSONException ignored) {}
                            render();
                            if (detailSyncStatus != null)
                                detailSyncStatus.setText("Pushed; waiting for server confirmation.");
                        });
                    }
                    return;
                }
                if (canonical == null) {
                    if (snapshot.optBoolean("delete_requested", false)) {
                        JSONArray current = ClientData.load(this), updated = new JSONArray();
                        for (int i = 0; i < current.length(); i++) {
                            JSONObject local = current.optJSONObject(i);
                            if (local != null && !id.equals(local.optString("id"))) updated.put(local);
                        }
                        ClientData.save(this, updated);
                        runOnUiThread(() -> {
                            notes = updated;
                            openNoteId = null;
                            editingNote = false;
                            colorPickerOpen = false;
                            render();
                            status.setText("Unapproved note was discarded; no server copy exists.");
                        });
                    } else runOnUiThread(() -> detailSyncStatus.setText("No server copy of this note was found."));
                    return;
                }
                if (!canonical.optBoolean("deleted", false)) canonical.put("sync_status", "Pulled");
                JSONArray updated = replaceLocalNote(id, canonical);
                boolean deleted = canonical.optBoolean("deleted", false);
                runOnUiThread(() -> {
                    notes = updated;
                    if (deleted) {
                        openNoteId = null;
                        editingNote = false;
                        colorPickerOpen = false;
                    }
                    render();
                    if (!deleted && detailSyncStatus != null)
                        detailSyncStatus.setText("Pulled this note from Monote Server.");
                    else status.setText("This note was deleted on Monote Server.");
                });
            } catch (Exception e) {
                runOnUiThread(() -> { if (detailSyncStatus != null) detailSyncStatus.setText("Sync failed: " + e.getMessage()); });
            }
        }, "monote-sync-note").start();
    }

    private JSONObject find(String id) {
        for (int i = 0; i < notes.length(); i++) {
            JSONObject n = notes.optJSONObject(i);
            if (n != null && id.equals(n.optString("id"))) return n;
        }
        return null;
    }

    private void persist() { notes = ClientData.mergeSaved(this, notes); }

    private void render() {
        list.removeAllViews();
        notes = ClientData.load(this);
        JSONObject opened = openNoteId == null ? null : find(openNoteId);
        if (opened != null && opened.optBoolean("deleted", false) && !opened.optBoolean("delete_requested", false)) {
            openNoteId = null;
            opened = null;
            editingNote = false;
            colorPickerOpen = false;
        }
        boolean detail = opened != null;
        title.setVisibility(detail ? View.GONE : View.VISIBLE);
        caption.setVisibility(detail ? View.GONE : View.VISIBLE);
        linkPanel.setVisibility(detail ? View.GONE : View.VISIBLE);
        add.setVisibility(detail ? View.GONE : View.VISIBLE);
        actionDock.setVisibility(detail ? View.VISIBLE : View.GONE);
        if (detail) { renderDetail(opened); return; }

        JSONArray visible = ClientData.visible(notes);
        if (visible.length() == 0) {
            TextView empty = label("No notes yet. Add one, or pull from Monote Server.", 15);
            empty.setTextColor(TEXT_MUTED);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(32), 0, dp(32));
            list.addView(empty);
            return;
        }
        for (int i = 0; i < visible.length(); i++) {
            JSONObject note = visible.optJSONObject(i);
            if (note == null) continue;
            String id = note.optString("id"), color = note.optString("color", ClientData.COLORS[1]);
            int cardColor;
            try { cardColor = Color.parseColor(color); }
            catch (Exception ex) { cardColor = Color.parseColor(ClientData.COLORS[1]); }
            LinearLayout card = new LinearLayout(this);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(dp(14), dp(12), dp(14), dp(12));
            card.setBackground(rounded(cardColor, 10));
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
            cp.setMargins(0, 0, 0, dp(8));
            list.addView(card, cp);

            String body = note.optString("text");
            String[] lines = body.split("\n", -1);
            LinearLayout copy = new LinearLayout(this);
            copy.setOrientation(LinearLayout.VERTICAL);
            card.setOnClickListener(v -> {
                openNoteId = id;
                editingNote = false;
                colorPickerOpen = false;
                render();
                pageScroll.post(() -> pageScroll.scrollTo(0, 0));
            });
            card.setOnLongClickListener(v -> { copyNote(body); return true; });
            TextView heading = label((note.optBoolean("delete_requested", false) ? "❌ " : "") + (lines.length > 0 && !lines[0].isEmpty() ? lines[0] : "New note"), 16);
            heading.setTextColor(invertedColor(cardColor));
            heading.setTypeface(null, Typeface.BOLD);
            copy.addView(heading);
            String preview = lines.length > 1 ? String.join("\n", Arrays.copyOfRange(lines, 1, Math.min(lines.length, 3))).trim() : "";
            TextView excerpt = label(preview.isEmpty() ? "Open note" : preview, 13);
            excerpt.setTextColor(invertedColor(cardColor));
            excerpt.setMaxLines(2);
            copy.addView(excerpt);
            String syncState = note.optString("sync_status", "");
            if (!syncState.isEmpty()) {
                TextView sync = label(syncState, 10);
                sync.setTextColor(Color.rgb(207, 210, 218));
                sync.setPadding(dp(6), dp(2), dp(6), dp(2));
                sync.setBackground(bordered(Color.rgb(21, 23, 30), 5, Color.rgb(43, 46, 55), 1));
                copy.addView(sync);
            }
            card.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));

            if (note.optBoolean("pinned", false)) {
                TextView pin = label("★", 18);
                pin.setTextColor(ACCENT_COLOR);
                pin.setContentDescription("Pinned note");
                card.addView(pin);
            } else if (note.optBoolean("marked", false) || (note.has("marker_line") && !note.isNull("marker_line"))) {
                TextView marker = label("⚑", 18);
                marker.setTextColor(Color.rgb(53, 208, 127));
                card.addView(marker);
            }
        }
    }

    private void renderDetail(JSONObject note) {
        String id = note.optString("id");
        String noteColorHex = note.optString("color", ClientData.COLORS[1]);
        int noteColor;
        try { noteColor = Color.parseColor(noteColorHex); }
        catch (Exception ex) { noteColor = Color.parseColor(ClientData.COLORS[1]); }

        if (colorPickerOpen) {
            colorPickerCard = new LinearLayout(this);
            colorPickerCard.setOrientation(LinearLayout.VERTICAL);
            colorPickerCard.setPadding(dp(12), dp(10), dp(12), dp(10));
            colorPickerCard.setBackground(bordered(SURFACE_COLOR, 10, BORDER_COLOR, 1));
            TextView header = label("NOTE COLOR", 11);
            header.setTypeface(null, Typeface.BOLD);
            header.setTextColor(TEXT_MUTED);
            header.setPadding(0, 0, 0, dp(8));
            colorPickerCard.addView(header);

            LinearLayout swatches = new LinearLayout(this);
            swatches.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = 0; i < ClientData.COLORS.length; i++) {
                final int idx = i;
                String hex = ClientData.COLORS[i];
                View swatch = new View(this);
                boolean active = hex.equalsIgnoreCase(noteColorHex);
                swatch.setBackground(bordered(Color.parseColor(hex), 8, active ? ACCENT_COLOR : BORDER_COLOR, active ? 3 : 1));
                swatch.setContentDescription(ClientData.COLOR_NAMES[i]);
                swatch.setOnClickListener(v -> { colorPickerOpen = false; applyColor(id, idx); });
                LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(dp(30), dp(30));
                sp.setMargins(0, 0, dp(8), 0);
                swatches.addView(swatch, sp);
            }
            HorizontalScrollView swatchScroll = new HorizontalScrollView(this);
            swatchScroll.setHorizontalScrollBarEnabled(false);
            swatchScroll.addView(swatches);
            colorPickerCard.addView(swatchScroll);
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
            cp.setMargins(0, 0, 0, dp(10));
            list.addView(colorPickerCard, cp);
        }

        LinearLayout paper = new LinearLayout(this);
        paper.setOrientation(LinearLayout.VERTICAL);
        paper.setPadding(dp(18), dp(18), dp(18), dp(18));
        paper.setBackground(rounded(noteColor, 12));
        int noteTextColor = invertedColor(noteColor);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, -2);
        pp.setMargins(0, dp(4), 0, dp(10));
        list.addView(paper, pp);

        if (editingNote) {
            detailEditor = new EditText(this);
            detailEditor.setHint("Write a note…");
            detailEditor.setHintTextColor(TEXT_MUTED);
            detailEditor.setTextColor(noteTextColor);
            detailEditor.setTextSize(17);
            detailEditor.setBackground(null);
            detailEditor.setGravity(Gravity.TOP | Gravity.START);
            detailEditor.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            detailEditor.setMinLines(8);
            detailEditor.setText(note.optString("text"));
            detailEditor.setSelection(detailEditor.getText().length());
            addEditorWithMarker(paper, detailEditor, note);
            detailBody = null;
        } else {
            detailBody = label(note.optString("text"), 17);
            detailBody.setTextColor(noteTextColor);
            detailBody.setTextIsSelectable(true);
            detailBody.setGravity(Gravity.TOP | Gravity.START);
            detailBody.setText(markedBody(note));
            paper.addView(detailBody, new LinearLayout.LayoutParams(-1, -2));
            detailEditor = null;
        }

        detailSyncStatus = label("Push or Pull this note from Monote Server.", 12);
        detailSyncStatus.setTextColor(TEXT_MUTED);
        detailSyncStatus.setPadding(dp(10), dp(8), dp(10), dp(8));
        detailSyncStatus.setBackground(bordered(SURFACE_COLOR, 8, BORDER_COLOR, 1));
        list.addView(detailSyncStatus, new LinearLayout.LayoutParams(-1, -2));

        actionDock.removeAllViews();
        actionDock.addView(floatingIconButton(R.drawable.ic_arrow_back, "Back to notes", () -> {
            if (editingNote) saveCurrentEdit(id);
            editingNote = false;
            colorPickerOpen = false;
            openNoteId = null;
            render();
        }));
        boolean deleteRequested = note.optBoolean("delete_requested", false);
        if (editingNote && !deleteRequested) {
            actionDock.addView(floatingButton("✓", "Save", () -> { saveCurrentEdit(id); editingNote = false; render(); }));
            actionDock.addView(floatingButton("✕", "Cancel", () -> cancelEdit(id)));
        } else if (!deleteRequested) {
            actionDock.addView(floatingButton("✎", "Edit", () -> { editingNote = true; render(); }));
            actionDock.addView(floatingButton("❐", "Copy note", () -> copyNote(note.optString("text"))));
        }
        actionDock.addView(floatingIconButton(R.drawable.ic_cloud_upload, "Push note", () -> syncOpenNote(true)));
        actionDock.addView(floatingIconButton(R.drawable.ic_cloud_download, "Pull note", () -> syncOpenNote(false)));
        if (deleteRequested) {
            detailSyncStatus.setText("Deletion request pending. Push to request server approval, or Pull to restore the server copy.");
        } else {
            actionDock.addView(floatingIconButton(note.optBoolean("pinned", false) ? R.drawable.ic_keep_off : R.drawable.ic_push_pin, note.optBoolean("pinned", false) ? "Unpin note" : "Pin note", () -> togglePin(id)));
            boolean hasMarker = note.has("marker_line") && !note.isNull("marker_line");
            actionDock.addView(floatingButton("⚑", "Mark line", () -> setMarker(id)));
            if (hasMarker) actionDock.addView(floatingButton("↧", "Go to mark", () -> goToMarker(id)));
            actionDock.addView(floatingIconButton(R.drawable.ic_palette, "Choose note color", () -> { colorPickerOpen = !colorPickerOpen; render(); }));
            actionDock.addView(floatingIconButton(R.drawable.ic_delete, "Delete", () -> remove(id)));
        }
    }

    private void copyNote(String text) {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("Monote", text == null ? "" : text));
            Toast.makeText(this, "Copied note to clipboard", Toast.LENGTH_SHORT).show();
        }
    }

    private void addNewNote() {
        JSONObject created = ClientData.changed(this, null, "", ClientData.COLORS[1], false);
        notes = ClientData.merge(notes, new JSONArray().put(created));
        persist();
        openNoteId = created.optString("id");
        editingNote = true;
        colorPickerOpen = false;
        render();
    }

    private void saveCurrentEdit(String id) {
        if (detailEditor == null) return;
        JSONObject n = find(id);
        if (n == null) return;
        String value = detailEditor.getText().toString();
        JSONObject changed = ClientData.changed(this, id, value, n.optString("color", ClientData.COLORS[1]), false);
        notes = ClientData.merge(notes, new JSONArray().put(changed));
        persist();
    }

    private void cancelEdit(String id) {
        JSONObject note = find(id);
        if (note != null && detailEditor != null && detailEditor.getText().toString().trim().isEmpty()) {
            JSONArray current = ClientData.load(this), kept = new JSONArray();
            for (int i = 0; i < current.length(); i++) {
                JSONObject item = current.optJSONObject(i);
                if (item != null && !id.equals(item.optString("id"))) kept.put(item);
            }
            ClientData.save(this, kept);
            notes = kept;
            openNoteId = null;
        }
        editingNote = false;
        colorPickerOpen = false;
        render();
    }

    private void togglePin(String id) {
        JSONObject n = find(id);
        if (n == null) return;
        JSONObject changed = ClientData.changed(this, id, n.optString("text"), n.optString("color", ClientData.COLORS[1]), false);
        try { changed.put("pinned", !n.optBoolean("pinned", false)); } catch (JSONException ignored) {}
        notes = ClientData.merge(notes, new JSONArray().put(changed));
        persist();
        render();
    }

    private CharSequence markedBody(JSONObject note) {
        String text = note.optString("text");
        if (!note.has("marker_line")) return text;
        int target = note.optInt("marker_line", -1), start = 0;
        for (int i = 0; i < target && start < text.length(); i++) {
            int newline = text.indexOf('\n', start);
            if (newline < 0) return text;
            start = newline + 1;
        }
        int end = text.indexOf('\n', start);
        if (end < 0) end = text.length(); else end++;
        if (target < 0 || start >= end) return text;
        SpannableStringBuilder marked = new SpannableStringBuilder(text);
        marked.insert(start, "⚑ ");
        marked.setSpan(new ForegroundColorSpan(Color.rgb(53, 208, 127)), start, start + 1, SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE);
        marked.setSpan(new BackgroundColorSpan(Color.argb(48, 53, 208, 127)), start, end + 2, SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE);
        return marked;
    }

    private void addEditorWithMarker(LinearLayout paper, EditText editor, JSONObject note) {
        boolean hasMarker = note.has("marker_line") && !note.isNull("marker_line");
        editor.setPadding(hasMarker ? dp(34) : dp(12), dp(8), dp(8), dp(8));
        FrameLayout host = new FrameLayout(this);
        host.addView(editor, new FrameLayout.LayoutParams(-1, -2));
        if (hasMarker) {
            TextView flag = label("⚑", 18);
            flag.setTextColor(Color.rgb(53, 208, 127));
            flag.setGravity(Gravity.CENTER);
            flag.setContentDescription("Marked line");
            FrameLayout.LayoutParams fp = new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.TOP | Gravity.LEFT);
            fp.leftMargin = dp(2);
            host.addView(flag, fp);
            Runnable placeFlag = () -> {
                android.text.Layout layout = editor.getLayout();
                if (layout == null) return;
                int target = Math.max(0, note.optInt("marker_line", 0));
                int start = 0;
                String text = editor.getText().toString();
                for (int i = 0; i < target; i++) {
                    int newline = text.indexOf('\n', start);
                    if (newline < 0) { start = text.length(); break; }
                    start = newline + 1;
                }
                int line = layout.getLineForOffset(Math.min(start, text.length()));
                int y = editor.getTop() + editor.getPaddingTop() + layout.getLineTop(line) - editor.getScrollY();
                fp.topMargin = Math.max(0, y + (layout.getLineBottom(line) - layout.getLineTop(line) - dp(26)) / 2);
                flag.setLayoutParams(fp);
            };
            editor.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> placeFlag.run());
            editor.setOnScrollChangeListener((v, sx, sy, osx, osy) -> placeFlag.run());
            host.post(placeFlag);
        }
        paper.addView(host, new LinearLayout.LayoutParams(-1, -2));
    }

    private int currentBodyLine() {
        if (editingNote && detailEditor != null) {
            int pos = Math.max(0, detailEditor.getSelectionStart());
            String text = detailEditor.getText().toString();
            int line = 0;
            for (int i = 0; i < Math.min(pos, text.length()); i++) if (text.charAt(i) == '\n') line++;
            return line;
        }
        if (detailBody == null || detailBody.getLayout() == null) return 0;
        int[] scrollPos = new int[2], bodyPos = new int[2];
        pageScroll.getLocationInWindow(scrollPos);
        detailBody.getLocationInWindow(bodyPos);
        int localY = Math.max(0, scrollPos[1] - bodyPos[1]);
        android.text.Layout layout = detailBody.getLayout();
        int offset = layout.getLineStart(layout.getLineForVertical(localY));
        String text = detailBody.getText().toString();
        int line = 0;
        for (int i = 0; i < Math.min(offset, text.length()); i++) if (text.charAt(i) == '\n') line++;
        return line;
    }

    private void setMarker(String id) {
        if (editingNote) saveCurrentEdit(id);
        JSONObject n = find(id);
        if (n == null) return;
        int line = currentBodyLine();
        JSONObject changed = ClientData.changed(this, id, n.optString("text"), n.optString("color", ClientData.COLORS[1]), false);
        try { changed.put("marker_line", line); changed.put("marked", true); } catch (JSONException ignored) {}
        notes = ClientData.merge(notes, new JSONArray().put(changed));
        persist();
        render();
        pageScroll.post(() -> scrollToMarker(line));
    }

    private void goToMarker(String id) {
        JSONObject n = find(id);
        if (n == null || !n.has("marker_line")) {
            Toast.makeText(this, "No marker set for this note", Toast.LENGTH_SHORT).show();
            return;
        }
        scrollToMarker(n.optInt("marker_line", 0));
    }

    private void scrollToMarker(int target) {
        TextView targetView = editingNote ? detailEditor : detailBody;
        if (targetView == null || targetView.getLayout() == null) return;
        android.text.Layout layout = targetView.getLayout();
        String text = targetView.getText().toString();
        int logical = 0, visual = 0;
        for (; visual < layout.getLineCount(); visual++) {
            int start = layout.getLineStart(visual);
            if (logical >= target) break;
            int end = layout.getLineEnd(visual);
            for (int i = start; i < Math.min(end, text.length()); i++) if (text.charAt(i) == '\n') logical++;
        }
        int[] scrollPos = new int[2], bodyPos = new int[2];
        pageScroll.getLocationInWindow(scrollPos);
        targetView.getLocationInWindow(bodyPos);
        int bodyTop = pageScroll.getScrollY() + bodyPos[1] - scrollPos[1];
        pageScroll.smoothScrollTo(0, Math.max(0, bodyTop + layout.getLineTop(Math.min(visual, layout.getLineCount() - 1)) - dp(24)));
    }

    private TextView floatingButton(String glyph, String description, Runnable action) {
        TextView button = new TextView(this);
        button.setText(glyph);
        button.setTextSize(19);
        button.setTextColor(TEXT_PRIMARY);
        button.setGravity(Gravity.CENTER);
        button.setPadding(0, 0, 0, 0);
        button.setContentDescription(description);
        button.setBackground(materialSurface(BUTTON_BG, 21, BUTTON_BORDER, 1));
        button.setElevation(dp(3));
        button.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(38), dp(38));
        lp.setMargins(dp(2), 0, dp(2), 0);
        button.setLayoutParams(lp);
        return button;
    }

    private ImageButton floatingIconButton(int icon, String description, Runnable action) {
        ImageButton button = new ImageButton(this);
        button.setImageResource(icon);
        button.setImageTintList(ColorStateList.valueOf(TEXT_PRIMARY));
        button.setScaleType(ImageView.ScaleType.FIT_CENTER);
        button.setPadding(dp(10), dp(10), dp(10), dp(10));
        button.setContentDescription(description);
        button.setBackground(materialSurface(BUTTON_BG, 21, BUTTON_BORDER, 1));
        button.setElevation(dp(3));
        button.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(38), dp(38));
        lp.setMargins(dp(2), 0, dp(2), 0);
        button.setLayoutParams(lp);
        return button;
    }

    private void applyColor(String id, int index) {
        JSONObject n = find(id);
        if (n == null) return;
        JSONObject changed = ClientData.changed(this, id, n.optString("text"), ClientData.COLORS[index], false);
        notes = ClientData.merge(notes, new JSONArray().put(changed));
        persist();
        render();
    }

    private void remove(String id) {
        JSONObject n = find(id);
        if (n == null) return;
        new AlertDialog.Builder(this)
            .setTitle("Delete note?")
            .setMessage("Delete sends a request to Monote Server for approval. If the server is unavailable, the request stays on this device.")
            .setNegativeButton("Keep note", null)
            .setPositiveButton("Delete", (d, w) -> removeConfirmed(id))
            .show();
    }

    private void removeConfirmed(String id) {
        JSONObject n = find(id);
        if (n == null) return;
        JSONObject request = ClientData.changed(this, id, n.optString("text"), n.optString("color"), true);
        try { request.put("delete_requested", true); } catch (JSONException ignored) {}
        notes = ClientData.merge(notes, new JSONArray().put(request));
        persist();
        openNoteId = id;
        editingNote = false;
        colorPickerOpen = false;
        render();
        syncOpenNote(true);
    }
}
