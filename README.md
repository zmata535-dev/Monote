# Monote

Monote has an Android **Monote Server** and clients for Android, Omarchy Quickshell, and Windows. The server owns a note set and advertises itself on the local network. Clients keep their own local note sets and can push or pull notes when they choose.

## Apps

- **Monote Server for Android** (`android/`): create, edit, recolor, mark a line, jump to the mark, delete, and view notes. The opened-note floating controls include Back, Set marker, Goto mark, Color, and Delete. Turn **Share from this phone** on to run the LAN service. Android keeps it running with a foreground notification; turn sharing off to stop advertising and serving notes.
- **Monote for Android** (`android-client/`): the same local note editing, line marker, and viewing, plus server discovery, Push, and Pull. It does not advertise or host a service.
- **Monote for Omarchy** (`quickshell/`): a Quickshell bar plugin with local note editing, colors, line markers, server discovery, and per-note Push and Pull. Notes and server settings use `~/.local/share/Monote/`, shared with the legacy Linux TUI.
- **Monote for Windows** (`windows/`): a native, resizable WPF desktop app. Its Windows DWM title-bar color follows the selected note. Notes and settings use `%APPDATA%\Monote\`, shared with the legacy Windows TUI.
- **Legacy terminal clients** (`desktop/`): the existing Linux and Windows TUI source and binaries are retained, but new desktop work targets Quickshell and the native Windows app.

Android debug APKs are in `artifacts/Monote-Server.apk` and `artifacts/Monote.apk`. Both projects target Android 7.0+. Rebuild them by opening `android/` and `android-client/` separately in Android Studio and choosing **Build > Build Bundle(s) / APK(s) > Build APK(s)**.

The Android server uses a distinct server-rack launcher icon; the Android client keeps the note launcher icon. The TUI build files and icons remain under `desktop/` for legacy users.

## Quickshell

Install and enable the plugin, then place it on the bar:

```sh
mkdir -p ~/.config/omarchy/plugins
mkdir -p ~/.config/omarchy/plugins/zm-monote
cp -a quickshell/. ~/.config/omarchy/plugins/zm-monote/
omarchy plugin enable zm-monote
omarchy bar put zm-monote --section right
```

Click the bar icon or bind **Super+Shift+M** to `omarchy-shell zm-monote toggle` to open notes; press **Escape** to close it. Select a note to edit it, use the color swatches and marker controls, and set the server IP or choose **Discover**. Push and Pull operate on the selected note. The plugin runs `python3 quickshell/sync_helper.py` for LAN discovery and sync.

## Windows desktop app

Build the two Windows variants with .NET 8:

```sh
dotnet publish windows/Monote.csproj --configuration Release --runtime win-x64 --self-contained true -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -p:AssemblyName=Monotex --output windows/dist/bundled
dotnet publish windows/Monote.csproj --configuration Release --runtime win-x64 --self-contained false -p:PublishSingleFile=true -p:AssemblyName=Monote --output windows/dist/dependent
```

`windows/dist/bundled/Monotex.exe` includes the .NET runtime. `windows/dist/dependent/Monote.exe` requires the .NET 8 Desktop Runtime. The GitHub Actions workflow uploads them as separate artifacts.

## Sync behavior

The Monote Server is authoritative for note content and deletion state. Push imports a new note and syncs marker metadata, including Android marked state and desktop line markers, for an existing note. Push cannot overwrite or delete an existing server note. Per-note Pull replaces the selected local note with its server copy, including saved markers, while leaving other local notes alone. To edit or delete an existing note, do it on Monote Server, then pull that note on clients. Server tombstones remain authoritative so deleted notes cannot reappear from a client copy.

Discovery uses UDP broadcast port **45454**. Note sync uses HTTP on port **45455**. Keep devices on the same Wi-Fi/LAN and allow these ports through the local firewall. The HTTP service is unauthenticated and unencrypted, so use it only on a trusted network.
