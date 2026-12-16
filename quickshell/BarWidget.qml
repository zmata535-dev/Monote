import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Quickshell
import Quickshell.Io
import qs.Commons
import qs.Commons as Commons
import qs.Ui

BarWidget {
    id: root

    moduleName: "zm-monote"
    implicitWidth: button.implicitWidth
    implicitHeight: button.implicitHeight
    property bool popupOpen: false
    property var notes: []
    property int selectedIndex: 0
    property string host: ""
    property string status: ""
    property string statusKey: ""
    property string statusArg: ""
    property bool busy: false
    readonly property var palette: ["#FFF2A8", "#FFD6E7", "#D7F5D0", "#D9E9FF", "#E9DCFF", "#FFE0BD", "#CFFAFE", "#FCE7F3", "#E2F0CB", "#FFE4E1", "#E0F2FE", "#F3E8FF", "#FEF3C7", "#DCFCE7", "#F1F5F9", "#FECACA"]
    readonly property string dataDir: Quickshell.env("XDG_DATA_HOME") || (Quickshell.env("HOME") + "/.local/share")
    readonly property string storagePath: dataDir + "/Monote/notes.json"
    readonly property string settingsPath: dataDir + "/Monote/settings.json"
    readonly property string helperPath: Qt.resolvedUrl("sync_helper.py").toString().replace("file://", "")

    Commons.Translations { id: strings; directory: Qt.resolvedUrl("i18n") }

    function setStatus(key, arg) {
        statusKey = key
        statusArg = arg === undefined ? "" : String(arg)
        status = ""
    }

    function safeParse(raw, fallback) {
        try { return JSON.parse(String(raw || "")) } catch (error) { return fallback }
    }
    function saveNotes() {
        notesSaveTimer.stop()
        notesFile.setText(JSON.stringify(notes, null, 2) + "\n")
    }
    function saveSettings() { settingsFile.setText(JSON.stringify({ ip: host, port: 45455 }, null, 2) + "\n") }
    function currentNote() { return notes.length && selectedIndex >= 0 && selectedIndex < notes.length ? notes[selectedIndex] : null }
    function visibleNotes() { return notes.filter(function(note) { return !note.deleted }) }
    function addNote() {
        var note = { id: makeId(), text: "", color: palette[4], deleted: false, updated_at: Date.now(), updated_by: "quickshell:" + Quickshell.env("HOSTNAME") }
        notes = [note].concat(notes)
        selectedIndex = 0
        saveNotes()
        setStatus("status.created")
    }
    function makeId() {
        return "xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx".replace(/[xy]/g, function(c) {
            var r = Math.random() * 16 | 0
            return (c === "x" ? r : (r & 3 | 8)).toString(16)
        })
    }
    function updateCurrentText(value) {
        var note = currentNote()
        if (!note) return
        note.text = value
        note.updated_at = Date.now()
        note.updated_by = "quickshell"
        notes = notes.slice()
        notesSaveTimer.restart()
    }
    function setCurrentColor(color) {
        var note = currentNote()
        if (!note) return
        note.color = color
        note.updated_at = Date.now()
        note.updated_by = "quickshell"
        notes = notes.slice()
        saveNotes()
    }
    function deleteCurrent() {
        if (!notes.length) return
        notes.splice(selectedIndex, 1)
        selectedIndex = Math.max(0, Math.min(selectedIndex, notes.length - 1))
        notes = notes.slice()
        saveNotes()
        setStatus("status.deleted_local")
    }
    function invokeSync(mode) {
        if (busy) { setStatus("status.busy"); return }
        var note = currentNote()
        if (mode !== "discover" && !host.trim()) { setStatus("status.enter_server"); return }
        if (mode !== "discover" && !note) { setStatus("status.select_note"); return }
        if (note) saveNotes()
        busy = true
        setStatus(mode === "discover" ? "status.searching" : (mode === "push" ? "status.pushing" : "status.pulling"))
        var args = ["python3", helperPath, mode]
        syncProcess.payload = ""
        syncProcess.stdinEnabled = mode === "push"
        if (mode !== "discover") {
            args.push(host.trim(), "45455")
            if (mode === "push") syncProcess.payload = JSON.stringify(note)
            else args.push(note.id)
        }
        syncProcess.command = args
        syncProcess.running = true
    }
    function onSyncResult(raw, exitCode) {
        busy = false
        var result = safeParse(raw, null)
        if (exitCode !== 0 || !result || !result.ok) {
            statusKey = ""
            status = result && result.error ? result.error : strings.t("status.sync_failed")
            return
        }
        if (result.mode === "discover") {
            host = result.ip
            saveSettings()
            setStatus("status.found", result.device + " at " + result.ip)
        } else if (result.mode === "push") {
            var canonical = (result.notes || []).find(function(item) { return item.id === result.id })
            if (!canonical) {
                setStatus("status.push_missing")
            } else if (canonical.deleted) {
                notes = notes.filter(function(item) { return item.id !== result.id })
                selectedIndex = Math.max(0, Math.min(selectedIndex, notes.length - 1))
                saveNotes()
                setStatus("status.deleted_server")
            } else {
                for (var j = 0; j < notes.length; j++) if (notes[j].id === result.id) notes[j] = canonical
                notes = notes.slice()
                saveNotes()
                setStatus("status.pushed")
            }
        } else {
            var found = (result.notes || []).find(function(item) { return item.id === result.id })
            if (!found) setStatus("status.no_server_copy")
            else if (found.deleted) {
                notes = notes.filter(function(item) { return item.id !== found.id })
                selectedIndex = Math.max(0, Math.min(selectedIndex, notes.length - 1))
                saveNotes()
                setStatus("status.deleted_server")
            } else {
                for (var i = 0; i < notes.length; i++) if (notes[i].id === found.id) notes[i] = found
                notes = notes.slice()
                saveNotes()
                setStatus("status.pulled")
            }
        }
    }
    function close() { popupOpen = false }

    IpcHandler {
        target: "zm-monote"
        function open(): void { root.popupOpen = true }
        function toggle(): string {
            root.popupOpen = !root.popupOpen
            return root.popupOpen ? "open" : "closed"
        }
    }

    FileView {
        id: notesFile
        path: root.storagePath
        watchChanges: false
        printErrors: false
        onLoaded: {
            var parsed = root.safeParse(text(), [])
            root.notes = Array.isArray(parsed) ? parsed.filter(function(note) { return note && !note.deleted }) : []
            if (root.notes.length) root.selectedIndex = 0
        }
        onLoadFailed: root.notes = []
    }
    FileView {
        id: settingsFile
        path: root.settingsPath
        watchChanges: false
        printErrors: false
        onLoadFailed: {}
    }
    Timer {
        id: notesSaveTimer
        interval: 250
        repeat: false
        onTriggered: root.saveNotes()
    }
    Process {
        id: initProcess
        command: ["python3", root.helperPath, "init"]
        running: false
        stdout: StdioCollector {
            waitForEnd: true
            onStreamFinished: {
                var result = root.safeParse(text, null)
                if (!result || !result.ok) {
                    root.statusKey = ""
                    root.status = result && result.error ? result.error : strings.t("status.data_failed")
                    return
                }
            root.notes = Array.isArray(result.notes) ? result.notes.filter(function(note) { return note && !note.deleted }) : []
                root.host = result.settings && typeof result.settings.ip === "string" ? result.settings.ip : ""
                if (root.notes.length) root.selectedIndex = 0
            }
        }
    }
    Process {
        id: syncProcess
        running: false
        stdinEnabled: false
        property string payload: ""
        onStarted: {
            if (stdinEnabled) write(payload)
            payload = ""
            stdinEnabled = false
        }
        stdout: StdioCollector {
            id: syncOutput
            waitForEnd: true
        }
        onExited: function(exitCode) { root.onSyncResult(String(syncOutput.text || ""), exitCode) }
    }

    WidgetButton {
        id: button
        anchors.fill: parent
        bar: root.bar
        text: "󰈙"
        tooltipText: "Monote"
        active: root.popupOpen
        onPressed: function(mouseButton) {
            if (mouseButton === Qt.LeftButton) root.popupOpen = !root.popupOpen
        }
    }

    PopupCard {
        id: popup
        anchorItem: root
        bar: root.bar
        owner: root
        open: root.popupOpen
        contentWidth: popup.fittedContentWidth(Style.space(430))
        contentHeight: popup.fittedContentHeight(content.implicitHeight)

        Column {
            id: content
            width: parent.width
            spacing: Style.space(8)

            RowLayout {
                width: parent.width
                Text {
                    Layout.fillWidth: true
                    textFormat: Text.PlainText
                    text: strings.t("title")
                    color: Commons.Color.popups.text
                    font.family: Style.font.family
                    font.pixelSize: Style.font.subtitle
                    font.bold: true
                }
                Button {
                    text: "+"
                    ToolTip.text: strings.t("add_note")
                    onClicked: root.addNote()
                }
            }

            RowLayout {
                width: parent.width
                TextField {
                    id: hostInput
                    Layout.fillWidth: true
                    placeholderText: strings.t("server.placeholder")
                    text: root.host
                    onTextEdited: root.host = text
                    onEditingFinished: root.saveSettings()
                }
                Button { text: strings.t("discover"); enabled: !root.busy; onClicked: root.invokeSync("discover") }
            }

            ListView {
                id: notesList
                width: parent.width
                height: Math.min(contentHeight, Style.space(154))
                visible: root.visibleNotes().length > 0
                clip: true
                model: root.visibleNotes()
                spacing: Style.space(4)
                delegate: Rectangle {
                    required property var modelData
                    required property int index
                    width: notesList.width
                    height: Style.space(36)
                    radius: Style.spacing.labelGap
                    color: modelData.color || root.palette[4]
                    border.width: root.selectedIndex === index ? 2 : 0
                    border.color: Commons.Color.accent
                    Text {
                        anchors.fill: parent
                        anchors.leftMargin: Style.space(10)
                        anchors.rightMargin: Style.space(8)
                        verticalAlignment: Text.AlignVCenter
                        elide: Text.ElideRight
                        textFormat: Text.PlainText
                        text: String(modelData.text || "").split("\n")[0] || strings.t("new_note")
                        color: "#292929"
                    }
                    MouseArea { anchors.fill: parent; onClicked: root.selectedIndex = index }
                }
            }

            TextArea {
                id: editor
                width: parent.width
                height: Style.space(166)
                visible: !!root.currentNote()
                wrapMode: TextEdit.Wrap
                placeholderText: strings.t("editor.placeholder")
                text: root.currentNote() ? String(root.currentNote().text || "") : ""
                onTextChanged: if (activeFocus) root.updateCurrentText(text)
                background: Rectangle {
                    radius: Style.spacing.labelGap
                    color: root.currentNote() ? (root.currentNote().color || root.palette[4]) : root.palette[4]
                }
            }

            Flow {
                width: parent.width
                spacing: Style.space(4)
                Repeater {
                    model: root.palette
                    delegate: Rectangle {
                        required property string modelData
                        width: Style.space(18)
                        height: Style.space(18)
                        radius: Style.spacing.labelGap
                        color: modelData
                        border.width: root.currentNote() && root.currentNote().color === modelData ? 2 : 1
                        border.color: Commons.Color.popups.text
                        MouseArea { anchors.fill: parent; onClicked: root.setCurrentColor(modelData) }
                    }
                }
            }

            RowLayout {
                width: parent.width
                Button { text: strings.t("push"); enabled: !root.busy && !!root.currentNote(); onClicked: root.invokeSync("push") }
                Button { text: strings.t("pull"); enabled: !root.busy && !!root.currentNote(); onClicked: root.invokeSync("pull") }
                Button {
                    text: strings.t("mark_line")
                    enabled: !!root.currentNote()
                    onClicked: {
                        var note = root.currentNote()
                        note.marker_line = editor.getText(0, editor.cursorPosition).split("\n").length - 1
                        note.updated_at = Date.now()
                        note.updated_by = "quickshell"
                        root.notes = root.notes.slice()
                        root.saveNotes()
                        root.setStatus("status.marker_set", note.marker_line + 1)
                    }
                }
                Button {
                    text: strings.t("goto_mark")
                    enabled: !!root.currentNote() && root.currentNote().marker_line !== undefined && root.currentNote().marker_line !== null
                    onClicked: {
                        var line = Number(root.currentNote().marker_line)
                        var start = 0
                        for (var i = 0; i < line; i++) {
                            start = editor.text.indexOf("\n", start)
                            if (start < 0) break
                            start++
                        }
                        editor.forceActiveFocus()
                        editor.cursorPosition = Math.max(0, start)
                    }
                }
                Button { text: strings.t("delete"); enabled: !!root.currentNote(); onClicked: root.deleteCurrent() }
            }

            Text {
                width: parent.width
                visible: root.status.length > 0 || root.statusKey.length > 0
                textFormat: Text.PlainText
                text: root.statusKey
                      ? (root.statusArg.length ? strings.t(root.statusKey).arg(root.statusArg) : strings.t(root.statusKey))
                      : root.status
                color: Commons.Color.popups.text
                font.family: Style.font.family
                font.pixelSize: Style.font.caption
                wrapMode: Text.Wrap
            }
        }
    }

    Component.onCompleted: initProcess.running = true
}
