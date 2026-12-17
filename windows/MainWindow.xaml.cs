using System.Collections.ObjectModel;
using System.ComponentModel;
using System.IO;
using System.Net;
using System.Net.Http;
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
    private const int DiscoveryPort = 45454;
    private const int DefaultHttpPort = 45455;
    private const int DwmCaptionColor = 35;
    private const int DwmTextColor = 36;
    private static readonly string[] Colors = [
        "#3F536B", "#554B68", "#6A4855", "#70533F", "#696139", "#3F6253", "#555B63", "#24272D"
    ];
    private static readonly HttpClient Http = new() { Timeout = TimeSpan.FromSeconds(7) };
    private static readonly JsonSerializerOptions JsonOptions = new() { WriteIndented = true };
    private readonly string _folder = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "Monote");
    private bool _loadingEditor;
    private bool _editing;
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

    private string NotesPath => Path.Combine(_folder, "notes.json");
    private string SettingsPath => Path.Combine(_folder, "settings.json");
    private Note? SelectedNote => NotesList.SelectedItem as Note;

    private void LoadLocal()
    {
        try
        {
            Directory.CreateDirectory(_folder);
            if (File.Exists(NotesPath))
            {
                var saved = JsonSerializer.Deserialize<List<Note>>(File.ReadAllText(NotesPath)) ?? [];
                foreach (var note in saved.Where(n => !n.Deleted).OrderByDescending(n => n.Pinned).ThenByDescending(n => n.UpdatedAt)) Notes.Add(note);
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
        }
        catch (Exception ex) { SetStatus($"Could not save local notes: {ex.Message}"); }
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
        ListPage.Visibility = Visibility.Collapsed;
        DetailPage.Visibility = Visibility.Visible;
        EditButton.Content = "✎";
        EditButton.ToolTip = "Edit note";
        AutomationProperties.SetName(EditButton, "Edit note");
        CancelButton.Visibility = Visibility.Collapsed;
        Editor.IsReadOnly = true;
        WindowTitle.Text = "Monote";
        UpdateMarkerActionVisibility();
        UpdatePinButton();
        Dispatcher.BeginInvoke(UpdateEditorFades);
    }

    private void Editor_TextChanged(object sender, TextChangedEventArgs e)
    {
        if (_loadingEditor || !_editing || SelectedNote is not { } note) return;
        note.Text = Editor.Text;
        note.UpdatedAt = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        note.UpdatedBy = Environment.MachineName + ":windows";
        SaveLocal();
    }

    private void HostBox_TextChanged(object sender, TextChangedEventArgs e)
    {
        _host = HostBox.Text.Trim();
        SaveLocal();
        UpdateConnectionLabel();
    }

    private void UpdateConnectionLabel() => ConnectionLabel.Text = string.IsNullOrWhiteSpace(_host)
        ? "Not connected" : $"{_host}:{_port}";

    private void SetStatus(string message) => StatusLabel.Text = message;

    private void UpdateMarkerActionVisibility()
    {
        var hasMarker = SelectedNote?.MarkerLine is not null;
        SetMarkerButton.Visibility = Visibility.Visible;
        GotoMarkerButton.Visibility = hasMarker ? Visibility.Visible : Visibility.Collapsed;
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
        Editor.Focus();
        SaveLocal();
        SetStatus("New note created locally.");
    }

    private void Delete_Click(object sender, RoutedEventArgs e)
    {
        if (SelectedNote is not { } note) return;
        Notes.Remove(note);
        NotesList.SelectedIndex = -1;
        DetailPage.Visibility = Visibility.Collapsed;
        ListPage.Visibility = Visibility.Visible;
        WindowTitle.Text = "Monote";
        SaveLocal();
        SetStatus("Note removed from this device.");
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

    private async void Discover_Click(object sender, RoutedEventArgs e)
    {
        SetStatus("Searching for Monote Server…");
        try
        {
            using var receiver = new UdpClient(new IPEndPoint(IPAddress.Any, DiscoveryPort));
            receiver.Client.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true);
            using var timeout = new CancellationTokenSource(TimeSpan.FromSeconds(5));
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
                    _port = root.TryGetProperty("port", out var port) ? port.GetInt32() : DefaultHttpPort;
                    HostBox.Text = _host;
                    UpdateConnectionLabel();
                    SaveLocal();
                    SetStatus($"Found {root.GetProperty("device").GetString()} at {_host}:{_port}.");
                    return;
                }
            }
            SetStatus("No Monote Server found on this network.");
        }
        catch (Exception ex) { SetStatus($"Discovery failed: {ex.Message}"); }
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
                if (canonical is null) SetStatus("The server did not return this note.");
                else if (canonical.Deleted)
                {
                    Notes.Remove(selected);
                    NotesList.SelectedIndex = Notes.Count == 0 ? -1 : Math.Clamp(NotesList.SelectedIndex, 0, Notes.Count - 1);
                    SetStatus("This note was deleted on Monote Server.");
                }
                else
                {
                    var index = Notes.IndexOf(selected);
                    Notes[index] = canonical;
                    NotesList.SelectedItem = canonical;
                    UpdateMarkerActionVisibility();
                    SetStatus("Pushed this note; refreshed its server copy.");
                }
            }
            else
            {
                using var response = await Http.GetAsync(new Uri(baseUri, "/v1/notes"));
                response.EnsureSuccessStatusCode();
                serverNotes = await ReadNotesAsync(response);
                var remote = serverNotes.FirstOrDefault(n => n.Id == selectedId);
                if (remote is null) { SetStatus("No server copy of this note was found."); return; }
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
                    NotesList.SelectedItem = remote;
                    UpdateMarkerActionVisibility();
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
        if (_editing) Editor.Focus();
        else SaveLocal();
    }

    private void Cancel_Click(object sender, RoutedEventArgs e)
    {
        if (SelectedNote is not { } note) return;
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
        SaveLocal();
    }

    private void Editor_ScrollChanged(object sender, ScrollChangedEventArgs e) => UpdateEditorFades();

    private void UpdateEditorFades()
    {
        var overflows = Editor.ExtentHeight > Editor.ViewportHeight + 1;
        EditorTopFade.Visibility = overflows && Editor.VerticalOffset > 1 ? Visibility.Visible : Visibility.Collapsed;
        EditorBottomFade.Visibility = overflows && Editor.VerticalOffset + Editor.ViewportHeight < Editor.ExtentHeight - 1 ? Visibility.Visible : Visibility.Collapsed;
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
        StatusBarToggleButton.Content = show ? "⌄" : "⌃";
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
            Editor.Foreground = titleText;
            Editor.CaretBrush = titleText;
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
    private string _color = "#554B68";
    private long _updatedAt;
    private bool _pinned;
    public event PropertyChangedEventHandler? PropertyChanged;
    [JsonPropertyName("id")] public string Id { get; set; } = Guid.NewGuid().ToString();
    [JsonPropertyName("text")] public string Text { get => _text; set { _text = value ?? ""; Changed(); Changed(nameof(Preview)); } }
    [JsonPropertyName("color")] public string Color { get => _color; set { _color = value ?? "#554B68"; Changed(); } }
    [JsonPropertyName("deleted")] public bool Deleted { get; set; }
    [JsonPropertyName("pinned")] public bool Pinned { get => _pinned; set { _pinned = value; Changed(); Changed(nameof(PinGlyph)); } }
    [JsonPropertyName("updated_at")] public long UpdatedAt { get => _updatedAt; set { _updatedAt = value; Changed(); Changed(nameof(UpdatedLabel)); } }
    [JsonPropertyName("updated_by")] public string UpdatedBy { get; set; } = "";
    [JsonPropertyName("marked")] public bool Marked { get; set; }
    [JsonPropertyName("marker_line")] public int? MarkerLine { get; set; }
    [JsonIgnore] public string Preview => Text.Split('\n', 2)[0] is { Length: > 0 } first ? first : "New note";
    [JsonIgnore] public string BodyPreview => string.Join("\n", Text.Split('\n').Skip(1).Where(line => !string.IsNullOrWhiteSpace(line)).Take(2));
    [JsonIgnore] public string PinGlyph => Pinned ? "📌" : "";
    [JsonIgnore] public string UpdatedLabel => DateTimeOffset.FromUnixTimeMilliseconds(Math.Max(0, UpdatedAt)).ToLocalTime().ToString("g");
    private void Changed([CallerMemberName] string? name = null) => PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(name));
}

public sealed class NoteColorConverter : System.Windows.Data.IValueConverter
{
    public object Convert(object value, Type targetType, object parameter, System.Globalization.CultureInfo culture)
    {
        try { return (Brush)new BrushConverter().ConvertFromString(value?.ToString() ?? "#554B68")!; }
        catch { return Brushes.White; }
    }
    public object ConvertBack(object value, Type targetType, object parameter, System.Globalization.CultureInfo culture) => throw new NotSupportedException();
}
