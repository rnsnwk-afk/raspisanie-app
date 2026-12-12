"""Делает иконки приложения из Material Symbols (Apache 2.0). Запуск: python3 icons.py папка_с_svg"""
import re, sys
M = dict(alarm_clock="alarm", arrow_left="arrow_back", atom="bolt", battery_charging="battery_charging_full", bell_line="notifications",
 book_open="auto_stories", book_open_text="menu_book", calendar_days="calendar_month", check="check", circle_alert="error", clock="schedule",
 crown="workspace_premium", door_open="meeting_room", download="download", eye_off="visibility_off", flask_conical="experiment", globe="public",
 graduation_cap="school", hammer="construction", hourglass="hourglass_bottom", image="image", images="photo_library", key_round="key",
 landmark="account_balance", languages="translate", laptop="computer", layout_grid="grid_view", leaf="eco", message_circle="forum", moon="dark_mode",
 music="music_note", paintbrush="brush", palette="palette", pencil="edit", plus="add", refresh_cw="refresh", ruler="straighten", save="save",
 scale="balance", scroll_text="history_edu", settings="settings", shield="shield", shopping_bag="shopping_bag", sigma="functions",
 smartphone="smartphone", tag="sell", ticket="confirmation_number", trash_2="delete", type="text_fields", users="groups", vibrate="vibration", volleyball="sports_volleyball")
for name, src in M.items():
    svg = open(f"{sys.argv[1]}/{src}.svg").read()
    paths = re.findall(r'<path d="([^"]+)"', svg)
    assert 'viewBox="0 -960 960 960"' in svg and len(paths) == svg.count("<path"), src
    body = "".join(f'        <path android:fillColor="#FFFFFF" android:pathData="{p}"/>\n' for p in paths)
    open(f"res/drawable/ic_{name}.xml", "w").write('<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="960" android:viewportHeight="960">\n    <group android:translateY="960">\n' + body + "    </group>\n</vector>\n")
print(len(M))
