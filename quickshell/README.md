# Monote for Quickshell

An Omarchy bar plugin for local notes and optional Monote Server sync. Notes
and server settings are stored in `~/.local/share/Monote/`, shared with the
legacy Linux TUI.

Install the plugin directory at
`~/.config/omarchy/plugins/zm-monote`, enable it, and add it to the bar:

```sh
omarchy plugin enable zm-monote
omarchy bar put zm-monote --section right
```

Open the panel from the bar or with **Super+Shift+M**; press **Escape** to close
it. Choose **Discover** to
find a Monote Server on the LAN, or enter its IP address. Push and Pull apply
to the selected note. The plugin uses the system `python3` standard library
helper for UDP discovery and HTTP sync.

Suggested Hyprland binding:

```lua
o.rebind("SUPER + SHIFT + M", "Monote", "omarchy-shell zm-monote toggle")
```
