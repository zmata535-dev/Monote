# Monote

Monote has an Android **Monote Server** and Android, Linux, and Windows **Monote** clients. The server owns a note set and advertises itself on the local network. Clients keep their own local note sets and can push or pull whenever they choose.

## Apps

- **Monote Server for Android** (`android/`): create, edit, recolor, mark a line, jump to the mark, delete, and view notes. The opened-note floating controls include Back, Set marker, Goto mark, Color, and Delete. Turn **Share from this phone** on to run the LAN service. Android keeps it running with a foreground notification; turn sharing off to stop advertising and serving notes.
- **Monote for Android** (`android-client/`): the same local note editing, line marker, and viewing, plus server discovery, Push, and Pull. It does not advertise or host a service.
- **Linux and Windows clients** (`desktop/`): the same local note editing, viewing, discovery, Push, and Pull in a console TUI. Notes are stored locally between runs.

Android debug APKs are in `artifacts/Monote-Server.apk` and `artifacts/Monote.apk`. Both projects target Android 7.0+. Rebuild them by opening `android/` and `android-client/` separately in Android Studio and choosing **Build > Build Bundle(s) / APK(s) > Build APK(s)**.

Both Android apps use the same launcher artwork from `desktop/monote.svg`. The Windows build embeds `desktop/monote.ico`; the Linux app launcher uses `desktop/monote.png`.

## Desktop clients

The Linux standalone client is `desktop/dist/Monote`. Build it on Linux with:

```sh
cd desktop
./build-linux.sh
```

For Windows, use **Command Prompt (`cmd.exe`)**, not PowerShell. Open `desktop` in Command Prompt and run:

```cmd
build-windows.cmd
```

This creates `dist\Monote.exe`. To run without building an executable, install Python 3 and run `run-windows.cmd`. Linux can run `python3 monote_client.py` directly. Use the **Up/Down arrow keys** to move through menus and notes, then **Enter** to activate the highlighted item. Pressing a menu number activates it immediately without Enter. The numbered actions are Open note, New note, Discover / connect, Refresh, and Quit. Push and Pull are available from each opened note. Choose Discover / connect to edit the server IP or focus the adjacent Discover button with Tab. In an opened note, **Esc** returns to the list and **q** quits; the mouse wheel, Up/Down, and Page Up/Down scroll the body, while Left/Right selects actions. Action numbers run immediately. **Replace marker** sets the marker at the first visible line; **Goto mark** scrolls back to it, and the marked line is bold. Use **Push** or **Pull** in the note actions to sync that note. Pull replaces only the selected local note with its server copy; it leaves other local notes alone. Editing loads the existing text into a cursor-based multiline editor. Use Left/Right to move through the note, Home/End or Ctrl+A/Ctrl+E to move to the current line’s start or end, Backspace to remove text before the cursor, and Delete to remove text after it; press Enter to save. Deletes ask for confirmation in all versions. Note text uses its selected color while the terminal keeps its native background. The same 16 presets are available in both Android apps and desktop clients. In the body editor, paste with **Ctrl+Shift+V** on Linux or **Ctrl+V** in Windows `cmd`; pasted newlines and tabs stay in the note.

## Sync behavior

The Monote Server is authoritative for note content and deletion state. Push imports a new note and syncs marker metadata, including the Android marked state and the TUI line marker, for an existing note. Push cannot overwrite or delete an existing server note. Per-note Pull replaces that local note with its server copy, including saved markers, while leaving other local notes alone. To edit or delete an existing note, do it on Monote Server, then pull on clients. Server tombstones remain authoritative so deleted notes cannot reappear from a client copy.

Discovery uses UDP broadcast port **45454**. Note sync uses HTTP on port **45455**. Keep devices on the same Wi-Fi/LAN and allow these ports through the local firewall. The HTTP service is unauthenticated and unencrypted, so use it only on a trusted network.
