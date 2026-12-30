# Monote

Monote has an Android **Monote Server** and clients for Android, Omarchy Quickshell, and Windows. The server owns a note set and advertises itself on the local network. Clients keep their own local note sets and can push or pull notes when they choose.

## Apps

- **Monote Server for Android** (`android/`): create, edit, recolor, mark a line, jump to the mark, delete, and view notes. The opened-note floating controls include Back, Set marker, Goto mark, Color, and Delete. Turn **Share from this phone** on to run the LAN service. Android keeps it running with a foreground notification; turn sharing off to stop advertising and serving notes.
- **Monote for Android** (`android-client/`): the same local note editing, line marker, and viewing, plus server discovery, Push, and Pull. It does not advertise or host a service.
- **Monote for Omarchy** (`quickshell/`): a Quickshell bar plugin with local note editing, colors, line markers, server discovery, and per-note Push and Pull. Notes and server settings use `~/.local/share/Monote/`, shared with the legacy Linux TUI.
- **Monote for Windows** (`windows/`): a native, resizable WPF desktop app. Its Windows DWM title-bar color follows the selected note. Notes and settings use `%APPDATA%\Monote\`, shared with the legacy Windows TUI.
- **Legacy terminal clients** (`desktop/`): the existing Linux and Windows TUI source and binaries are retained, but new desktop work targets Quickshell and the native Windows app.

Download the latest installers from the [GitHub Releases page](https://github.com/zmata535-dev/Monote/releases/latest). Android APKs are also kept in `artifacts/Monote-Server.apk` and `artifacts/Monote.apk`. Both projects target Android 7.0+.

The Android server uses a distinct server-rack launcher icon; the Android client keeps the note launcher icon. The TUI build files and icons remain under `desktop/` for legacy users.

## Install and update

### Android Server and Android Client

Download `Monote-Server.apk` for the phone that hosts notes, or `Monote.apk` for a client phone. Open the APK on Android and approve the install prompt. On the server phone, turn on **Share from this phone** when clients should connect.

To update, download the same app's new APK and install it over the existing app. This preserves its local notes when Android accepts the APK's signing key. If Android reports a signature conflict, stop before uninstalling: uninstalling can remove that app's local data.

### Windows

- **Installer:** download and run `Monote-Windows-Setup.exe`. It installs Monote and includes the .NET runtime.
- **32-bit installer:** download and run `Monote-Windows-x86-Setup.exe` for 32-bit Windows. It includes the .NET runtime.
- **Portable bundled app:** download `Monotex.exe` and run it. This includes the .NET runtime.
- **Framework-dependent:** download and extract `Monote-Windows-Dependent.zip`, then run `Monote.exe`. Install the .NET 8 Desktop Runtime first if it is not already installed.
- **Legacy terminal client:** download `Monote-Windows-TUI.exe` and run it from Command Prompt or Windows Terminal.

For updates, close the app and replace the old executable, or extract the framework-dependent ZIP over the previous app files. Notes remain in `%APPDATA%\\Monote\\`.

### Omarchy Quickshell plugin

Install and enable it with Omarchy’s plugin manager:

```sh
omarchy plugin add https://github.com/zmata535-dev/monote-omarchy.git --enable
```

Update it with `omarchy plugin update monote`. Notes stay in `~/.local/share/Monote/`.

### Linux terminal client

Download `Monote-Linux-TUI`, make it executable, and run it in a terminal:

```sh
chmod +x Monote-Linux-TUI
./Monote-Linux-TUI
```

Replace the executable with the new release to update it. Notes remain in `~/.local/share/Monote/`.

## Quickshell

Install and update the plugin through Omarchy’s plugin manager:

```sh
omarchy plugin add https://github.com/zmata535-dev/monote-omarchy.git --enable
omarchy plugin update monote
```

Press **Super+M** to open Monote; if it is already open, press again to move it to the other side. **Super+Shift+H** closes the note panels. Select a note to edit it, use the color swatches and marker controls, and set the server IP or choose **Discover**. Push and Pull operate on the selected note. Notes and settings stay in `~/.local/share/Monote/`.

## Windows desktop app

Build the two Windows variants with .NET 8:

```sh
dotnet publish windows/Monote.csproj --configuration Release --runtime win-x64 --self-contained true -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -p:AssemblyName=Monotex --output windows/dist/bundled
dotnet publish windows/Monote.csproj --configuration Release --runtime win-x64 --self-contained false -p:PublishSingleFile=true -p:AssemblyName=Monote --output windows/dist/dependent
```

`windows/dist/installer/Monote-Windows-Setup.exe` installs the bundled x64 app. `windows/dist/installer-x86/Monote-Windows-x86-Setup.exe` installs the bundled 32-bit app. Both include the .NET runtime. `windows/dist/bundled/Monotex.exe` is the portable bundled app. `windows/dist/dependent/Monote.exe` requires the .NET 8 Desktop Runtime. The Windows workflow uploads both installers and the other app variants; tagged releases include both installers and app variants.

## Sync behavior

The Monote Server is authoritative for note content and deletion state. Client pushes wait for approval on the server. For an existing note, pushes from different clients merge field changes against the saved server copy, so changes to separate fields are preserved; if both pushes change the same field, the latest push wins for that field. The merged result replaces the previous pending entry. Client Delete marks a local deletion request; push that tombstone to ask the server for approval. Accepting it records a server tombstone, while rejecting it leaves the server note intact. For a new note that is not yet saved on the server, the latest complete push replaces its pending copy because there is no server version to use as a merge base; a delete request cancels that pending creation. Rejecting a pending push discards it. Accepted pushes cannot restore a server-deleted note. Per-note Pull replaces the selected local note with its server copy, including saved markers, while leaving other local notes alone. Server tombstones remain authoritative so deleted notes cannot reappear from a client copy.

Discovery uses UDP broadcast port **45454**. Note sync uses HTTP on port **45455**. Keep devices on the same Wi-Fi/LAN and allow these ports through the local firewall. The HTTP service is unauthenticated and unencrypted, so use it only on a trusted network.
