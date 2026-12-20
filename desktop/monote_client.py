#!/usr/bin/env python3
"""Monote terminal client for Windows cmd, Linux terminals, and Python."""
import json
import os
import platform
import select
import shutil
import socket
import subprocess
import sys
import textwrap
import time
import urllib.error
import urllib.request
import webbrowser
import uuid
from contextlib import contextmanager
from pathlib import Path

DISCOVERY_PORT = 45454
DEFAULT_HTTP_PORT = 45455
COLORS = ["#1D222A", "#2A1A23", "#4A1D24", "#473020", "#453A10", "#173322", "#192D4A", "#322640", "#40202B"]
COLOR_NAMES = ["Charcoal", "Raisin", "Burgundy", "Umber", "Ochre", "Forest", "Navy", "Purple", "Wine"]
DEVICE = platform.node() or "desktop-client"
APP_VERSION = "1.1.0"
RELEASES_API = "https://api.github.com/repos/zmata535-dev/Monote/releases/latest"
RELEASE_PAGE = "https://github.com/zmata535-dev/Monote/releases/latest"


class QuitRequested(Exception):
    """Raised by TUI menus when the user presses q to exit immediately."""


WINDOWS_MOUSE_INPUT = False


def data_path():
    if os.name == "nt":
        base = Path(os.environ.get("APPDATA", Path.home()))
    else:
        base = Path(os.environ.get("XDG_DATA_HOME", Path.home() / ".local" / "share"))
    folder = base / "Monote"
    folder.mkdir(parents=True, exist_ok=True)
    return folder / "notes.json", folder / "settings.json"


NOTES_FILE, SETTINGS_FILE = data_path()


def load_json(path, fallback):
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError):
        return fallback


def save_notes(notes):
    NOTES_FILE.write_text(json.dumps(notes, ensure_ascii=False, indent=2), encoding="utf-8")


def save_settings(settings):
    SETTINGS_FILE.write_text(json.dumps(settings, indent=2), encoding="utf-8")


def merge_notes(*groups):
    by_id = {}
    for group in groups:
        for note in group:
            if not isinstance(note, dict) or not note.get("id"):
                continue
            old = by_id.get(note["id"])
            rank = (int(note.get("updated_at", 0)), str(note.get("updated_by", "")))
            old_rank = (int(old.get("updated_at", 0)), str(old.get("updated_by", ""))) if old else None
            if old is None or rank > old_rank:
                by_id[note["id"]] = note
    return sorted(by_id.values(), key=lambda note: int(note.get("updated_at", 0)), reverse=True)


def replace_notes(server_notes):
    """Use the broadcaster snapshot as the complete canonical client note set."""
    return merge_notes(server_notes)


def visible_notes(notes):
    return [note for note in notes if not note.get("deleted", False) or note.get("delete_requested", False)]


def make_note(text, color, old=None, deleted=False):
    stamp = int(time.time() * 1000)
    if old:
        stamp = max(stamp, int(old.get("updated_at", 0)) + 1)
    note = {"id": old["id"] if old else str(uuid.uuid4()), "text": text, "color": color,
            "deleted": deleted, "updated_at": stamp, "updated_by": DEVICE}
    if old and "marked" in old:
        note["marked"] = bool(old["marked"])
    if old and "marker_line" in old:
        note["marker_line"] = old["marker_line"]
    return note


def clipboard_text():
    """Read Unicode text from the system clipboard when the platform supports it."""
    if os.name == "nt":
        try:
            import ctypes
            user32 = ctypes.windll.user32
            kernel32 = ctypes.windll.kernel32
            user32.OpenClipboard.argtypes = [ctypes.c_void_p]
            user32.OpenClipboard.restype = ctypes.c_int
            user32.GetClipboardData.argtypes = [ctypes.c_uint]
            user32.GetClipboardData.restype = ctypes.c_void_p
            kernel32.GlobalLock.argtypes = [ctypes.c_void_p]
            kernel32.GlobalLock.restype = ctypes.c_void_p
            kernel32.GlobalUnlock.argtypes = [ctypes.c_void_p]
            kernel32.GlobalUnlock.restype = ctypes.c_int
            if not user32.OpenClipboard(None):
                return ""
            try:
                handle = user32.GetClipboardData(13)  # CF_UNICODETEXT
                if not handle:
                    return ""
                pointer = kernel32.GlobalLock(handle)
                if not pointer:
                    return ""
                try:
                    return ctypes.wstring_at(pointer)
                finally:
                    kernel32.GlobalUnlock(handle)
            finally:
                user32.CloseClipboard()
        except Exception:
            return ""

    commands = (
        ("wl-paste", "--no-newline"),
        ("xclip", "-selection", "clipboard", "-o"),
        ("xsel", "--clipboard", "--output"),
    )
    for command in commands:
        try:
            result = subprocess.run(command, check=True, stdout=subprocess.PIPE,
                                    stderr=subprocess.DEVNULL, timeout=2)
            return result.stdout.decode("utf-8", errors="replace")
        except (OSError, subprocess.SubprocessError):
            continue
    return ""


def normalize_newlines(text):
    return text.replace("\r\n", "\n").replace("\r", "\n")


def read_body_windows(prompt, initial=""):
    return _read_body_editor(prompt, initial)


def read_body_posix(prompt, initial=""):
    if not sys.stdin.isatty():
        return normalize_newlines(input(prompt))
    return _read_body_editor(prompt, initial)


def _read_body_editor(prompt, initial=""):
    """Edit a multiline note with a movable cursor on either desktop platform."""
    value = normalize_newlines(initial)
    cursor = len(value)
    width = max(20, shutil.get_terminal_size(fallback=(80, 24)).columns)
    header = prompt + "←/→ move · Home/End line · Ctrl+A/E line start/end · Ctrl+V paste · Enter save"

    def redraw():
        before = value[:cursor]
        lines = value.split("\n")
        line_index = before.count("\n")
        column = len(before.rsplit("\n", 1)[-1])
        display_row = sum(max(1, (len(line) + width - 1) // width) for line in lines[:line_index])
        display_row += column // width
        display_col = column % width
        sys.stdout.write("\033[H\033[J" + header + "\n" + value)
        end_row = sum(max(1, (len(line) + width - 1) // width) for line in lines) - 1
        up = end_row - display_row
        if up:
            sys.stdout.write(f"\033[{up}A")
        sys.stdout.write(f"\r\033[{display_col + 1}G")
        sys.stdout.flush()

    if os.name != "nt":
        import termios
        import tty
        fd = sys.stdin.fileno()
        previous = termios.tcgetattr(fd)
        tty.setraw(fd)
    else:
        previous = None
    if os.name != "nt":
        sys.stdout.write("\033[?2004h")
        sys.stdout.flush()
    redraw()
    try:
        while True:
            key = read_key()
            if isinstance(key, tuple) and key[0] == "PASTE":
                pasted = normalize_newlines(key[1])
                value = value[:cursor] + pasted + value[cursor:]
                cursor += len(pasted)
                redraw()
                continue
            if key == "ENTER":
                break
            if key in ("LEFT", "RIGHT", "HOME", "END"):
                if key == "LEFT":
                    cursor = max(0, cursor - 1)
                elif key == "RIGHT":
                    cursor = min(len(value), cursor + 1)
                elif key == "HOME":
                    cursor = value.rfind("\n", 0, cursor) + 1
                else:
                    end = value.find("\n", cursor)
                    cursor = len(value) if end < 0 else end
            elif key == "BACKSPACE":
                if cursor:
                    value = value[:cursor - 1] + value[cursor:]
                    cursor -= 1
            elif key == "DELETE":
                if cursor < len(value):
                    value = value[:cursor] + value[cursor + 1:]
            elif key in ("\x01",):  # Ctrl+A: start of line
                cursor = value.rfind("\n", 0, cursor) + 1
            elif key == "\x05":  # Ctrl+E: end of line
                end = value.find("\n", cursor)
                cursor = len(value) if end < 0 else end
            elif key == "\x16":
                pasted = normalize_newlines(clipboard_text())
                value = value[:cursor] + pasted + value[cursor:]
                cursor += len(pasted)
            elif key and len(key) == 1 and key.isprintable():
                value = value[:cursor] + key + value[cursor:]
                cursor += len(key)
            else:
                continue
            redraw()
        sys.stdout.write("\r\n")
    finally:
        if os.name != "nt":
            sys.stdout.write("\033[?2004l")
            sys.stdout.flush()
            termios.tcsetattr(fd, termios.TCSADRAIN, previous)
    return normalize_newlines(value)


def read_note_body(prompt="Note body (paste to include newlines and tabs): ", initial=""):
    if os.name == "nt":
        return read_body_windows(prompt + "Ctrl+V pastes clipboard; Enter saves.\n", initial)
    return read_body_posix(prompt + "Ctrl+Shift+V pastes; Enter saves.\n", initial)


def discover_host(timeout=3.0):
    found = {}
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    try:
        sock.bind(("", DISCOVERY_PORT))
        sock.settimeout(0.4)
        until = time.monotonic() + timeout
        while time.monotonic() < until:
            try:
                data, address = sock.recvfrom(4096)
            except socket.timeout:
                continue
            try:
                beacon = json.loads(data.decode("utf-8"))
            except (UnicodeDecodeError, json.JSONDecodeError):
                continue
            if beacon.get("app") == "monote" and beacon.get("kind") == "host":
                found = {"ip": address[0], "port": int(beacon.get("port", DEFAULT_HTTP_PORT)),
                         "device": beacon.get("device", "Monote broadcaster")}
                break
    finally:
        sock.close()
    return found


def request_host(settings, push=False, notes=None):
    ip = settings.get("ip", "").strip()
    if not ip:
        raise RuntimeError("No broadcaster set. Use Discover / connect first.")
    port = int(settings.get("port", DEFAULT_HTTP_PORT))
    url = f"http://{ip}:{port}/v1/{'sync' if push else 'notes'}"
    wire_notes = [{key: value for key, value in note.items() if key != "sync_status"}
                  for note in (notes or []) if isinstance(note, dict)]
    body = json.dumps({"notes": wire_notes}).encode("utf-8") if push else None
    req = urllib.request.Request(url, data=body,
                                 headers={"Content-Type": "application/json"} if push else {},
                                 method="POST" if push else "GET")
    try:
        with urllib.request.urlopen(req, timeout=6) as response:
            packet = json.loads(response.read().decode("utf-8"))
    except (urllib.error.URLError, TimeoutError, json.JSONDecodeError) as exc:
        raise RuntimeError(f"Could not sync with {ip}:{port}: {exc}") from exc
    if packet.get("app") != "monote" or not isinstance(packet.get("notes"), list):
        raise RuntimeError("Broadcaster returned an invalid Monote response.")
    return packet["notes"]


def clear_screen():
    if os.name == "nt":
        os.system("cls")
    else:
        sys.stdout.write("\033[2J\033[H")
        sys.stdout.flush()


def enable_windows_ansi():
    if os.name == "nt":
        try:
            import ctypes
            handle = ctypes.windll.kernel32.GetStdHandle(-11)
            mode = ctypes.c_uint()
            if ctypes.windll.kernel32.GetConsoleMode(handle, ctypes.byref(mode)):
                ctypes.windll.kernel32.SetConsoleMode(handle, mode.value | 0x0004)
        except Exception:
            pass


@contextmanager
def mouse_reporting():
    """Enable terminal wheel events while a note is open, then restore modes."""
    global WINDOWS_MOUSE_INPUT
    input_handle = input_mode = None
    kernel32 = None
    if os.name == "nt":
        try:
            import ctypes
            kernel32 = ctypes.windll.kernel32
            kernel32.GetStdHandle.argtypes = [ctypes.c_int]
            kernel32.GetStdHandle.restype = ctypes.c_void_p
            kernel32.GetConsoleMode.argtypes = [ctypes.c_void_p, ctypes.POINTER(ctypes.c_uint)]
            kernel32.GetConsoleMode.restype = ctypes.c_int
            kernel32.SetConsoleMode.argtypes = [ctypes.c_void_p, ctypes.c_uint]
            kernel32.SetConsoleMode.restype = ctypes.c_int
            input_handle = kernel32.GetStdHandle(-10)
            mode = ctypes.c_uint()
            if kernel32.GetConsoleMode(input_handle, ctypes.byref(mode)):
                input_mode = mode.value
                mouse_mode = (input_mode | 0x0010 | 0x0080 | 0x0200) & ~0x0040
                if kernel32.SetConsoleMode(input_handle, mouse_mode):
                    WINDOWS_MOUSE_INPUT = True
        except Exception:
            kernel32 = None
    enabled = sys.stdin.isatty() and sys.stdout.isatty()
    if enabled:
        sys.stdout.write("\033[?1000h\033[?1006h")
        sys.stdout.flush()
    try:
        yield
    finally:
        if enabled:
            sys.stdout.write("\033[?1006l\033[?1000l")
            sys.stdout.flush()
        WINDOWS_MOUSE_INPUT = False
        if kernel32 is not None and input_mode is not None:
            try:
                kernel32.SetConsoleMode(input_handle, input_mode)
            except Exception:
                pass


def decode_csi(sequence):
    if sequence.startswith("<"):
        parts = sequence[1:-1].split(";")
        if len(parts) == 3:
            try:
                button = int(parts[0])
                if button & 64:
                    return "WHEEL_UP" if button & 1 == 0 else "WHEEL_DOWN"
                return "MOUSE"
            except ValueError:
                return ""
    return {"A": "UP", "B": "DOWN", "C": "RIGHT", "D": "LEFT",
            "5~": "PAGEUP", "6~": "PAGEDOWN", "3~": "DELETE", "H": "HOME", "1~": "HOME",
            "F": "END", "4~": "END"}.get(sequence, "")


def read_windows_console_event():
    import ctypes

    class Coord(ctypes.Structure):
        _fields_ = [("X", ctypes.c_short), ("Y", ctypes.c_short)]

    class KeyEvent(ctypes.Structure):
        _fields_ = [("key_down", ctypes.c_int), ("repeat", ctypes.c_ushort),
                    ("virtual_key", ctypes.c_ushort), ("virtual_scan", ctypes.c_ushort),
                    ("char", ctypes.c_wchar), ("control", ctypes.c_uint)]

    class MouseEvent(ctypes.Structure):
        _fields_ = [("position", Coord), ("buttons", ctypes.c_uint),
                    ("control", ctypes.c_uint), ("flags", ctypes.c_uint)]

    class EventUnion(ctypes.Union):
        _fields_ = [("key", KeyEvent), ("mouse", MouseEvent), ("raw", ctypes.c_ubyte * 16)]

    class InputRecord(ctypes.Structure):
        _fields_ = [("event_type", ctypes.c_ushort), ("event", EventUnion)]

    kernel32 = ctypes.windll.kernel32
    kernel32.GetStdHandle.argtypes = [ctypes.c_int]
    kernel32.GetStdHandle.restype = ctypes.c_void_p
    kernel32.ReadConsoleInputW.argtypes = [ctypes.c_void_p, ctypes.POINTER(InputRecord),
                                           ctypes.c_uint, ctypes.POINTER(ctypes.c_uint)]
    kernel32.ReadConsoleInputW.restype = ctypes.c_int
    kernel32.PeekConsoleInputW.argtypes = [ctypes.c_void_p, ctypes.POINTER(InputRecord),
                                           ctypes.c_uint, ctypes.POINTER(ctypes.c_uint)]
    kernel32.PeekConsoleInputW.restype = ctypes.c_int
    kernel32.WaitForSingleObject.argtypes = [ctypes.c_void_p, ctypes.c_uint]
    kernel32.WaitForSingleObject.restype = ctypes.c_uint
    handle = kernel32.GetStdHandle(-10)
    key_names = {0x25: "LEFT", 0x26: "UP", 0x27: "RIGHT", 0x28: "DOWN",
                 0x21: "PAGEUP", 0x22: "PAGEDOWN", 0x24: "HOME", 0x23: "END",
                 0x0D: "ENTER", 0x1B: "ESC", 0x08: "BACKSPACE", 0x2E: "DELETE"}

    def peek_record(timeout_ms=0):
        if timeout_ms and kernel32.WaitForSingleObject(handle, timeout_ms) != 0:
            return None
        record = InputRecord()
        count = ctypes.c_uint()
        if not kernel32.PeekConsoleInputW(handle, ctypes.byref(record), 1, ctypes.byref(count)) or not count.value:
            return None
        return record

    def take_record():
        record = InputRecord()
        count = ctypes.c_uint()
        if not kernel32.ReadConsoleInputW(handle, ctypes.byref(record), 1, ctypes.byref(count)) or not count.value:
            return None
        return record

    def read_csi_after_escape():
        following = peek_record(60)
        if following is None or following.event_type != 1 or not following.event.key.key_down or following.event.key.char != "[":
            return "ESC"
        take_record()
        sequence = ""
        deadline = time.monotonic() + 0.12
        while time.monotonic() < deadline:
            following = peek_record(10)
            if following is None:
                continue
            if following.event_type == 2:
                wheel = following.event.mouse
                take_record()
                if wheel.flags & 0x0004:
                    delta = ctypes.c_short((wheel.buttons >> 16) & 0xffff).value
                    return "WHEEL_UP" if delta > 0 else "WHEEL_DOWN"
                continue
            if following.event_type != 1 or not following.event.key.key_down:
                take_record()
                continue
            char = following.event.key.char
            if not char or char == "\x00":
                take_record()
                continue
            take_record()
            sequence += char
            if 0x40 <= ord(char[-1]) <= 0x7e:
                return decode_csi(sequence)
        return "ESC"

    while True:
        record = take_record()
        if record is None:
            kernel32.WaitForSingleObject(handle, 100)
            continue
        if record.event_type == 1 and record.event.key.key_down and record.event.key.char == "\x1b":
            return read_csi_after_escape()
        if record.event_type == 1 and record.event.key.key_down:
            key = record.event.key
            if key.virtual_key == 0x03 or key.char == "\x03":
                raise KeyboardInterrupt
            if key.char == "\t":
                return "TAB"
            return key_names.get(key.virtual_key, key.char)
        if record.event_type == 2:
            mouse = record.event.mouse
            if mouse.flags & 0x0004:  # MOUSE_WHEELED
                delta = ctypes.c_short((mouse.buttons >> 16) & 0xffff).value
                return "WHEEL_UP" if delta > 0 else "WHEEL_DOWN"
        if record.event_type == 0:
            return ""


def read_key():
    if os.name == "nt":
        if WINDOWS_MOUSE_INPUT:
            return read_windows_console_event()
        import msvcrt
        char = msvcrt.getwch()
        if char in ("\x00", "\xe0"):
            return {"H": "UP", "P": "DOWN", "K": "LEFT", "M": "RIGHT",
                    "I": "PAGEUP", "Q": "PAGEDOWN", "G": "HOME", "O": "END",
                    "S": "DELETE"}.get(msvcrt.getwch(), "")
        if char in ("\r", "\n"):
            return "ENTER"
        if char == "\t":
            return "TAB"
        if char == "\x1b":
            if not msvcrt.kbhit():
                return "ESC"
            second = msvcrt.getwch()
            if second != "[":
                return "ESC"
            sequence = ""
            deadline = time.monotonic() + 0.1
            while time.monotonic() < deadline:
                if not msvcrt.kbhit():
                    time.sleep(0.001)
                    continue
                part = msvcrt.getwch()
                sequence += part
                if part and 0x40 <= ord(part[-1]) <= 0x7e:
                    break
            return decode_csi(sequence)
        if char == "\x03":
            raise KeyboardInterrupt
        return char
    if not sys.stdin.isatty():
        value = input("Select: ").strip()
        return value[:1] if value else "ENTER"
    import termios
    import tty
    fd = sys.stdin.fileno()
    old = termios.tcgetattr(fd)
    try:
        tty.setraw(fd)
        char = os.read(fd, 1)
        if char == b"\x1b":
            if not select.select([fd], [], [], 0.08)[0]:
                return "ESC"
            second = os.read(fd, 1)
            if second != b"[" or not select.select([fd], [], [], 0.08)[0]:
                return "ESC"
            sequence = bytearray()
            while select.select([fd], [], [], 0.08)[0]:
                part = os.read(fd, 1)
                sequence.extend(part)
                if part and 0x40 <= part[0] <= 0x7e:
                    break
            sequence_text = bytes(sequence).decode("ascii", errors="ignore")
            if sequence_text == "200~":
                pasted = bytearray()
                ending = b"\x1b[201~"
                pending = bytearray()
                while True:
                    part = os.read(fd, 1)
                    if not part:
                        break
                    pending.extend(part)
                    if pending.endswith(ending):
                        pasted.extend(pending[:-len(ending)])
                        break
                    while pending and not ending.startswith(pending):
                        pasted.append(pending.pop(0))
                return ("PASTE", pasted.decode("utf-8", errors="replace"))
            return decode_csi(sequence_text)
        if char in (b"\r", b"\n"):
            return "ENTER"
        if char == b"\t":
            return "TAB"
        if char == b"\x03":
            raise KeyboardInterrupt
        if char in (b"\x7f", b"\x08"):
            return "BACKSPACE"
        if char[0] >= 0xC2:
            size = 2 if char[0] < 0xE0 else 3 if char[0] < 0xF0 else 4
            tail = bytearray(char)
            while len(tail) < size:
                tail.extend(os.read(fd, 1))
            return tail.decode("utf-8", errors="replace")
        return char.decode("utf-8", errors="ignore")
    finally:
        termios.tcsetattr(fd, termios.TCSADRAIN, old)


def read_menu(options, redraw=None):
    """Arrow keys move; a numbered key runs that action without Enter."""
    if not options:
        return None
    selected = 0
    while True:
        if redraw:
            redraw(selected)
        key = read_key()
        if key.lower() == "q":
            raise QuitRequested
        if key == "UP":
            selected = (selected - 1) % len(options)
        elif key == "DOWN":
            selected = (selected + 1) % len(options)
        elif key == "ENTER":
            return options[selected][0]
        elif key in ("ESC", "BACKSPACE"):
            return None
        else:
            for action, _label in options:
                if str(action) == key:
                    return action


def note_color(text, color):
    try:
        red, green, blue = (int(color[i:i + 2], 16) for i in (1, 3, 5))
        return f"\033[38;2;{255-red};{255-green};{255-blue}m{text}\033[0m"
    except (TypeError, ValueError, IndexError):
        return text


MAIN_MENU = [("1", "Open note"), ("2", "New note"), ("3", "Discover / connect"),
             ("4", "Refresh"), ("5", "About / check updates"), ("6", "Quit")]


def version_tuple(value):
    return tuple(int("".join(c for c in part if c.isdigit()) or 0)
                 for part in value.lstrip("v").split("."))


def about_and_check_updates():
    print(f"Monote TUI · Version {APP_VERSION}")
    try:
        request = urllib.request.Request(RELEASES_API, headers={"Accept": "application/vnd.github+json", "User-Agent": "Monote"})
        with urllib.request.urlopen(request, timeout=6) as response:
            release = json.loads(response.read(65536).decode("utf-8"))
        latest = str(release.get("tag_name", "")).lstrip("v")
        if not latest:
            print("Could not read the latest release version.")
        elif version_tuple(latest) > version_tuple(APP_VERSION):
            print(f"Version {latest} is available.")
            if input("Open the release page in your browser? [y/N] ").strip().lower() == "y":
                webbrowser.open(RELEASE_PAGE)
        else:
            print(f"You have the latest version ({APP_VERSION}).")
    except Exception as error:
        print(f"Could not check for updates: {error}")
    input("\nPress Enter to return to Monote.")


def draw(notes, settings, message="", selected=0):
    clear_screen()
    host = settings.get("ip") or "not connected"
    print("MONOTE  |  local notes with optional LAN sync")
    print(f"Monote Server: {host}:{settings.get('port', DEFAULT_HTTP_PORT)}")
    print("=" * 62)
    rows = visible_notes(notes)
    if not rows:
        print("  No notes yet.")
    width = max(24, shutil.get_terminal_size(fallback=(80, 24)).columns - 8)
    for index, note in enumerate(rows, 1):
        body = str(note.get("text", ""))
        preview = body.splitlines()[0] if body.splitlines() else ""
        if len(preview) > width:
            preview = preview[:max(1, width - 1)] + "…"
        if "\n" in body:
            preview += " …"
        marker = "⚑ DELETE · " if note.get("delete_requested", False) else ("⚑ " if note.get("marked", False) or note.get("marker_line") is not None else "")
        print(f"{index:>2}. {marker}" + note_color(preview, note.get("color", COLORS[0])))
    print("=" * 62)
    for index, (key, label) in enumerate(MAIN_MENU):
        prefix = "\033[1m> " if index == selected else "  "
        suffix = "\033[0m" if index == selected else ""
        print(f"{prefix}{key} {label}{suffix}")
    if message:
        print(f"\n{message}")


def choose_note(notes, prompt="Choose a note"):
    rows = visible_notes(notes)
    if not rows:
        return None
    selected = 0
    while True:
        clear_screen()
        print(prompt)
        print("Use ↑/↓ and Enter, or press a note number to open immediately. Esc goes back.\n")
        for index, note in enumerate(rows):
            body = str(note.get("text", ""))
            preview = body.splitlines()[0] if body.splitlines() else "(empty note)"
            marker = "> " if index == selected else "  "
            star = "★ " if note.get("marked", False) or note.get("marker_line") is not None else ""
            request_flag = "⚑ " if note.get("delete_requested", False) else ""
            print(f"{marker}{index + 1:>2}. {request_flag}{star}" + note_color(preview, note.get("color", COLORS[0])))
        key = read_key()
        if key.lower() == "q":
            raise QuitRequested
        if key == "UP":
            selected = (selected - 1) % len(rows)
        elif key == "DOWN":
            selected = (selected + 1) % len(rows)
        elif key == "ENTER":
            return rows[selected]
        elif key in ("ESC", "BACKSPACE"):
            return None
        elif key.isdigit() and 1 <= int(key) <= len(rows):
            return rows[int(key) - 1]


def open_note(note, goto_marker=False):
    marker_line = note.get("marker_line")
    try:
        marker_line = int(marker_line) if marker_line is not None else None
    except (TypeError, ValueError):
        marker_line = None
    if note.get("delete_requested", False):
        actions = [("5", "Push deletion request"), ("6", "Pull / restore"), ("7", "Back")]
    else:
        actions = [("1", "Edit"), ("2", "Background"),
                   ("3", "Goto mark" if marker_line is not None else "Set marker"),
                   ("4", "Delete"), ("5", "Push"), ("6", "Pull"),
                   ("7", "Back")]
    body = str(note.get("text", ""))
    width = max(24, shutil.get_terminal_size(fallback=(80, 24)).columns - 4)
    body_lines = []
    for line_number, paragraph in enumerate(normalize_newlines(body).split("\n")):
        wrapped = textwrap.wrap(paragraph, width=width, replace_whitespace=False,
                                drop_whitespace=False) or [""]
        body_lines.extend((line_number, line) for line in wrapped)
    selected = 0
    offset = 0
    if goto_marker and marker_line is not None:
        offset = next((i for i, (line_number, _line) in enumerate(body_lines)
                       if line_number == marker_line), 0)
    while True:
        clear_screen()
        rows = shutil.get_terminal_size(fallback=(80, 24)).lines
        viewport = max(1, rows - 8)
        max_offset = max(0, len(body_lines) - viewport)
        offset = min(max(offset, 0), max_offset)
        color = note.get("color", COLORS[0])
        marker = " ⚑ DELETE REQUEST" if note.get("delete_requested", False) else (" ⚑ MARKED" if note.get("marked", False) or marker_line is not None else "")
        print("MONOTE NOTE" + marker)
        print("=" * 62)
        visible = body_lines[offset:offset + viewport]
        for row, (line_number, line) in enumerate(visible):
            prefix = "  "
            if line_number == marker_line:
                show_flag = row == 0 or visible[row - 1][0] != line_number
                prefix = "\033[38;2;53;208;127m⚑ \033[0m" if show_flag else "  "
                rendered_line = note_color(line, color)
            else:
                rendered_line = note_color(line, color)
            print(prefix + rendered_line)
        if len(body_lines) > viewport:
            print(f"\nLine {body_lines[offset][0] + 1} · view row {offset + 1}–{min(offset + viewport, len(body_lines))} of {len(body_lines)}")
        print("=" * 62)
        if note.get("sync_status"):
            print(note["sync_status"])
        print("   ".join((f"[{key} {label}]" if i == selected else f"{key} {label}")
                         for i, (key, label) in enumerate(actions)))
        print("Wheel/↑/↓ scroll · PgUp/PgDn page · ←/→ actions · Enter select · number runs · Esc back")
        key = read_key()
        if key.lower() == "q":
            raise QuitRequested
        if key == "UP":
            offset = max(0, offset - 1)
        elif key == "DOWN":
            offset = min(max_offset, offset + 1)
        elif key == "WHEEL_UP":
            offset = max(0, offset - 3)
        elif key == "WHEEL_DOWN":
            offset = min(max_offset, offset + 3)
        elif key == "MOUSE":
            continue
        elif key == "PAGEUP":
            offset = max(0, offset - viewport)
        elif key == "PAGEDOWN":
            offset = min(max_offset, offset + viewport)
        elif key == "HOME":
            offset = 0
        elif key == "END":
            offset = max_offset
        elif key == "LEFT":
            selected = (selected - 1) % len(actions)
        elif key == "RIGHT":
            selected = (selected + 1) % len(actions)
        elif key == "ENTER":
            action = actions[selected][0]
            if action == "3":
                return action, body_lines[offset][0]
            return action, None
        elif key in ("ESC", "BACKSPACE"):
            return "6", None
        elif any(key == action for action, _label in actions):
            if key == "3":
                return key, body_lines[offset][0]
            return key, None


def choose_color(note):
    options = [(str(i), name) for i, name in enumerate(COLOR_NAMES, 1)]
    def redraw(selected):
        clear_screen()
        print("NOTE BACKGROUND\nUse arrows + Enter, or press a number to apply immediately; Esc cancels.\n")
        for i, name in enumerate(COLOR_NAMES):
            marker = "> " if i == selected else "  "
            print(f"{marker}{i + 1:>2}. " + note_color(name, COLORS[i]))
    choice = read_menu(options, redraw)
    return COLORS[int(choice) - 1] if choice else None


def confirm_delete():
    options = [("1", "Keep note"), ("2", "Delete note")]
    def redraw(selected):
        clear_screen()
        print("DELETE NOTE?\nThis prepares a server deletion request.\n")
        for i, (key, label) in enumerate(options):
            prefix = "> " if i == selected else "  "
            print(f"{prefix}{key} {label}")
        print("Choose with arrows + Enter, or press a number immediately.")
    return read_menu(options, redraw) == "2"


def connect_screen(settings):
    """Edit a broadcaster address or discover one from the same control row."""
    value = str(settings.get("ip", ""))
    cursor = len(value)
    focus = 0  # 0: address field, 1: Discover button
    status = "Tab moves between the address field and Discover. Enter saves or activates."
    field_width = 28
    prefix = "Broadcaster IP: ["

    def redraw():
        clear_screen()
        print("CONNECT TO MONOTE SERVER\n")
        shown = value[:field_width].ljust(field_width)
        button = "[ Discover ]"
        if focus == 1:
            button = "\033[1m[ Discover ]\033[0m"
        print(prefix + shown + "] " + button)
        print("\n" + status)
        if focus == 0:
            column = len(prefix) + min(cursor, field_width) + 1
            sys.stdout.write(f"\033[3;{column}H")
            sys.stdout.flush()

    while True:
        redraw()
        key = read_key()
        if key == "ESC":
            return "Connection setup canceled."
        if key == "TAB":
            focus = 1 - focus
        elif key == "ENTER":
            if focus == 1:
                status = "Searching for Monote broadcasters…"
                redraw()
                found = discover_host()
                if found:
                    settings.update(found)
                    save_settings(settings)
                    return f"Connected to {found['device']} at {found['ip']}:{found['port']}."
                status = "No broadcaster found. Enter an IP address or try Discover again."
            elif value.strip():
                settings["ip"] = value.strip()
                settings.setdefault("port", DEFAULT_HTTP_PORT)
                save_settings(settings)
                return f"Broadcaster set to {settings['ip']}:{settings['port']}."
        elif focus == 0:
            if key == "LEFT":
                cursor = max(0, cursor - 1)
            elif key == "RIGHT":
                cursor = min(len(value), cursor + 1)
            elif key == "HOME":
                cursor = 0
            elif key == "END":
                cursor = len(value)
            elif key == "BACKSPACE" and cursor:
                value = value[:cursor - 1] + value[cursor:]
                cursor -= 1
            elif key == "DELETE" and cursor < len(value):
                value = value[:cursor] + value[cursor + 1:]
            elif key and len(key) == 1 and key.isprintable():
                value = value[:cursor] + key + value[cursor:]
                cursor += 1


def main():
    notes = load_json(NOTES_FILE, [])
    settings = load_json(SETTINGS_FILE, {"ip": "", "port": DEFAULT_HTTP_PORT})
    if not settings.get("device_id"):
        settings["device_id"] = uuid.uuid4().hex
        save_settings(settings)
    global DEVICE
    DEVICE = f"{platform.node() or 'desktop'}:{settings['device_id']}"
    message = ""
    while True:
        try:
            choice = read_menu(MAIN_MENU, lambda selected: draw(notes, settings, message, selected))
        except QuitRequested:
            break
        message = ""
        if choice is None:
            continue
        try:
            if choice == "1":
                note = choose_note(notes, "Note number to open: ")
                goto_marker = False
                while note:
                    with mouse_reporting():
                        action, current_line = open_note(note, goto_marker)
                    goto_marker = False
                    if action == "1":
                        text = read_note_body("Edit note body (current text loaded; paste to include newlines and tabs): ",
                                              str(note.get("text", "")))
                        if text.strip():
                            note = make_note(text, note.get("color", COLORS[0]), note)
                            notes = merge_notes(notes, [note])
                            save_notes(notes)
                    elif action == "2":
                        color = choose_color(note)
                        if color:
                            note = make_note(note.get("text", ""), color, note)
                            notes = merge_notes(notes, [note])
                            save_notes(notes)
                    elif action == "3":
                        if note.get("marker_line") is not None:
                            goto_marker = True
                        else:
                            note = make_note(note.get("text", ""), note.get("color", COLORS[0]), note)
                            note["marker_line"] = current_line
                            notes = merge_notes(notes, [note])
                            save_notes(notes)
                            message = f"Marker set at line {current_line + 1}."
                            goto_marker = True
                    elif action == "4":
                        if not confirm_delete():
                            message = "Delete canceled."
                            continue
                        tombstone = make_note(note.get("text", ""), note.get("color", COLORS[0]), note, True)
                        tombstone["delete_requested"] = True
                        notes = merge_notes(notes, [tombstone])
                        save_notes(notes)
                        note = tombstone
                        message = "Deletion request ready. Push it for server approval."
                    elif action == "5":
                        pushed = note
                        server_notes = request_host(settings, push=True, notes=[pushed])
                        if pushed.get("delete_requested", False):
                            canonical = next((item for item in server_notes if item.get("id") == pushed.get("id")), None)
                            if canonical is None:
                                notes = [item for item in notes if item.get("id") != pushed.get("id")]
                                note = None
                                message = "Unapproved note was discarded."
                            elif canonical.get("deleted", False):
                                notes = [item for item in notes if item.get("id") != pushed.get("id")]
                                note = None
                                message = "Deletion accepted by Monote Server."
                            else:
                                notes = merge_notes(server_notes, [pushed])
                                note = pushed
                                message = "Deletion request pushed; waiting for server approval."
                        else:
                            canonical = next((item for item in server_notes if item.get("id") == pushed.get("id")), None)
                            if canonical and canonical.get("deleted", False):
                                notes = [item for item in notes if item.get("id") != pushed.get("id")]
                                note = None
                                message = "This note was deleted on Monote Server."
                            else:
                                notes = merge_notes(server_notes, [pushed])
                                note = pushed
                                message = "Pushed this note; waiting for server approval."
                        save_notes(notes)
                    elif action == "6":
                        server_notes = request_host(settings)
                        server_note = next((item for item in server_notes
                                            if item.get("id") == note.get("id")), None)
                        if server_note is None:
                            message = "No server copy of this note was found."
                        else:
                            notes = [server_note if item.get("id") == note.get("id") else item
                                     for item in notes]
                            save_notes(notes)
                            if server_note.get("deleted", False):
                                note = None
                                message = "This note was deleted on Monote Server."
                            else:
                                note = server_note
                                message = "Pulled this note from Monote Server."
                    else:
                        note = None
                    if note:
                        if message:
                            note["sync_status"] = message
                            save_notes(notes)
                        note = next((item for item in notes if item.get("id") == note.get("id")), None)
            elif choice == "2":
                text = read_note_body()
                if text.strip():
                    notes = merge_notes(notes, [make_note(text, COLORS[(len(notes) + 1) % len(COLORS)])])
                    save_notes(notes)
                    message = "Note created locally."
            elif choice == "3":
                message = connect_screen(settings)
            elif choice == "4":
                notes = load_json(NOTES_FILE, [])
                message = f"Refreshed · {len(visible_notes(notes))} note(s)."
            elif choice == "5":
                clear_screen()
                about_and_check_updates()
            elif choice == "6":
                break
            else:
                message = "Choose a menu number from 1 to 6."
        except (RuntimeError, OSError, ValueError) as exc:
            message = str(exc)
        except (KeyboardInterrupt, EOFError, QuitRequested):
            break
    print("Monote closed.")


if __name__ == "__main__":
    enable_windows_ansi()
    try:
        main()
    except KeyboardInterrupt:
        print("\nMonote closed.")
