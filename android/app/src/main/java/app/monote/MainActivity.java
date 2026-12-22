package app.monote;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.SpannableStringBuilder;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.os.*;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import org.json.*;
import java.net.*;
import java.util.*;

public class MainActivity extends Activity {
    private static final int BG_COLOR = Color.rgb(25, 27, 34);
    private static final int SURFACE_COLOR = Color.rgb(36, 39, 49);
    private static final int BUTTON_BG = Color.rgb(22, 29, 42);
    private static final int BUTTON_BORDER = Color.rgb(86, 104, 138);
    private static final int BORDER_COLOR = Color.rgb(72, 75, 87);
    private static final int TEXT_PRIMARY = Color.rgb(241, 243, 247);
    private static final int TEXT_MUTED = Color.rgb(165, 168, 178);
    private static final int ACCENT_COLOR = Color.rgb(169, 151, 242);

    private LinearLayout list, actionDock, colorPickerCard;
    private Switch share;
    private TextView status, title, caption, detailBody;
    private EditText detailEditor;
    private View sharePanel;
    private Button add;
    private SwipeRefreshLayout swipe;
    private ScrollView pageScroll;
    private JSONArray notes;
    private int lastPendingCount = -1;
    private String openNoteId;
    private boolean editingNote;
    private boolean colorPickerOpen;
    private String editOriginalText = "";
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable addressRefresh = new Runnable() {
        public void run() {
            if (share != null && share.isChecked()) {
                showShareAddress();
                if (openNoteId == null && NoteData.loadPendingPushes(MainActivity.this).length() != lastPendingCount) {
                    render();
                }
                ui.postDelayed(this, 2500);
            }
        }
    };

    public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(BG_COLOR);
        getWindow().setNavigationBarColor(BG_COLOR);
        notes = NoteData.load(this);
        build();
        render();
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
    }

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
        swipe.setOnRefreshListener(() -> { notes = NoteData.load(this); render(); swipe.setRefreshing(false); });
        setContentView(frame);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        title = label("Monote Server", 26);
        title.setTypeface(null, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        Button about = new Button(this);
        about.setText("About");
        about.setAllCaps(false);
        styleHeaderButton(about);
        about.setOnClickListener(v -> showAbout());
        header.addView(about);
        root.addView(header);
        caption = label("Your notes, shared on your Wi-Fi.", 14);
        caption.setTextColor(TEXT_MUTED);
        caption.setPadding(0, 0, 0, dp(14));
        root.addView(caption);

        LinearLayout shareRow = new LinearLayout(this);
        shareRow.setGravity(Gravity.CENTER_VERTICAL);
        shareRow.setPadding(dp(14), dp(12), dp(14), dp(12));
        shareRow.setBackground(bordered(SURFACE_COLOR, 12, BORDER_COLOR, 1));
        sharePanel = shareRow;
        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        TextView heading = label("Share from this phone", 15);
        heading.setTypeface(null, Typeface.BOLD);
        copy.addView(heading);
        status = label("Clients can push and pull notes while sharing is on.", 12);
        status.setTextColor(TEXT_MUTED);
        copy.addView(status);
        shareRow.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        share = new Switch(this);
        shareRow.addView(share);
        root.addView(shareRow);
        boolean active = getPreferences(0).getBoolean("share", false);
        share.setChecked(active);
        if (active) startShare();
        share.setOnCheckedChangeListener((v, on) -> {
            getPreferences(0).edit().putBoolean("share", on).apply();
            if (on) startShare(); else stopShare();
        });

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
        actionDock.setOrientation(LinearLayout.HORIZONTAL);
        actionDock.setGravity(Gravity.CENTER);
        actionDock.setVisibility(View.GONE);
        actionDock.setPadding(dp(8), dp(6), dp(8), dp(6));
        actionDock.setBackground(bordered(Color.argb(235, 36, 39, 49), 28, BORDER_COLOR, 1));
        HorizontalScrollView dockScroll = new HorizontalScrollView(this);
        dockScroll.setHorizontalScrollBarEnabled(false);
        dockScroll.setFillViewport(true);
        dockScroll.addView(actionDock);
        FrameLayout.LayoutParams dockParams = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        dockParams.setMargins(dp(12), dp(2), dp(12), dp(14));
        frame.addView(dockScroll, dockParams);
    }

    private void showAbout() {
        String version = "1.1.1";
        try { version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) {}
        final String currentVersion = version;
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("About Monote Server")
                .setMessage("Version " + version)
                .setPositiveButton("Check for updates", null)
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
                connection.setRequestProperty("User-Agent", "Monote-Android-Server");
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
            int x = i < left.length ? parseVersionPart(left[i]) : 0;
            int y = i < right.length ? parseVersionPart(right[i]) : 0;
            if (x != y) return Integer.compare(x, y);
        }
        return 0;
    }
    private int parseVersionPart(String part) { try { return Integer.parseInt(part.replaceAll("[^0-9].*$", "")); } catch (Exception ignored) { return 0; } }

    private void startShare() {
        Intent i = new Intent(this, ShareService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
        ui.removeCallbacks(addressRefresh);
        showShareAddress();
        ui.postDelayed(addressRefresh, 2500);
    }
    private void showShareAddress() {
        if (status == null) return;
        String ip = localIp();
        status.setText(ip == null ? "Sharing · Waiting for a local network address…" : "Sharing at " + ip + ":45455\nClients can discover this phone automatically.");
    }
    private String localIp() {
        String fallback = null;
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
                String name = ni.getName().toLowerCase(Locale.ROOT);
                boolean preferred = name.startsWith("wlan") || name.startsWith("wifi") || name.startsWith("eth");
                Enumeration<InetAddress> addresses = ni.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress address = addresses.nextElement();
                    if (address instanceof Inet4Address && !address.isLoopbackAddress() && address.isSiteLocalAddress()) {
                        if (preferred) return address.getHostAddress();
                        if (fallback == null) fallback = address.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {}
        return fallback;
    }
    private void stopShare() {
        ui.removeCallbacks(addressRefresh);
        stopService(new Intent(this, ShareService.class));
        if (status != null) status.setText("Sharing is off. Notes stay on this phone.");
    }
    private void persist() { notes = NoteData.mergeSaved(this, notes); }

    private void render() {
        list.removeAllViews();
        notes = NoteData.load(this);
        JSONObject opened = openNoteId == null ? null : find(openNoteId);
        if (opened != null && opened.optBoolean("deleted", false)) {
            openNoteId = null;
            opened = null;
            editingNote = false;
            colorPickerOpen = false;
        }
        boolean detail = opened != null;
        title.setVisibility(detail ? View.GONE : View.VISIBLE);
        caption.setVisibility(detail ? View.GONE : View.VISIBLE);
        sharePanel.setVisibility(detail ? View.GONE : View.VISIBLE);
        add.setVisibility(detail ? View.GONE : View.VISIBLE);
        actionDock.setVisibility(detail ? View.VISIBLE : View.GONE);
        if (detail) { renderDetail(opened); return; }

        JSONArray pending = NoteData.loadPendingPushes(this);
        lastPendingCount = pending.length();
        if (pending.length() > 0) {
            TextView pushHeader = label("INCOMING PUSHES (" + pending.length() + ")", 12);
            pushHeader.setTypeface(null, Typeface.BOLD);
            pushHeader.setTextColor(ACCENT_COLOR);
            pushHeader.setPadding(dp(2), dp(2), 0, dp(6));
            list.addView(pushHeader);
            for (int i = 0; i < pending.length(); i++) {
                JSONObject pushed = pending.optJSONObject(i);
                if (pushed == null) continue;
                final String pushId = pushed.optString("id");
                String pushText = pushed.optString("text");
                String[] pushLines = pushText.split("\n", -1);
                String pushColor = pushed.optString("color", NoteData.COLORS[1]);

                LinearLayout row = new LinearLayout(this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(12), dp(10), dp(10), dp(10));
                int bgColor;
                try { bgColor = Color.parseColor(pushColor); }
                catch (Exception ex) { bgColor = SURFACE_COLOR; }
                row.setBackground(bordered(bgColor, 10, ACCENT_COLOR, 1));
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
                rp.setMargins(0, 0, 0, dp(8));
                list.addView(row, rp);

                LinearLayout info = new LinearLayout(this);
                info.setOrientation(LinearLayout.VERTICAL);
                boolean deleteRequest = pushed.optBoolean("deleted", false);
                if (!deleteRequest) {
                    TextView waiting = label("WAITING ACCEPT", 10);
                    waiting.setTextColor(Color.rgb(207, 210, 218));
                    waiting.setPadding(dp(6), dp(2), dp(6), dp(2));
                    waiting.setBackground(bordered(Color.rgb(21, 23, 30), 5, Color.rgb(43, 46, 55), 1));
                    info.addView(waiting);
                }
                TextView pTitle = label((deleteRequest ? "❌ DELETE REQUEST · " : "") + (pushLines.length > 0 && !pushLines[0].isEmpty() ? pushLines[0] : "New note"), 15);
                pTitle.setTextColor(invertedColor(bgColor));
                pTitle.setTypeface(null, Typeface.BOLD);
                info.addView(pTitle);
                String pBody = pushLines.length > 1 ? String.join("\n", Arrays.copyOfRange(pushLines, 1, Math.min(pushLines.length, 3))).trim() : "";
                if (!pBody.isEmpty()) {
                    TextView pExcerpt = label(pBody, 12);
                    pExcerpt.setTextColor(invertedColor(bgColor));
                    pExcerpt.setAlpha(0.8f);
                    pExcerpt.setMaxLines(2);
                    info.addView(pExcerpt);
                }
                String sender = pushed.optString("updated_by", "client");
                TextView pMeta = label("From: " + (sender.isEmpty() ? "client" : sender), 11);
                pMeta.setTextColor(TEXT_MUTED);
                info.addView(pMeta);
                row.addView(info, new LinearLayout.LayoutParams(0, -2, 1));

                TextView acceptBtn = new TextView(this);
                acceptBtn.setText("✓");
                acceptBtn.setTextSize(18);
                acceptBtn.setTextColor(TEXT_PRIMARY);
                acceptBtn.setGravity(Gravity.CENTER);
                acceptBtn.setContentDescription("Accept push");
                acceptBtn.setBackground(materialSurface(Color.rgb(37, 77, 50), 19, BUTTON_BORDER, 1));
                acceptBtn.setElevation(dp(2));
                acceptBtn.setOnClickListener(v -> {
                    NoteData.acceptPendingPush(this, pushId);
                    Toast.makeText(this, "Accepted pushed note", Toast.LENGTH_SHORT).show();
                    render();
                });
                LinearLayout.LayoutParams abp = new LinearLayout.LayoutParams(dp(38), dp(38));
                abp.setMargins(dp(8), 0, dp(6), 0);
                row.addView(acceptBtn, abp);

                TextView rejectBtn = new TextView(this);
                rejectBtn.setText("✕");
                rejectBtn.setTextSize(17);
                rejectBtn.setTextColor(TEXT_PRIMARY);
                rejectBtn.setGravity(Gravity.CENTER);
                rejectBtn.setContentDescription("Reject push");
                rejectBtn.setBackground(materialSurface(Color.rgb(102, 43, 43), 19, BUTTON_BORDER, 1));
                rejectBtn.setElevation(dp(2));
                rejectBtn.setOnClickListener(v -> {
                    NoteData.rejectPendingPush(this, pushId);
                    Toast.makeText(this, "Rejected pushed note", Toast.LENGTH_SHORT).show();
                    render();
                });
                row.addView(rejectBtn, new LinearLayout.LayoutParams(dp(38), dp(38)));
            }
        }

        JSONArray visible = NoteData.visible(notes);
        if (visible.length() == 0) {
            TextView empty = label("No notes yet. Add one to get started.", 15);
            empty.setTextColor(TEXT_MUTED);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(36), 0, dp(36));
            list.addView(empty);
            return;
        }
        for (int i = 0; i < visible.length(); i++) {
            JSONObject note = visible.optJSONObject(i);
            if (note == null) continue;
            String id = note.optString("id"), color = note.optString("color", NoteData.COLORS[1]);
            int cardColor;
            try { cardColor = Color.parseColor(color); }
            catch (Exception ex) { cardColor = Color.parseColor(NoteData.COLORS[1]); }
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
            TextView heading = label(lines.length > 0 && !lines[0].isEmpty() ? lines[0] : "New note", 16);
            heading.setTextColor(invertedColor(cardColor));
            heading.setTypeface(null, Typeface.BOLD);
            copy.addView(heading);
            String preview = lines.length > 1 ? String.join("\n", Arrays.copyOfRange(lines, 1, Math.min(lines.length, 3))).trim() : "";
            TextView excerpt = label(preview.isEmpty() ? "Open note" : preview, 13);
            excerpt.setTextColor(invertedColor(cardColor));
            excerpt.setMaxLines(2);
            copy.addView(excerpt);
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
        String noteColorHex = note.optString("color", NoteData.COLORS[1]);
        int noteColor;
        try { noteColor = Color.parseColor(noteColorHex); }
        catch (Exception ex) { noteColor = Color.parseColor(NoteData.COLORS[1]); }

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
            for (int i = 0; i < NoteData.COLORS.length; i++) {
                final int idx = i;
                String hex = NoteData.COLORS[i];
                View swatch = new View(this);
                boolean active = hex.equalsIgnoreCase(noteColorHex);
                swatch.setBackground(bordered(Color.parseColor(hex), 8, active ? ACCENT_COLOR : BORDER_COLOR, active ? 3 : 1));
                swatch.setContentDescription(NoteData.COLOR_NAMES[i]);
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
        pp.setMargins(0, dp(4), 0, dp(14));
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

        actionDock.removeAllViews();
        actionDock.addView(floatingIconButton(R.drawable.ic_arrow_back, "Back to notes", () -> {
            if (editingNote) saveCurrentEdit(id);
            editingNote = false;
            colorPickerOpen = false;
            openNoteId = null;
            render();
        }));
        if (editingNote) {
            actionDock.addView(floatingButton("✓", "Save", () -> { saveCurrentEdit(id); editingNote = false; render(); }));
            actionDock.addView(floatingButton("✕", "Cancel", () -> cancelEdit(id)));
        } else {
            actionDock.addView(floatingButton("✎", "Edit", () -> {
                editOriginalText = note.optString("text");
                editingNote = true;
                render();
            }));
            actionDock.addView(floatingButton("❐", "Copy note", () -> copyNote(note.optString("text"))));
        }
        actionDock.addView(floatingIconButton(note.optBoolean("pinned", false) ? R.drawable.ic_keep_off : R.drawable.ic_push_pin, note.optBoolean("pinned", false) ? "Unpin note" : "Pin note", () -> togglePin(id)));
        boolean hasMarker = note.has("marker_line") && !note.isNull("marker_line");
        actionDock.addView(floatingButton("⚑", "Mark line", () -> setMarker(id)));
        if (hasMarker) actionDock.addView(floatingButton("↧", "Go to mark", () -> goToMarker(id)));
        actionDock.addView(floatingIconButton(R.drawable.ic_palette, "Choose note color", () -> { colorPickerOpen = !colorPickerOpen; render(); }));
        actionDock.addView(floatingIconButton(R.drawable.ic_delete, "Delete", () -> remove(id)));
    }

    private void copyNote(String text) {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("Monote", text == null ? "" : text));
            Toast.makeText(this, "Copied note to clipboard", Toast.LENGTH_SHORT).show();
        }
    }

    private void addNewNote() {
        JSONObject created = NoteData.changed(this, null, "", NoteData.COLORS[1], false);
        notes = NoteData.merge(notes, new JSONArray().put(created));
        persist();
        openNoteId = created.optString("id");
        editOriginalText = "";
        editingNote = true;
        colorPickerOpen = false;
        render();
    }

    private void saveCurrentEdit(String id) {
        if (detailEditor == null) return;
        JSONObject n = find(id);
        if (n == null) return;
        String value = detailEditor.getText().toString();
        JSONObject changed = NoteData.changed(this, id, value, n.optString("color", NoteData.COLORS[1]), false);
        notes = NoteData.merge(notes, new JSONArray().put(changed));
        persist();
    }

    private void cancelEdit(String id) {
        JSONObject note = find(id);
        if (note != null && detailEditor != null && detailEditor.getText().toString().trim().isEmpty()) {
            JSONArray kept = new JSONArray();
            for (int i = 0; i < notes.length(); i++) {
                JSONObject item = notes.optJSONObject(i);
                if (item != null && !id.equals(item.optString("id"))) kept.put(item);
            }
            notes = kept;
            persist();
            openNoteId = null;
        }
        editingNote = false;
        colorPickerOpen = false;
        render();
    }

    private void togglePin(String id) {
        JSONObject n = find(id);
        if (n == null) return;
        JSONObject changed = NoteData.changed(this, id, n.optString("text"), n.optString("color", NoteData.COLORS[1]), false);
        try { changed.put("pinned", !n.optBoolean("pinned", false)); } catch (JSONException ignored) {}
        notes = NoteData.merge(notes, new JSONArray().put(changed));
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
        JSONObject changed = NoteData.changed(this, id, n.optString("text"), n.optString("color", NoteData.COLORS[1]), false);
        try { changed.put("marker_line", line); changed.put("marked", true); } catch (JSONException ignored) {}
        notes = NoteData.merge(notes, new JSONArray().put(changed));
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

    private JSONObject find(String id) {
        for (int i = 0; i < notes.length(); i++) {
            JSONObject n = notes.optJSONObject(i);
            if (n != null && id.equals(n.optString("id"))) return n;
        }
        return null;
    }

    private void applyColor(String id, int index) {
        JSONObject n = find(id);
        if (n == null) return;
        JSONObject changed = NoteData.changed(this, id, n.optString("text"), NoteData.COLORS[index], false);
        notes = NoteData.merge(notes, new JSONArray().put(changed));
        persist();
        render();
    }

    private void remove(String id) {
        JSONObject n = find(id);
        if (n == null) return;
        new AlertDialog.Builder(this)
            .setTitle("Delete note?")
            .setMessage("This note will be deleted from Monote Server.")
            .setNegativeButton("Keep note", null)
            .setPositiveButton("Delete", (d, w) -> removeConfirmed(id))
            .show();
    }

    private void removeConfirmed(String id) {
        JSONObject n = find(id);
        if (n == null) return;
        notes = NoteData.merge(notes, new JSONArray().put(NoteData.changed(this, id, n.optString("text"), n.optString("color"), true)));
        persist();
        openNoteId = null;
        editingNote = false;
        colorPickerOpen = false;
        render();
    }

    protected void onDestroy() {
        ui.removeCallbacks(addressRefresh);
        super.onDestroy();
    }
}
