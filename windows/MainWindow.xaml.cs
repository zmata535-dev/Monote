using System.Collections.ObjectModel;
using System.ComponentModel;
using System.Diagnostics;
using System.IO;
using System.Net;
using System.Net.Http;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Runtime.CompilerServices;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.Json;
using System.Text.Json.Serialization;
using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;
using System.Windows.Interop;
using System.Windows.Media;

namespace Monote;

public partial class MainWindow : Window, INotifyPropertyChanged
{
    private const string AppVersion = "1.1.1";
    private const int DiscoveryPort = 45454;
    private const int DefaultHttpPort = 45455;
    private const int DwmCaptionColor = 35;
    private const int DwmTextColor = 36;
    private static readonly string[] Colors = [
        "#1D222A", "#2A1A23", "#4A1D24", "#473020", "#453A10", "#173322", "#192D4A", "#322640", "#40202B"
    ];
    private static readonly HttpClient Http = new() { Timeout = TimeSpan.FromSeconds(7) };
    private static readonly JsonSerializerOptions JsonOptions = new() { WriteIndented = true };
    private readonly string _folder = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "Monote");
    private bool _loadingEditor;
    private bool _editing;
    private bool _discovering;
    private string _editOriginal = "";
    private long _editOriginalUpdatedAt;
    private string _editOriginalUpdatedBy = "";
    private string _host = "";
    private int _port = DefaultHttpPort;

    public ObservableCollection<Note> Notes { get; } = [];
    public event PropertyChangedEventHandler? PropertyChanged;

    public MainWindow()
    {
        InitializeComponent();
        DataContext = this;
        LoadLocal();
        HostBox.Text = _host;
        BuildPalette();
        UpdateConnectionLabel();
    }

    private async void About_Click(object sender, RoutedEventArgs e)
    {
        var choice = MessageBox.Show($"Monote\nVersion {AppVersion}\n\nCheck GitHub for the latest release?",
            "About Monote", MessageBoxButton.YesNo, MessageBoxImage.Information);
        if (choice != MessageBoxResult.Yes) return;
        try
        {
            using var request = new HttpRequestMessage(HttpMethod.Get, "https://api.github.com/repos/zmata535-dev/Monote/releases/latest");
            request.Headers.UserAgent.ParseAdd($"Monote/{AppVersion}");
            request.Headers.Accept.ParseAdd("application/vnd.github+json");
            using var response = await Http.SendAsync(request);
            response.EnsureSuccessStatusCode();
            using var json = JsonDocument.Parse(await response.Content.ReadAsStringAsync());
            var latest = json.RootElement.GetProperty("tag_name").GetString()?.TrimStart('v') ?? "";
            if (CompareVersions(latest, AppVersion) > 0)
            {
                if (MessageBox.Show($"Version {latest} is available. Open the release page?", "Monote update",
                    MessageBoxButton.YesNo, MessageBoxImage.Information) == MessageBoxResult.Yes)
                    Process.Start(new ProcessStartInfo("https://github.com/zmata535-dev/Monote/releases/latest") { UseShellExecute = true });
            }
            else MessageBox.Show($"You have the latest version ({AppVersion}).", "Monote update", MessageBoxButton.OK, MessageBoxImage.Information);
        }
        catch (Exception ex)
        {
            MessageBox.Show($"Could not check for updates.\n{ex.Message}", "Monote update", MessageBoxButton.OK, MessageBoxImage.Warning);
        }
    }

    private static int CompareVersions(string left, string right)
    {
        static int[] Parts(string value) => value.Split('.').Select(part => int.TryParse(new string(part.TakeWhile(char.IsDigit).ToArray()), out var n) ? n : 0).ToArray();
        var a = Parts(left); var b = Parts(right);
        for (var i = 0; i < Math.Max(a.Length, b.Length); i++)
        {
            var x = i < a.Length ? a[i] : 0; var y = i < b.Length ? b[i] : 0;
            if (x != y) return x.CompareTo(y);
        }
        return 0;
    }

    private string NotesPath => Path.Combine(_folder, "notes.json");
    private string SettingsPath => Path.Combine(_folder, "settings.json");
    private string SyncStatusesPath => Path.Combine(_folder, "sync-statuses.json");
    private Note? SelectedNote => NotesList.SelectedItem as Note;

    private void LoadLocal()
    {
        try
        {
            Directory.CreateDirectory(_folder);
            if (File.Exists(NotesPath))
            {
                var saved = JsonSerializer.Deserialize<List<Note>>(File.ReadAllText(NotesPath)) ?? [];
                foreach (var note in saved.Where(n => !n.Deleted || n.DeleteRequested).OrderByDescending(n => n.Pinned).ThenByDescending(n => n.UpdatedAt)) Notes.Add(note);
            }
            if (File.Exists(SyncStatusesPath))
            {
                var statuses = JsonSerializer.Deserialize<Dictionary<string, string>>(File.ReadAllText(SyncStatusesPath)) ?? [];
                foreach (var note in Notes)
                    if (statuses.TryGetValue(note.Id, out var syncStatus)) note.SyncStatus = syncStatus;
            }
            if (File.Exists(SettingsPath))
            {
                using var settings = JsonDocument.Parse(File.ReadAllText(SettingsPath));
                if (settings.RootElement.TryGetProperty("ip", out var ip)) _host = ip.GetString() ?? "";
                if (settings.RootElement.TryGetProperty("port", out var port) && port.TryGetInt32(out var parsedPort))
                    _port = Math.Clamp(parsedPort, 1, 65535);
            }
        }
        catch (Exception ex) { SetStatus($"Could not load local notes: {ex.Message}"); }
    }

    private void SaveLocal()
    {
        try
        {
            Directory.CreateDirectory(_folder);
            File.WriteAllText(NotesPath, JsonSerializer.Serialize(Notes, JsonOptions), new UTF8Encoding(false));
            File.WriteAllText(SettingsPath, JsonSerializer.Serialize(new { ip = _host, port = _port }, JsonOptions), new UTF8Encoding(false));
            SaveSyncStatuses();
        }
        catch (Exception ex) { SetStatus($"Could not save local notes: {ex.Message}"); }
    }

    private void SaveSyncStatuses()
    {
        try
        {
            var statuses = Notes.Where(note => !string.IsNullOrEmpty(note.SyncStatus))
                .ToDictionary(note => note.Id, note => note.SyncStatus);
            File.WriteAllText(SyncStatusesPath, JsonSerializer.Serialize(statuses, JsonOptions), new UTF8Encoding(false));
        }
        catch { /* Local UI state must not affect note data. */ }
    }

    private void BuildPalette()
    {
        foreach (var hex in Colors)
        {
            var swatch = new Button {
                Width = 26, Height = 26, Padding = new Thickness(0), Margin = new Thickness(0, 0, 6, 0),
                Background = BrushFor(hex), BorderBrush = new SolidColorBrush(Color.FromRgb(85, 87, 96)),
                BorderThickness = new Thickness(1), ToolTip = hex, Tag = hex
            };
            swatch.Click += (_, _) => ApplyColor((string)swatch.Tag);
            PalettePanel.Children.Add(swatch);
        }
    }

    private void UpdatePaletteSelection(string activeHex)
    {
        var accent = (Brush)FindResource("Accent");
        var border = new SolidColorBrush(Color.FromRgb(85, 87, 96));
        foreach (var child in PalettePanel.Children.OfType<Button>())
        {
            var isSelected = string.Equals(child.Tag?.ToString(), activeHex, StringComparison.OrdinalIgnoreCase);
            child.BorderThickness = new Thickness(isSelected ? 3 : 1);
            child.BorderBrush = isSelected ? accent : border;
        }
    }

    private static Brush BrushFor(string value)
    {
        try { return (Brush)new BrushConverter().ConvertFromString(value)!; }
        catch { return Brushes.White; }
    }

    private void NotesList_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        var note = SelectedNote;
        if (note is null) return;
        _editing = false;
        _loadingEditor = true;
        Editor.Text = note.Text;
        Editor.IsEnabled = true;
        EditorFrame.Background = BrushFor(note.Color);
        _loadingEditor = false;
        ColorPickerCard.Visibility = Visibility.Collapsed;
        UpdatePaletteSelection(note.Color);
        ApplyDwmCaption(note.Color);
        NoteStatus.Text = note.SyncStatus;
        ListPage.Visibility = Visibility.Collapsed;
        DetailPage.Visibility = Visibility.Visible;
        EditButton.Content = "✎";
        EditButton.ToolTip = "Edit note";
        EditButton.IsEnabled = !note.DeleteRequested;
        AutomationProperties.SetName(EditButton, "Edit note");
        CancelButton.Visibility = Visibility.Collapsed;
        CopyButton.Visibility = Visibility.Visible;
        Editor.IsReadOnly = true;
        WindowTitle.Text = "Monote";
        UpdateMarkerActionVisibility();
        UpdatePinButton();
        UpdateMarkerFlag();
        Dispatcher.BeginInvoke(UpdateEditorFades);
    }

    private void Editor_TextChanged(object sender, TextChangedEventArgs e)
    {
        if (_loadingEditor || !_editing || SelectedNote is not { } note) return;
        note.Text = Editor.Text;
        note.SyncStatus = "";
        note.UpdatedAt = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        note.UpdatedBy = Environment.MachineName + ":windows";
        SaveLocal();
        UpdateMarkerFlag();
    }

    private void HostBox_TextChanged(object sender, TextChangedEventArgs e)
    {
        _host = HostBox.Text.Trim();
        var dpi = VisualTreeHelper.GetDpi(HostBox).PixelsPerDip;
        var text = new FormattedText(string.IsNullOrEmpty(HostBox.Text) ? "Monote Server IP" : HostBox.Text,
            System.Globalization.CultureInfo.CurrentCulture, FlowDirection.LeftToRight,
            new Typeface(HostBox.FontFamily, HostBox.FontStyle, HostBox.FontWeight, HostBox.FontStretch),
            HostBox.FontSize, HostBox.Foreground, dpi);
        HostBox.Width = Math.Max(145, text.Width + HostBox.Padding.Left + HostBox.Padding.Right + 4);
        SaveLocal();
        UpdateConnectionLabel();
    }

    private void UpdateConnectionLabel() => ConnectionLabel.Text = string.IsNullOrWhiteSpace(_host)
        ? "Server: Not connected" : $"Server: {_host}:{_port}";

    private void SetStatus(string message)
    {
        StatusLabel.Text = message;
        if (SelectedNote is { } note)
        {
            note.SyncStatus = message;
            NoteStatus.Text = message;
            SaveSyncStatuses();
        }
    }

    private void UpdateMarkerActionVisibility()
    {
        var hasMarker = SelectedNote?.MarkerLine is not null;
        var deleteRequested = SelectedNote?.DeleteRequested == true;
        SetMarkerButton.Visibility = deleteRequested ? Visibility.Collapsed : Visibility.Visible;
        GotoMarkerButton.Visibility = hasMarker && !deleteRequested ? Visibility.Visible : Visibility.Collapsed;
        ColorButton.IsEnabled = !deleteRequested;
        PinButton.IsEnabled = !deleteRequested;
        DeleteButton.IsEnabled = !deleteRequested;
    }

    private void UpdateMarkerFlag()
    {
        if (SelectedNote?.MarkerLine is not int line || Editor.LineCount <= 0)
        {
            MarkerFlag.Visibility = Visibility.Collapsed;
            return;
        }
        var index = Editor.GetCharacterIndexFromLineIndex(Math.Clamp(line, 0, Editor.LineCount - 1));
        var rect = Editor.GetRectFromCharacterIndex(index);
        if (rect.IsEmpty)
        {
            MarkerFlag.Visibility = Visibility.Collapsed;
            return;
        }
        MarkerFlag.Margin = new Thickness(3, Math.Max(0, rect.Top), 0, 0);
        MarkerFlag.Visibility = Visibility.Visible;
    }

    private void UpdatePinButton()
    {
        if (SelectedNote is not { } note) return;
        PinButton.Content = note.Pinned ? "📍" : "📌";
        PinButton.ToolTip = note.Pinned ? "Unpin note" : "Pin note";
        AutomationProperties.SetName(PinButton, PinButton.ToolTip?.ToString() ?? "Pin note");
    }

    private void Pin_Click(object sender, RoutedEventArgs e)
    {
        if (SelectedNote is not { } note) return;
        note.Pinned = !note.Pinned;
        note.UpdatedAt = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        note.UpdatedBy = Environment.MachineName + ":windows";
        var ordered = Notes.OrderByDescending(n => n.Pinned).ThenByDescending(n => n.UpdatedAt).ToList();
        for (var i = 0; i < ordered.Count; i++) { var current = Notes.IndexOf(ordered[i]); if (current != i) Notes.Move(current, i); }
        UpdatePinButton();
        SaveLocal();
        SetStatus(note.Pinned ? "Note pinned." : "Note unpinned.");
    }

    private void Add_Click(object sender, RoutedEventArgs e)
    {
        var note = new Note { Id = Guid.NewGuid().ToString(), Text = "", Color = Colors[1],
            UpdatedAt = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds(), UpdatedBy = Environment.MachineName + ":windows" };
        Notes.Insert(0, note);
        NotesList.SelectedItem = note;
        _editOriginal = "";
        _editOriginalUpdatedAt = note.UpdatedAt;
        _editOriginalUpdatedBy = note.UpdatedBy;
        _editing = true;
        Editor.IsReadOnly = false;
        EditButton.Content = "✓";
        EditButton.ToolTip = "Save note";
        AutomationProperties.SetName(EditButton, "Save note");
        CancelButton.Visibility = Visibility.Visible;
        CopyButton.Visibility = Visibility.Collapsed;
        Editor.Focus();
        SaveLocal();
        SetStatus("New note created locally.");
    }

    private void CopyNote_Click(object sender, RoutedEventArgs e)
    {
        if (sender is not Button { Tag: Note note }) return;
        Clipboard.SetText(note.Text);
        SetStatus("Copied note to clipboard.");
    }

    private void CopyOpenNote_Click(object sender, RoutedEventArgs e)
    {
        if (SelectedNote is not { } note) return;
        Clipboard.SetText(note.Text);
        SetStatus("Copied note to clipboard.");
    }

    private void Delete_Click(object sender, RoutedEventArgs e)
    {
        if (SelectedNote is not { } note) return;
        if (note.DeleteRequested) { SetStatus("Deletion request is already pending."); return; }
        note.Deleted = true;
        note.DeleteRequested = true;
        note.UpdatedAt = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        note.UpdatedBy = Environment.MachineName + ":windows";
        _editing = false;
        Editor.IsReadOnly = true;
        EditButton.IsEnabled = false;
        ColorButton.IsEnabled = false;
        PinButton.IsEnabled = false;
        DeleteButton.IsEnabled = false;
        UpdateMarkerActionVisibility();
        CancelButton.Visibility = Visibility.Collapsed;
        CopyButton.Visibility = Visibility.Visible;
        SaveLocal();
        _ = SyncSelectedAsync(push: true);
    }

    private void ApplyColor(string color)
    {
        if (SelectedNote is not { } note) return;
        note.Color = color;
        EditorFrame.Background = BrushFor(color);
        ColorPickerCard.Visibility = Visibility.Collapsed;
        UpdatePaletteSelection(color);
        ApplyDwmCaption(color);
        TitleBar.Background = BrushFor(color);
        NotesList.Items.Refresh();
        SaveLocal();
    }

    private void ColorToggle_Click(object sender, RoutedEventArgs e)
    {
        ColorPickerCard.Visibility = ColorPickerCard.Visibility == Visibility.Visible ? Visibility.Collapsed : Visibility.Visible;
    }

    private async void Refresh_Click(object sender, RoutedEventArgs e)
    {
        if (string.IsNullOrWhiteSpace(_host)) { SetStatus("Enter a server IP or choose Discover."); return; }
        SetStatus("Refreshing notes from Monote Server…");
        try
        {
            var baseUri = new UriBuilder(Uri.UriSchemeHttp, _host, _port).Uri;
            using var response = await Http.GetAsync(new Uri(baseUri, "/v1/notes"));
            response.EnsureSuccessStatusCode();
            var remoteNotes = await ReadNotesAsync(response);
            var serverIds = remoteNotes.Select(n => n.Id).ToHashSet(StringComparer.Ordinal);
            var missingRequests = Notes.Where(n => n.DeleteRequested && !serverIds.Contains(n.Id)).ToList();
            foreach (var missing in missingRequests) Notes.Remove(missing);
            if (missingRequests.Any(n => string.Equals(n.Id, SelectedNote?.Id, StringComparison.Ordinal)))
            {
                DetailPage.Visibility = Visibility.Collapsed;
                ListPage.Visibility = Visibility.Visible;
                NotesList.SelectedIndex = -1;
            }
            var byId = Notes.ToDictionary(n => n.Id, n => n);
            int added = 0, replaced = 0, kept = 0;

            foreach (var remote in remoteNotes)
            {
                if (!byId.TryGetValue(remote.Id, out var local))
                {
                    if (!remote.Deleted) { Notes.Add(remote); added++; }
                    continue;
                }
                if (local.DeleteRequested && remote.Deleted)
                {
                    Notes.Remove(local);
                    if (ReferenceEquals(SelectedNote, local))
                    {
                        NotesList.SelectedIndex = -1;
                        DetailPage.Visibility = Visibility.Collapsed;
                        ListPage.Visibility = Visibility.Visible;
                    }
                    replaced++;
                    continue;
                }
                if (local.UpdatedAt == remote.UpdatedAt) continue;

                var serverInfo = remote.Deleted ? "Deleted on server" : $"Server: {remote.UpdatedLabel}";
                var answer = MessageBox.Show(
                    this,
                    $"Replace \"{local.Preview}\" with the server version?\n\nLocal: {local.UpdatedLabel}\n{serverInfo}",
                    "Note Timestamp Conflict",
                    MessageBoxButton.YesNo,
                    MessageBoxImage.Question);

                if (answer == MessageBoxResult.Yes)
                {
                    var index = Notes.IndexOf(local);
                    if (remote.Deleted) Notes.RemoveAt(index);
                    else Notes[index] = remote;
                    replaced++;
                }
                else
                {
                    kept++;
                }
            }

            var ordered = Notes.OrderByDescending(n => n.Pinned).ThenByDescending(n => n.UpdatedAt).ToList();
            for (var i = 0; i < ordered.Count; i++) { var current = Notes.IndexOf(ordered[i]); if (current != i) Notes.Move(current, i); }
            SaveLocal();
            SetStatus(missingRequests.Count > 0
                ? $"Refreshed: discarded {missingRequests.Count} unapproved deletion request(s) with no server copy; {added} added, {replaced} replaced, {kept} kept."
                : $"Refreshed: {added} added, {replaced} replaced, {kept} kept.");
        }
        catch (Exception ex) { SetStatus($"Refresh failed: {ex.Message}"); }
    }

    private async void Discover_Click(object sender, RoutedEventArgs e)
    {
        if (_discovering) { SetStatus("Already searching for Monote Server…"); return; }
        _discovering = true;
        SetStatus("Searching for Monote Server…");
        try
        {
            using var receiver = new UdpClient();
            receiver.ExclusiveAddressUse = false;
            receiver.Client.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true);
            receiver.Client.Bind(new IPEndPoint(IPAddress.Any, DiscoveryPort));
            using var timeout = new CancellationTokenSource(TimeSpan.FromSeconds(2.5));
            while (!timeout.IsCancellationRequested)
            {
                UdpReceiveResult datagram;
                try { datagram = await receiver.ReceiveAsync(timeout.Token); }
                catch (OperationCanceledException) { break; }
                using var json = JsonDocument.Parse(datagram.Buffer);
                var root = json.RootElement;
                if (root.TryGetProperty("app", out var app) && app.GetString() == "monote"
                    && root.TryGetProperty("kind", out var kind) && kind.GetString() == "host")
                {
                    _host = datagram.RemoteEndPoint.Address.ToString();
                    _port = root.TryGetProperty("port", out var port) ? Math.Clamp(port.GetInt32(), 1, 65535) : DefaultHttpPort;
                    HostBox.Text = _host;
                    UpdateConnectionLabel();
                    SaveLocal();
                    SetStatus($"Found {root.GetProperty("device").GetString()} at {_host}:{_port}.");
                    return;
                }
            }
            var probed = await ProbeLanAsync();
            if (probed is not null)
            {
                _host = probed;
                _port = DefaultHttpPort;
                HostBox.Text = _host;
                UpdateConnectionLabel();
                SaveLocal();
                SetStatus($"Found Monote Server at {_host}:{_port}.");
                return;
            }
            SetStatus("No Monote Server found on this network.");
        }
        catch (Exception ex) { SetStatus($"Discovery failed: {ex.Message}"); }
        finally { _discovering = false; }
    }

    private async Task<string?> ProbeLanAsync()
    {
        if (!string.IsNullOrWhiteSpace(_host) && await CheckHealthAsync(_host, _port)) return _host;
        var ownIps = new HashSet<string>();
        var prefixes = new List<string>();
        foreach (var ni in NetworkInterface.GetAllNetworkInterfaces())
        {
            if (ni.OperationalStatus != OperationalStatus.Up || ni.NetworkInterfaceType == NetworkInterfaceType.Loopback) continue;
            foreach (var ua in ni.GetIPProperties().UnicastAddresses)
            {
                if (ua.Address.AddressFamily != AddressFamily.InterNetwork || IPAddress.IsLoopback(ua.Address)) continue;
                var text = ua.Address.ToString();
                ownIps.Add(text);
                var dot = text.LastIndexOf('.');
                if (dot > 0)
                {
                    var prefix = text[..(dot + 1)];
                    if (!prefixes.Contains(prefix)) prefixes.Add(prefix);
                }
            }
        }
        var candidates = new List<string>();
        foreach (var prefix in prefixes.Take(3))
            for (var i = 1; i <= 254; i++)
            {
                var ip = prefix + i;
                if (!ownIps.Contains(ip) && ip != _host) candidates.Add(ip);
            }
        using var gate = new SemaphoreSlim(48);
        using var cts = new CancellationTokenSource(TimeSpan.FromSeconds(4));
        var tasks = candidates.Select(async ip =>
        {
            await gate.WaitAsync(cts.Token);
            try { return await CheckHealthAsync(ip, DefaultHttpPort, cts.Token) ? ip : null; }
            finally { gate.Release(); }
        }).ToList();
        while (tasks.Count > 0)
        {
            var finished = await Task.WhenAny(tasks);
            tasks.Remove(finished);
            var hit = await finished;
            if (hit is not null) { cts.Cancel(); return hit; }
        }
        return null;
    }

    private static async Task<bool> CheckHealthAsync(string ip, int port, CancellationToken ct = default)
    {
        try
        {
            using var tcp = new TcpClient();
            using var timeout = CancellationTokenSource.CreateLinkedTokenSource(ct);
            timeout.CancelAfter(350);
            await tcp.ConnectAsync(ip, port, timeout.Token);
            using var httpTimeout = CancellationTokenSource.CreateLinkedTokenSource(ct);
            httpTimeout.CancelAfter(900);
            using var resp = await Http.GetAsync($"http://{ip}:{port}/health", httpTimeout.Token);
            if (!resp.IsSuccessStatusCode) return false;
            using var doc = JsonDocument.Parse(await resp.Content.ReadAsStringAsync(httpTimeout.Token));
            return doc.RootElement.TryGetProperty("app", out var app) && app.GetString() == "monote";
        }
        catch { return false; }
    }

    private async void Push_Click(object sender, RoutedEventArgs e) => await SyncSelectedAsync(push: true);
    private async void Pull_Click(object sender, RoutedEventArgs e) => await SyncSelectedAsync(push: false);

    private async Task SyncSelectedAsync(bool push)
    {
        if (SelectedNote is not { } selected) { SetStatus("Select a note first."); return; }
        if (string.IsNullOrWhiteSpace(_host)) { SetStatus("Enter a server IP or choose Discover."); return; }
        SetStatus(push ? "Pushing this note…" : "Pulling this note…");
        var selectedId = selected.Id;
        try
        {
            var baseUri = new UriBuilder(Uri.UriSchemeHttp, _host, _port).Uri;
            List<Note> serverNotes;
            if (push)
            {
                using var content = new StringContent(JsonSerializer.Serialize(new { notes = new[] { selected } }), Encoding.UTF8, "application/json");
                using var response = await Http.PostAsync(new Uri(baseUri, "/v1/sync"), content);
                response.EnsureSuccessStatusCode();
                serverNotes = await ReadNotesAsync(response);
                var canonical = serverNotes.FirstOrDefault(n => n.Id == selectedId);
                if (canonical is { Deleted: true })
                {
                    Notes.Remove(selected);
                    NotesList.SelectedIndex = Notes.Count == 0 ? -1 : Math.Clamp(NotesList.SelectedIndex, 0, Notes.Count - 1);
                    SetStatus("This note was deleted on Monote Server.");
                }
                else if (canonical is null && selected.DeleteRequested)
                {
                    Notes.Remove(selected);
                    NotesList.SelectedIndex = Notes.Count == 0 ? -1 : Math.Clamp(NotesList.SelectedIndex, 0, Notes.Count - 1);
                    DetailPage.Visibility = Visibility.Collapsed;
                    ListPage.Visibility = Visibility.Visible;
                    SetStatus("Unapproved note was discarded.");
                }
                else
                {
                    selected.SyncStatus = "Waiting for server acceptance.";
                    SetStatus("Pushed; waiting for server confirmation.");
                }
            }
            else
            {
                using var response = await Http.GetAsync(new Uri(baseUri, "/v1/notes"));
                response.EnsureSuccessStatusCode();
                serverNotes = await ReadNotesAsync(response);
                var remote = serverNotes.FirstOrDefault(n => n.Id == selectedId);
                if (remote is null)
                {
                    if (selected.DeleteRequested)
                    {
                        Notes.Remove(selected);
                        NotesList.SelectedIndex = Notes.Count == 0 ? -1 : Math.Clamp(NotesList.SelectedIndex, 0, Notes.Count - 1);
                        DetailPage.Visibility = Visibility.Collapsed;
                        ListPage.Visibility = Visibility.Visible;
                        SetStatus("Unapproved note was discarded; no server copy exists.");
                    }
                    else SetStatus("No server copy of this note was found.");
                    return;
                }
                if (remote.Deleted)
                {
                    Notes.Remove(selected);
                    NotesList.SelectedIndex = Notes.Count == 0 ? -1 : Math.Clamp(NotesList.SelectedIndex, 0, Notes.Count - 1);
                    SetStatus("This note was deleted on Monote Server.");
                }
                else
                {
                    var index = Notes.IndexOf(selected);
                    Notes[index] = remote;
                    remote.SyncStatus = "Pulled from server.";
                    NotesList.SelectedItem = remote;
                    EditButton.IsEnabled = !remote.DeleteRequested;
                    UpdateMarkerActionVisibility();
                    UpdateMarkerFlag();
                    SetStatus("Pulled this note from Monote Server.");
                }
            }
            SaveLocal();
        }
        catch (Exception ex) { SetStatus($"Sync failed: {ex.Message}"); }
    }

    private static async Task<List<Note>> ReadNotesAsync(HttpResponseMessage response)
    {
        await using var stream = await response.Content.ReadAsStreamAsync();
        using var json = await JsonDocument.ParseAsync(stream);
        if (!json.RootElement.TryGetProperty("app", out var app) || app.GetString() != "monote"
            || !json.RootElement.TryGetProperty("notes", out var notes))
            throw new InvalidDataException("The server returned an invalid Monote response.");
        return JsonSerializer.Deserialize<List<Note>>(notes.GetRawText()) ?? [];
    }

    private void SetMarker_Click(object sender, RoutedEventArgs e)
    {
        if (SelectedNote is not { } note) return;
        note.MarkerLine = Math.Max(0, Editor.GetLineIndexFromCharacterIndex(Editor.CaretIndex));
        note.UpdatedAt = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        note.UpdatedBy = Environment.MachineName + ":windows";
        SaveLocal();
        UpdateMarkerActionVisibility();
        UpdatePinButton();
        UpdateMarkerFlag();
        NotesList.Items.Refresh();
        SetStatus($"Marker set at line {note.MarkerLine + 1}.");
    }

    private void GotoMarker_Click(object sender, RoutedEventArgs e)
    {
        if (SelectedNote?.MarkerLine is not int line) { SetStatus("No marker set for this note."); return; }
        var index = Editor.GetCharacterIndexFromLineIndex(Math.Min(line, Math.Max(0, Editor.LineCount - 1)));
        Editor.Focus();
        Editor.CaretIndex = Math.Max(0, index);
        Editor.ScrollToLine(Math.Max(0, line));
    }

    private void Edit_Click(object sender, RoutedEventArgs e)
    {
        if (SelectedNote is not { } note) return;
        if (note.DeleteRequested) return;
        if (!_editing)
        {
            _editOriginal = note.Text;
            _editOriginalUpdatedAt = note.UpdatedAt;
            _editOriginalUpdatedBy = note.UpdatedBy;
        }
        _editing = !_editing;
        Editor.IsReadOnly = !_editing;
        EditButton.Content = _editing ? "✓" : "✎";
        EditButton.ToolTip = _editing ? "Save note" : "Edit note";
        AutomationProperties.SetName(EditButton, EditButton.ToolTip?.ToString() ?? "Edit note");
        CancelButton.Visibility = _editing ? Visibility.Visible : Visibility.Collapsed;
        CopyButton.Visibility = _editing ? Visibility.Collapsed : Visibility.Visible;
        if (_editing) Editor.Focus();
        else SaveLocal();
    }

    private void Cancel_Click(object sender, RoutedEventArgs e)
    {
        if (SelectedNote is not { } note) return;
        if (string.IsNullOrWhiteSpace(Editor.Text))
        {
            Notes.Remove(note);
            SaveLocal();
            NotesList.SelectedIndex = -1;
            DetailPage.Visibility = Visibility.Collapsed;
            ListPage.Visibility = Visibility.Visible;
            WindowTitle.Text = "Monote";
            return;
        }
        _editing = false;
        _loadingEditor = true;
        note.Text = _editOriginal;
        if (_editOriginalUpdatedAt > 0) note.UpdatedAt = _editOriginalUpdatedAt;
        if (!string.IsNullOrEmpty(_editOriginalUpdatedBy)) note.UpdatedBy = _editOriginalUpdatedBy;
        Editor.Text = _editOriginal;
        _loadingEditor = false;
        Editor.IsReadOnly = true;
        EditButton.Content = "✎";
        EditButton.ToolTip = "Edit note";
        AutomationProperties.SetName(EditButton, "Edit note");
        CancelButton.Visibility = Visibility.Collapsed;
        CopyButton.Visibility = Visibility.Visible;
        SaveLocal();
    }

    private void Editor_ScrollChanged(object sender, ScrollChangedEventArgs e) => UpdateEditorFades();

    private void UpdateEditorFades()
    {
        var overflows = Editor.ExtentHeight > Editor.ViewportHeight + 1;
        EditorTopFade.Visibility = overflows && Editor.VerticalOffset > 1 ? Visibility.Visible : Visibility.Collapsed;
        EditorBottomFade.Visibility = overflows && Editor.VerticalOffset + Editor.ViewportHeight < Editor.ExtentHeight - 1 ? Visibility.Visible : Visibility.Collapsed;
        UpdateMarkerFlag();
    }

    private void Back_Click(object sender, RoutedEventArgs e)
    {
        _editing = false;
        Editor.IsReadOnly = true;
        CancelButton.Visibility = Visibility.Collapsed;
        ColorPickerCard.Visibility = Visibility.Collapsed;
        NotesList.SelectedIndex = -1;
        DetailPage.Visibility = Visibility.Collapsed;
        ListPage.Visibility = Visibility.Visible;
        WindowTitle.Text = "Monote";
        ApplyDwmCaption("#343743");
        TitleBar.Background = BrushFor("#343743");
    }

    private void Close_Click(object sender, RoutedEventArgs e) => Close();

    private void ToggleStatusBar_Click(object sender, RoutedEventArgs e)
    {
        var show = StatusBar.Visibility != Visibility.Visible;
        StatusBar.Visibility = show ? Visibility.Visible : Visibility.Collapsed;
        var action = show ? "Hide" : "Show";
        StatusBarToggleButton.Content = show ? "\uE70D" : "\uE70E";
        StatusBarToggleButton.ToolTip = $"{action} floating status bar";
        AutomationProperties.SetName(StatusBarToggleButton, $"{action} floating status bar");
    }

    private void Window_SourceInitialized(object? sender, EventArgs e) => ApplyDwmCaption("#343743");

    private void ApplyDwmCaption(string hex)
    {
        var handle = new WindowInteropHelper(this).Handle;
        if (handle == IntPtr.Zero) return;
        try
        {
            var color = (System.Windows.Media.Color)System.Windows.Media.ColorConverter.ConvertFromString(hex);
            var colorRef = color.R | (color.G << 8) | (color.B << 16);
            var luminance = (color.R * 299 + color.G * 587 + color.B * 114) / 1000;
            var textRef = luminance < 145 ? 0x00FFFFFF : 0x00000000;
            _ = DwmSetWindowAttribute(handle, DwmCaptionColor, ref colorRef, sizeof(int));
            _ = DwmSetWindowAttribute(handle, DwmTextColor, ref textRef, sizeof(int));
            TitleBar.Background = BrushFor(hex);
            var titleText = new SolidColorBrush(luminance < 145 ? System.Windows.Media.Colors.White : System.Windows.Media.Colors.Black);
            WindowTitle.Foreground = titleText;
            TitleCloseButton.Foreground = titleText;
            StatusBarToggleButton.Foreground = titleText;
            var noteText = (Brush)new NoteTextColorConverter().Convert(hex, typeof(Brush), null!, System.Globalization.CultureInfo.InvariantCulture);
            Editor.Foreground = noteText;
            Editor.CaretBrush = noteText;
        }
        catch { /* Older Windows versions ignore caption-color attributes. */ }
    }

    [DllImport("dwmapi.dll", PreserveSig = true)]
    private static extern int DwmSetWindowAttribute(IntPtr hwnd, int attribute, ref int value, int size);

    private void RaisePropertyChanged([CallerMemberName] string? name = null) => PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(name));
}

public sealed class Note : INotifyPropertyChanged
{
    private string _text = "";
    private string _color = "#2A1A23";
    private long _updatedAt;
    private bool _pinned;
    private bool _deleteRequested;
    private string _syncStatus = "";
    public event PropertyChangedEventHandler? PropertyChanged;
    [JsonPropertyName("id")] public string Id { get; set; } = Guid.NewGuid().ToString();
    [JsonPropertyName("text")] public string Text { get => _text; set { _text = value ?? ""; Changed(); Changed(nameof(Preview)); } }
    [JsonPropertyName("color")] public string Color { get => _color; set { _color = value ?? "#2A1A23"; Changed(); } }
    [JsonPropertyName("deleted")] public bool Deleted { get; set; }
    [JsonPropertyName("delete_requested")] public bool DeleteRequested { get => _deleteRequested; set { _deleteRequested = value; Changed(); Changed(nameof(Preview)); } }
    [JsonPropertyName("pinned")] public bool Pinned { get => _pinned; set { _pinned = value; Changed(); Changed(nameof(PinGlyph)); } }
    [JsonPropertyName("updated_at")] public long UpdatedAt { get => _updatedAt; set { _updatedAt = value; Changed(); Changed(nameof(UpdatedLabel)); } }
    [JsonPropertyName("updated_by")] public string UpdatedBy { get; set; } = "";
    [JsonPropertyName("marked")] public bool Marked { get; set; }
    [JsonPropertyName("marker_line")] public int? MarkerLine { get; set; }
    [JsonIgnore] public string Preview => (DeleteRequested ? "❌ Delete request · " : "") + (Text.Split('\n', 2)[0] is { Length: > 0 } first ? first : "New note");
    [JsonIgnore] public string SyncStatus { get => _syncStatus; set { _syncStatus = value ?? ""; Changed(); Changed(nameof(PreviewSyncStatus)); } }
    [JsonIgnore] public string PreviewSyncStatus => SyncStatus.Contains("waiting for server", StringComparison.OrdinalIgnoreCase)
        ? "Waiting for accept" : SyncStatus.StartsWith("Pulled", StringComparison.OrdinalIgnoreCase) ? "Pulled" : "";
    [JsonIgnore] public Visibility PreviewSyncVisibility => string.IsNullOrEmpty(PreviewSyncStatus) ? Visibility.Collapsed : Visibility.Visible;
    [JsonIgnore] public string BodyPreview => string.Join("\n", Text.Split('\n').Skip(1).Where(line => !string.IsNullOrWhiteSpace(line)).Take(2));
    [JsonIgnore] public string PinGlyph => Pinned ? "\uE718" : "";
    [JsonIgnore] public string MarkerGlyph => Marked || MarkerLine is not null ? "⚑" : "";
    [JsonIgnore] public string UpdatedLabel => DateTimeOffset.FromUnixTimeMilliseconds(Math.Max(0, UpdatedAt)).ToLocalTime().ToString("g");
    private void Changed([CallerMemberName] string? name = null) => PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(name));
}

public sealed class NoteColorConverter : System.Windows.Data.IValueConverter
{
    public object Convert(object value, Type targetType, object parameter, System.Globalization.CultureInfo culture)
    {
        try { return (Brush)new BrushConverter().ConvertFromString(value?.ToString() ?? "#2A1A23")!; }
        catch { return Brushes.White; }
    }
    public object ConvertBack(object value, Type targetType, object parameter, System.Globalization.CultureInfo culture) => throw new NotSupportedException();
}

public sealed class NoteTextColorConverter : System.Windows.Data.IValueConverter
{
    public object Convert(object value, Type targetType, object parameter, System.Globalization.CultureInfo culture)
    {
        try
        {
            var color = (Color)ColorConverter.ConvertFromString(value?.ToString() ?? "#2A1A23")!;
            return new SolidColorBrush(Color.FromRgb((byte)(255 - color.R), (byte)(255 - color.G), (byte)(255 - color.B)));
        }
        catch { return Brushes.White; }
    }
    public object ConvertBack(object value, Type targetType, object parameter, System.Globalization.CultureInfo culture) => throw new NotSupportedException();
}
